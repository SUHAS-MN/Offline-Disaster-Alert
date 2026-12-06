package com.creaiteofflinemessenger

import org.bson.BsonArray
import org.bson.BsonBinary
import org.bson.BsonBinaryReader
import org.bson.BsonBinaryWriter
import org.bson.BsonBoolean
import org.bson.BsonDocument
import org.bson.BsonInt32
import org.bson.BsonInt64
import org.bson.BsonString
import org.bson.codecs.BsonDocumentCodec
import org.bson.codecs.DecoderContext
import org.bson.codecs.EncoderContext
import org.bson.io.BasicOutputBuffer
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class MongoHostPort(val host: String, val port: Int = 27017)

data class MongoUriConfig(
    val isSrv: Boolean,
    val hosts: List<MongoHostPort>,
    val username: String,
    val password: String,
    val database: String,
    val authSource: String,
    val useTls: Boolean
)

class MongoWireClient {

    companion object {
        private const val OP_MSG = 2013
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_MESSAGE_SIZE = 16 * 1024 * 1024

        private val srvCache = ConcurrentHashMap<String, SrvResolution>()

        fun parseUri(rawUri: String): MongoUriConfig {
            val trimmed = rawUri.trim()
            val isSrv = trimmed.startsWith("mongodb+srv://")
            val isStandard = trimmed.startsWith("mongodb://")
            require(isSrv || isStandard) {
                "MongoDB URI must start with mongodb+srv:// or mongodb://"
            }

            val withoutScheme = trimmed.substringAfter("://")
            val authorityAndPath = withoutScheme.substringBefore("?")
            val queryString = if ("?" in withoutScheme) withoutScheme.substringAfter("?") else ""

            val userInfoPart = if ("@" in authorityAndPath) authorityAndPath.substringBeforeLast("@") else ""
            val hostsAndDb = if ("@" in authorityAndPath) authorityAndPath.substringAfterLast("@") else authorityAndPath

            val hostsPart = hostsAndDb.substringBefore("/")
            val dbPart = if ("/" in hostsAndDb) hostsAndDb.substringAfter("/") else ""

            val username = if (":" in userInfoPart) {
                urlDecode(userInfoPart.substringBefore(":"))
            } else {
                urlDecode(userInfoPart)
            }
            val password = if (":" in userInfoPart) {
                urlDecode(userInfoPart.substringAfter(":"))
            } else {
                ""
            }

            val hosts = hostsPart.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { entry ->
                    if (":" in entry) {
                        val h = entry.substringBefore(":")
                        val p = entry.substringAfter(":").toIntOrNull() ?: 27017
                        MongoHostPort(h, p)
                    } else {
                        MongoHostPort(entry, 27017)
                    }
                }

            require(hosts.isNotEmpty()) { "No MongoDB host found in URI" }

            val params = parseQueryParams(queryString)
            val database = dbPart.ifBlank { "offline_disaster_alert" }
            val authSource = params["authSource"] ?: "admin"
            val useTls = when (params["tls"] ?: params["ssl"]) {
                "true" -> true
                "false" -> false
                else -> isSrv
            }

            return MongoUriConfig(
                isSrv = isSrv,
                hosts = hosts,
                username = username,
                password = password,
                database = database,
                authSource = authSource,
                useTls = useTls
            )
        }

        private fun parseQueryParams(query: String): Map<String, String> {
            if (query.isBlank()) return emptyMap()
            return query.split("&")
                .mapNotNull { pair ->
                    if ("=" !in pair) return@mapNotNull null
                    val k = urlDecode(pair.substringBefore("="))
                    val v = urlDecode(pair.substringAfter("="))
                    k to v
                }
                .toMap()
        }

        private fun urlDecode(value: String): String {
            return URLDecoder.decode(value, "UTF-8")
        }
    }

    private data class SrvResolution(
        val hosts: List<MongoHostPort>,
        val authSource: String?,
        val fetchedAtMs: Long
    )

    private val requestCounter = AtomicInteger(1)
    private val codec = BsonDocumentCodec()

    fun fetchDisasterDocuments(
        uri: String,
        collectionName: String = "",
        limitPerCollection: Int = 20
    ): List<DisasterDocument> {
        val config = parseUri(uri)
        val resolved = resolveConfig(config)
        return withPrimarySession(resolved) { session ->
            val collections = if (collectionName.isNotBlank()) {
                listOf(collectionName.trim())
            } else {
                listCollectionNames(session, resolved.database)
            }

            val docs = mutableListOf<DisasterDocument>()
            for (col in collections) {
                val rawDocs = findLatest(session, resolved.database, col, limitPerCollection)
                rawDocs.forEach { raw ->
                    DisasterDocument.fromBsonDocument(raw)?.let { docs.add(it) }
                }
            }
            docs
        }
    }

    private fun resolveConfig(config: MongoUriConfig): MongoUriConfig {
        if (!config.isSrv) return config
        val srvHost = config.hosts.first().host
        val cached = srvCache[srvHost]
        val now = System.currentTimeMillis()
        val resolution = if (cached != null && now - cached.fetchedAtMs < 5 * 60_000L) {
            cached
        } else {
            resolveSrvOverHttps(srvHost).also { srvCache[srvHost] = it }
        }

        return config.copy(
            hosts = resolution.hosts,
            authSource = resolution.authSource?.ifBlank { null } ?: config.authSource
        )
    }

    private fun resolveSrvOverHttps(srvHost: String): SrvResolution {
        val srvName = "_mongodb._tcp.$srvHost"
        val srvJson = queryDoh(srvName, "SRV")
        val answers = srvJson.optJSONArray("Answer")
            ?: throw IOException("No SRV DNS records found for $srvName")

        val hosts = mutableListOf<MongoHostPort>()
        for (i in 0 until answers.length()) {
            val item = answers.optJSONObject(i) ?: continue
            val data = item.optString("data", "").trim()
            val parts = data.split(Regex("\\s+"))
            if (parts.size >= 4) {
                val port = parts[2].toIntOrNull() ?: 27017
                val target = parts[3].trimEnd('.')
                if (target.isNotEmpty()) {
                    hosts.add(MongoHostPort(target, port))
                }
            }
        }
        if (hosts.isEmpty()) {
            throw IOException("Could not parse SRV hosts for $srvName")
        }

        var authSource: String? = null
        try {
            val txtJson = queryDoh(srvHost, "TXT")
            val txtAnswers = txtJson.optJSONArray("Answer")
            if (txtAnswers != null) {
                for (i in 0 until txtAnswers.length()) {
                    val data = txtAnswers.optJSONObject(i)?.optString("data", "") ?: continue
                    val cleaned = data.replace("\"", "").trim()
                    cleaned.split("&").forEach { kv ->
                        if (kv.startsWith("authSource=")) {
                            authSource = kv.substringAfter("authSource=")
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // TXT record is optional; default authSource remains "admin".
        }

        return SrvResolution(
            hosts = hosts,
            authSource = authSource,
            fetchedAtMs = System.currentTimeMillis()
        )
    }

    private fun queryDoh(name: String, type: String): JSONObject {
        val encodedName = URLEncoder.encode(name, "UTF-8")
        val endpoints = listOf(
            "https://dns.google/resolve?name=$encodedName&type=$type",
            "https://cloudflare-dns.com/dns-query?name=$encodedName&type=$type"
        )
        var lastError: Exception? = null
        for (url in endpoints) {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/dns-json")
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        throw IOException("DoH HTTP $code from $url")
                    }
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    return JSONObject(body)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("DNS resolution failed for $name ($type)")
    }

    private class SocketSession(
        val socket: Socket,
        val input: DataInputStream,
        val output: BufferedOutputStream
    ) : AutoCloseable {
        override fun close() {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun openSession(hostPort: MongoHostPort, useTls: Boolean): SocketSession {
        val socket: Socket = if (useTls) {
            val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val rawSocket = Socket()
            rawSocket.connect(InetSocketAddress(hostPort.host, hostPort.port), CONNECT_TIMEOUT_MS)
            rawSocket.soTimeout = READ_TIMEOUT_MS
            val sslSocket = sslFactory.createSocket(
                rawSocket,
                hostPort.host,
                hostPort.port,
                true
            ) as SSLSocket
            val params = sslSocket.sslParameters
            params.serverNames = listOf(SNIHostName(hostPort.host))
            sslSocket.sslParameters = params
            sslSocket.startHandshake()
            sslSocket
        } else {
            Socket().apply {
                connect(InetSocketAddress(hostPort.host, hostPort.port), CONNECT_TIMEOUT_MS)
                soTimeout = READ_TIMEOUT_MS
            }
        }

        return SocketSession(
            socket = socket,
            input = DataInputStream(BufferedInputStream(socket.getInputStream())),
            output = BufferedOutputStream(socket.getOutputStream())
        )
    }

    private fun <T> withPrimarySession(
        config: MongoUriConfig,
        block: (SocketSession) -> T
    ): T {
        var lastError: Exception? = null
        var primaryHost: MongoHostPort? = null

        fun buildHelloCmd(): BsonDocument {
            val cmd = BsonDocument("hello", BsonInt32(1))
                .append("\$db", BsonString("admin"))
            if (config.username.isNotBlank()) {
                cmd.append(
                    "saslSupportedMechs",
                    BsonString("${config.authSource}.${config.username}")
                )
            }
            return cmd
        }

        for (seed in config.hosts) {
            try {
                openSession(seed, config.useTls).use { session ->
                    val hello = runCommand(session, buildHelloCmd())
                    val isWritablePrimary = hello["isWritablePrimary"]?.asBoolean()?.value == true ||
                        hello["ismaster"]?.asBoolean()?.value == true

                    if (isWritablePrimary) {
                        if (config.username.isNotBlank()) {
                            authenticate(session, config, hello)
                        }
                        return block(session)
                    }

                    val primaryStr = hello["primary"]?.takeIf { it.isString }?.asString()?.value
                    if (!primaryStr.isNullOrBlank()) {
                        val h = primaryStr.substringBefore(":")
                        val p = primaryStr.substringAfter(":", "27017").toIntOrNull() ?: 27017
                        primaryHost = MongoHostPort(h, p)
                    }
                }
                if (primaryHost != null) break
            } catch (e: Exception) {
                lastError = e
            }
        }

        val target = primaryHost
            ?: throw (lastError ?: IOException("Unable to locate writable primary MongoDB node"))

        openSession(target, config.useTls).use { session ->
            val hello = runCommand(session, buildHelloCmd())
            if (hello["ok"]?.asNumber()?.doubleValue() != 1.0) {
                throw IOException("MongoDB hello failed on primary ${target.host}")
            }
            if (config.username.isNotBlank()) {
                authenticate(session, config, hello)
            }
            return block(session)
        }
    }

    private fun authenticate(
        session: SocketSession,
        config: MongoUriConfig,
        hello: BsonDocument
    ) {
        val mechs = hello["saslSupportedMechs"]
            ?.takeIf { it.isArray }
            ?.asArray()
            ?.mapNotNull { if (it.isString) it.asString().value else null }
            .orEmpty()

        val mechanism = when {
            "SCRAM-SHA-256" in mechs -> "SCRAM-SHA-256"
            "SCRAM-SHA-1" in mechs -> "SCRAM-SHA-1"
            else -> "SCRAM-SHA-256"
        }
        authenticateScram(session, config, mechanism)
    }

    private fun authenticateScram(
        session: SocketSession,
        config: MongoUriConfig,
        mechanism: String
    ) {
        val isSha256 = mechanism == "SCRAM-SHA-256"
        val hmacAlg = if (isSha256) "HmacSHA256" else "HmacSHA1"
        val hashAlg = if (isSha256) "SHA-256" else "SHA-1"

        val nonceBytes = ByteArray(24)
        SecureRandom().nextBytes(nonceBytes)
        val clientNonce = encodeBase64(nonceBytes)
        val escapedUser = config.username
            .replace("=", "=3D")
            .replace(",", "=2C")
        val clientFirstBare = "n=$escapedUser,r=$clientNonce"
        val clientFirstMessage = "n,,$clientFirstBare"

        val startCmd = BsonDocument("saslStart", BsonInt32(1))
            .append("mechanism", BsonString(mechanism))
            .append("payload", BsonBinary(clientFirstMessage.toByteArray(Charsets.UTF_8)))
            .append("autoAuthorize", BsonInt32(1))
            .append("options", BsonDocument("skipEmptyExchange", BsonBoolean(true)))
            .append("\$db", BsonString(config.authSource))

        val startResp = runCommand(session, startCmd)
        ensureOk(startResp, "saslStart($mechanism)")

        val conversationId = startResp["conversationId"]
            ?: throw IOException("Missing conversationId in saslStart response")
        val serverFirstBytes = startResp["payload"]?.asBinary()?.data
            ?: throw IOException("Missing payload in saslStart response")
        val serverFirst = String(serverFirstBytes, Charsets.UTF_8)

        val parts = parseScramAttributes(serverFirst)
        val serverNonce = parts["r"] ?: throw IOException("Missing server nonce")
        if (!serverNonce.startsWith(clientNonce)) {
            throw IOException("Invalid SCRAM server nonce")
        }
        val salt = decodeBase64(parts["s"] ?: throw IOException("Missing SCRAM salt"))
        val iterations = parts["i"]?.toIntOrNull()
            ?: throw IOException("Missing SCRAM iteration count")

        val passwordSecretBytes = if (isSha256) {
            config.password.toByteArray(Charsets.UTF_8)
        } else {
            mongoPasswordDigest(config.username, config.password).toByteArray(Charsets.UTF_8)
        }

        val saltedPassword = pbkdf2Hmac(
            hmacAlg = hmacAlg,
            passwordBytes = passwordSecretBytes,
            salt = salt,
            iterations = iterations
        )
        val clientKey = hmac(hmacAlg, saltedPassword, "Client Key".toByteArray(Charsets.UTF_8))
        val storedKey = digest(hashAlg, clientKey)

        val clientFinalWithoutProof = "c=biws,r=$serverNonce"
        val authMessage = "$clientFirstBare,$serverFirst,$clientFinalWithoutProof"
        val clientSignature = hmac(hmacAlg, storedKey, authMessage.toByteArray(Charsets.UTF_8))
        val clientProof = ByteArray(clientKey.size) { idx ->
            (clientKey[idx].toInt() xor clientSignature[idx].toInt()).toByte()
        }
        val serverKey = hmac(hmacAlg, saltedPassword, "Server Key".toByteArray(Charsets.UTF_8))
        val expectedServerSignature = encodeBase64(
            hmac(hmacAlg, serverKey, authMessage.toByteArray(Charsets.UTF_8))
        )

        val clientFinalMessage = "$clientFinalWithoutProof,p=${encodeBase64(clientProof)}"
        val continueCmd = BsonDocument("saslContinue", BsonInt32(1))
            .append("conversationId", conversationId)
            .append("payload", BsonBinary(clientFinalMessage.toByteArray(Charsets.UTF_8)))
            .append("\$db", BsonString(config.authSource))

        var continueResp = runCommand(session, continueCmd)
        ensureOk(continueResp, "saslContinue($mechanism)")

        val serverFinalBytes = continueResp["payload"]?.asBinary()?.data ?: ByteArray(0)
        val serverFinal = String(serverFinalBytes, Charsets.UTF_8)
        val serverFinalAttrs = parseScramAttributes(serverFinal)
        val actualSignature = serverFinalAttrs["v"]
        if (actualSignature == null || !MessageDigest.isEqual(
                actualSignature.toByteArray(Charsets.UTF_8),
                expectedServerSignature.toByteArray(Charsets.UTF_8)
            )
        ) {
            throw IOException("$mechanism server signature verification failed")
        }

        if (continueResp["done"]?.asBoolean()?.value != true) {
            val finishCmd = BsonDocument("saslContinue", BsonInt32(1))
                .append("conversationId", conversationId)
                .append("payload", BsonBinary(ByteArray(0)))
                .append("\$db", BsonString(config.authSource))
            continueResp = runCommand(session, finishCmd)
            ensureOk(continueResp, "saslContinue finish")
        }
    }

    private fun mongoPasswordDigest(username: String, password: String): String {
        val md5Bytes = MessageDigest.getInstance("MD5")
            .digest("$username:mongo:$password".toByteArray(Charsets.UTF_8))
        return md5Bytes.joinToString("") { "%02x".format(it) }
    }

    private fun parseScramAttributes(message: String): Map<String, String> {
        if (message.isBlank()) return emptyMap()
        return message.split(",")
            .mapNotNull { token ->
                val idx = token.indexOf('=')
                if (idx <= 0) null else token.substring(0, idx) to token.substring(idx + 1)
            }
            .toMap()
    }

    private fun pbkdf2Hmac(
        hmacAlg: String,
        passwordBytes: ByteArray,
        salt: ByteArray,
        iterations: Int
    ): ByteArray {
        val mac = Mac.getInstance(hmacAlg)
        mac.init(SecretKeySpec(passwordBytes, hmacAlg))

        val saltAndIndex = ByteArray(salt.size + 4)
        System.arraycopy(salt, 0, saltAndIndex, 0, salt.size)
        saltAndIndex[salt.size] = 0
        saltAndIndex[salt.size + 1] = 0
        saltAndIndex[salt.size + 2] = 0
        saltAndIndex[salt.size + 3] = 1

        var u = mac.doFinal(saltAndIndex)
        val result = u.copyOf()
        for (i in 2..iterations) {
            u = mac.doFinal(u)
            for (j in result.indices) {
                result[j] = (result[j].toInt() xor u[j].toInt()).toByte()
            }
        }
        return result
    }

    private fun hmac(hmacAlg: String, key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance(hmacAlg)
        mac.init(SecretKeySpec(key, hmacAlg))
        return mac.doFinal(data)
    }

    private fun digest(hashAlg: String, data: ByteArray): ByteArray {
        return MessageDigest.getInstance(hashAlg).digest(data)
    }

    private fun listCollectionNames(
        session: SocketSession,
        database: String
    ): List<String> {
        val cmd = BsonDocument("listCollections", BsonInt32(1))
            .append("nameOnly", BsonBoolean(true))
            .append("\$db", BsonString(database))

        val resp = runCommand(session, cmd)
        ensureOk(resp, "listCollections")

        val cursor = resp["cursor"]?.asDocument() ?: return emptyList()
        val firstBatch = cursor["firstBatch"]?.asArray() ?: BsonArray()
        val names = mutableListOf<String>()
        firstBatch.forEach { item ->
            val name = item.asDocument()["name"]?.asString()?.value
            if (!name.isNullOrBlank() && !name.startsWith("system.")) {
                names.add(name)
            }
        }
        var cursorId = cursor["id"]?.takeIf { it.isNumber }?.asNumber()?.longValue() ?: 0L
        while (cursorId != 0L) {
            val getMore = BsonDocument("getMore", BsonInt64(cursorId))
                .append("collection", BsonString("\$cmd.listCollections"))
                .append("\$db", BsonString(database))
            val moreResp = runCommand(session, getMore)
            ensureOk(moreResp, "listCollections.getMore")
            val moreCursor = moreResp["cursor"]?.asDocument() ?: break
            val nextBatch = moreCursor["nextBatch"]?.asArray() ?: BsonArray()
            nextBatch.forEach { item ->
                val name = item.asDocument()["name"]?.asString()?.value
                if (!name.isNullOrBlank() && !name.startsWith("system.")) {
                    names.add(name)
                }
            }
            cursorId = moreCursor["id"]?.takeIf { it.isNumber }?.asNumber()?.longValue() ?: 0L
        }
        return names
    }

    private fun findLatest(
        session: SocketSession,
        database: String,
        collection: String,
        limit: Int
    ): List<BsonDocument> {
        val cmd = BsonDocument("find", BsonString(collection))
            .append("sort", BsonDocument("_id", BsonInt32(-1)))
            .append("limit", BsonInt32(limit))
            .append("\$db", BsonString(database))

        val resp = runCommand(session, cmd)
        ensureOk(resp, "find($collection)")

        val cursor = resp["cursor"]?.asDocument() ?: return emptyList()
        val batch = cursor["firstBatch"]?.asArray() ?: return emptyList()
        return batch.mapNotNull { if (it.isDocument) it.asDocument() else null }
    }

    private fun runCommand(
        session: SocketSession,
        command: BsonDocument
    ): BsonDocument {
        val outBuffer = BasicOutputBuffer()
        BsonBinaryWriter(outBuffer).use { writer ->
            codec.encode(writer, command, EncoderContext.builder().build())
        }
        val bodyBytes = outBuffer.toByteArray()

        val requestId = requestCounter.getAndIncrement()
        val totalLength = 16 + 4 + 1 + bodyBytes.size

        val headerAndPrefix = ByteBuffer.allocate(21).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(totalLength)
            putInt(requestId)
            putInt(0)
            putInt(OP_MSG)
            putInt(0) // flagBits
            put(0.toByte()) // section kind 0
        }.array()

        session.output.write(headerAndPrefix)
        session.output.write(bodyBytes)
        session.output.flush()

        val lenBytes = ByteArray(4)
        session.input.readFully(lenBytes)
        val responseLength = ByteBuffer.wrap(lenBytes).order(ByteOrder.LITTLE_ENDIAN).int
        if (responseLength < 21 || responseLength > MAX_MESSAGE_SIZE) {
            throw IOException("Invalid MongoDB wire response length: $responseLength")
        }

        val payload = ByteArray(responseLength - 4)
        session.input.readFully(payload)

        val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        buf.int // requestID
        buf.int // responseTo
        val opCode = buf.int
        if (opCode != OP_MSG) {
            throw IOException("Unexpected MongoDB opCode: $opCode")
        }
        buf.int // flagBits

        while (buf.hasRemaining()) {
            val kind = buf.get().toInt()
            if (kind == 0) {
                val slice = buf.slice().order(ByteOrder.LITTLE_ENDIAN)
                BsonBinaryReader(slice).use { reader ->
                    return codec.decode(reader, DecoderContext.builder().build())
                }
            } else if (kind == 1) {
                val secSize = buf.int
                val skip = secSize - 4
                if (skip < 0 || skip > buf.remaining()) {
                    throw EOFException("Malformed OP_MSG section 1")
                }
                buf.position(buf.position() + skip)
            } else {
                throw IOException("Unsupported OP_MSG section kind: $kind")
            }
        }

        throw IOException("MongoDB OP_MSG response had no body section")
    }

    private fun ensureOk(doc: BsonDocument, opName: String) {
        val ok = doc["ok"]?.let {
            if (it.isNumber) it.asNumber().doubleValue() == 1.0 else false
        } ?: false
        if (!ok) {
            val errmsg = doc["errmsg"]?.takeIf { it.isString }?.asString()?.value ?: "Unknown error"
            val code = doc["code"]?.takeIf { it.isNumber }?.asNumber()?.intValue() ?: -1
            throw IOException("MongoDB $opName failed (code=$code): $errmsg")
        }
    }

    private fun encodeBase64(input: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i++].toInt() and 0xFF
            val hasB1 = i < input.size
            val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
            val hasB2 = i < input.size
            val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(alphabet[(triple ushr 18) and 0x3F])
            sb.append(alphabet[(triple ushr 12) and 0x3F])
            sb.append(if (hasB1) alphabet[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) alphabet[triple and 0x3F] else '=')
        }
        return sb.toString()
    }

    private fun decodeBase64(input: String): ByteArray {
        val clean = input.trim().replace("\r", "").replace("\n", "")
        if (clean.isEmpty()) return ByteArray(0)
        val table = IntArray(128) { -1 }
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        for (idx in alphabet.indices) table[alphabet[idx].code] = idx

        val padCount = when {
            clean.endsWith("==") -> 2
            clean.endsWith("=") -> 1
            else -> 0
        }
        val out = ByteArray((clean.length / 4) * 3 - padCount)
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = table[clean[i].code]
            val c1 = table[clean[i + 1].code]
            val c2 = if (clean[i + 2] == '=') 0 else table[clean[i + 2].code]
            val c3 = if (clean[i + 3] == '=') 0 else table[clean[i + 3].code]
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < out.size) out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (outIdx < out.size) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (outIdx < out.size) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }
}
