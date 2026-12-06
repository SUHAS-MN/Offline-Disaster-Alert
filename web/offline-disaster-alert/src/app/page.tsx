"use client";

"use client";

import {
  FormEvent,
  useCallback,
  useEffect,
  useState,
  useRef
} from "react";

import gsap from "gsap";
import Link from "next/link";
import axios from "axios";

import type {
  DisasterRecord,
  MLInput,
  ZoneInput
} from "@/types/disaster";

const createEmptyZone = (): ZoneInput => ({
  zone_id: "",
  slope_deg: 0,
  elevation_m: 0,
  avg_daily_monsoon_rainfall_mm: 0,
});

export default function Home() {
  const [regionId, setRegionId] = useState("R");
  const [zones, setZones] = useState<ZoneInput[]>([
    {
      zone_id: "A",
      slope_deg: 38,
      elevation_m: 1450,
      avg_daily_monsoon_rainfall_mm: 11,
    },
    {
      zone_id: "B",
      slope_deg: 16,
      elevation_m: 950,
      avg_daily_monsoon_rainfall_mm: 5,
    },
  ]);

  const [loading, setLoading] = useState(false);
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<DisasterRecord | null>(null);
  const [history, setHistory] = useState<DisasterRecord[]>([]);
  const [historyLoading, setHistoryLoading] = useState(true);

  const fetchHistory = useCallback(async (): Promise<DisasterRecord[]> => {
    try {
      const res = await axios.get<{ success: boolean; data: DisasterRecord[] }>(
        "/api/home?limit=10"
      );
      if (res.data.success) {
        setHistory(res.data.data);
        return res.data.data;
      }
    } catch (err) {
      console.error("Failed to load history:", err);
    } finally {
      setHistoryLoading(false);
    }
    return [];
  }, []);

  useEffect(() => {
    let active = true;
    axios
      .get<{ success: boolean; data: DisasterRecord[] }>("/api/home?limit=10")
      .then((res) => {
        if (active && res.data.success) {
          setHistory(res.data.data);
        }
      })
      .catch((err) => {
        console.error("Failed to load history:", err);
        if (active) {
          setError("Could not load saved assessments from MongoDB.");
        }
      })
      .finally(() => {
        if (active) {
          setHistoryLoading(false);
        }
      });

    return () => {
      active = false;
    };
  }, []);

  const handleZoneChange = (
    index: number,
    field: keyof ZoneInput,
    value: string
  ) => {
    setZones((prev) =>
      prev.map((zone, i) => {
        if (i !== index) return zone;
        if (field === "zone_id") {
          return { ...zone, zone_id: value };
        }
        return { ...zone, [field]: value === "" ? 0 : Number(value) };
      })
    );
  };

  const addZone = () => {
    setZones((prev) => [...prev, createEmptyZone()]);
  };

  const removeZone = (index: number) => {
    setZones((prev) => (prev.length > 1 ? prev.filter((_, i) => i !== index) : prev));
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setLoading(true);

    const payload: MLInput = {
      region_id: regionId.trim(),
      zones: zones.map((z) => ({
        zone_id: z.zone_id.trim(),
        slope_deg: Number(z.slope_deg),
        elevation_m: Number(z.elevation_m),
        avg_daily_monsoon_rainfall_mm: Number(z.avg_daily_monsoon_rainfall_mm),
      })),
    };

    try {
      const res = await axios.post<{
        success: boolean;
        data?: DisasterRecord;
        error?: string;
      }>("/api/home", payload);

      if (res.data.success && res.data.data) {
        const storedRecords = await fetchHistory();
        const fromDb =
          storedRecords.find((item) => item._id === res.data.data?._id) ??
          res.data.data;
        setResult(fromDb);
      } else {
        setError(res.data.error ?? "Unexpected response from server.");
      }
    } catch (err) {
      if (axios.isAxiosError(err)) {
        const msg =
          (err.response?.data as { error?: string } | undefined)?.error ??
          err.message;
        setError(msg);
      } else {
        setError("Failed to submit assessment.");
      }
    } finally {
      setLoading(false);
    }
  };

  const handleDelete = async (id: string) => {
    setError(null);
    setDeletingId(id);
    try {
      const res = await axios.delete<{ success: boolean; error?: string }>(
        `/api/home?id=${encodeURIComponent(id)}`
      );
      if (res.data.success) {
        if (result?._id === id) {
          setResult(null);
        }
        await fetchHistory();
      } else {
        setError(res.data.error ?? "Failed to delete record.");
      }
    } catch (err) {
      if (axios.isAxiosError(err)) {
        const msg =
          (err.response?.data as { error?: string } | undefined)?.error ??
          err.message;
        setError(msg);
      } else {
        setError("Failed to delete record.");
      }
    } finally {
      setDeletingId(null);
    }
  };

  const handleClearAll = async () => {
    setError(null);
    setDeletingId("all");
    try {
      const res = await axios.delete<{ success: boolean; error?: string }>(
        "/api/home?all=true"
      );
      if (res.data.success) {
        setResult(null);
        setHistory([]);
      } else {
        setError(res.data.error ?? "Failed to clear records.");
      }
    } catch (err) {
      if (axios.isAxiosError(err)) {
        const msg =
          (err.response?.data as { error?: string } | undefined)?.error ??
          err.message;
        setError(msg);
      } else {
        setError("Failed to clear records.");
      }
    } finally {
      setDeletingId(null);
    }
  };

const navRef = useRef<HTMLElement>(null);

useEffect(() => {
    const nav = navRef.current;

    if (!nav) return;

    const base = nav.querySelector<SVGPathElement>(
        ".original-border"
    );

    const border = nav.querySelector<SVGPathElement>(
        ".elastic-border"
    );

    const indicator = nav.querySelector<HTMLLIElement>(
        ".indicator"
    );

    const items = Array.from(
        nav.querySelectorAll<HTMLLIElement>(".nav-item")
    );

    if (!base || !border || !indicator) return;

    const length = base.getTotalLength();

    const points = Array.from(
        { length: 140 },
        (_, i) => {
            const p = base.getPointAtLength(
                i / 140 * length
            );

            const dx =
                Math.max(38, Math.min(322, p.x)) - p.x;

            const dy = 38 - p.y;

            const n = Math.hypot(dx, dy) || 1;

            return {
                x: p.x,
                y: p.y,
                nx: dx / n,
                ny: dy / n,
                displacement: 0,
                velocity: 0
            };
        }
    );

    const cursor = {
        x: 180,
        y: 38
    };

    let active = false;

    const moveX = gsap.quickTo(cursor, "x", {
        duration: 0.25,
        ease: "power3.out"
    });

    const moveY = gsap.quickTo(cursor, "y", {
        duration: 0.25,
        ease: "power3.out"
    });

    const move = (e: PointerEvent) => {
        const rect = nav.getBoundingClientRect();

        moveX(
            (e.clientX - rect.left) / rect.width * 360
        );

        moveY(
            (e.clientY - rect.top) / rect.height * 76
        );

        active = true;
    };

    const leave = () => {
        active = false;

        gsap.to(indicator, {
            opacity: 0,
            scaleX: 0.85,
            duration: 0.45,
            ease: "expo.out",
            overwrite: true
        });

        gsap.to(items, {
            color: "#ffffff",
            duration: 0.3,
            overwrite: true
        });
    };

    const listeners = items.map(item => {
        const enter = () => {

            gsap.to(items, {
                color: "#ffffff",
                duration: 0.3,
                overwrite: true
            });

            gsap.to(indicator, {
                x: item.offsetLeft,
                width: item.offsetWidth,
                opacity: 1,
                scaleX: 1,
                duration: 0.85,
                ease: "elastic.out(1, 0.65)",
                overwrite: true
            });

            gsap.to(item, {
                color: "#111511",
                duration: 0.3,
                overwrite: true
            });
        };

        item.addEventListener("pointerenter", enter);
        item.addEventListener("focusin", enter);

        return { item, enter };
    });

    const tick = () => {

        const dt = Math.min(
            gsap.ticker.deltaRatio(60),
            2
        );

        const shape = points.map(p => {

            const distance = Math.hypot(
                p.x - cursor.x,
                p.y - cursor.y
            );

            const force = active
                ? 25 * Math.exp(
                    -(distance * distance) / (55 * 55)
                )
                : 0;

            p.velocity +=
                (force - p.displacement) * 0.075 * dt;

            p.velocity *= Math.pow(0.82, dt);

            p.displacement += p.velocity * dt;

            return {
                x: p.x + p.nx * p.displacement,
                y: p.y + p.ny * p.displacement
            };
        });

        const first = shape[0];
        const last = shape[shape.length - 1];

        let d = `M
            ${(first.x + last.x) / 2}
            ${(first.y + last.y) / 2}`;

        shape.forEach((p, i) => {

            const next =
                shape[(i + 1) % shape.length];

            d += ` Q
                ${p.x} ${p.y}
                ${(p.x + next.x) / 2}
                ${(p.y + next.y) / 2}`;
        });

        border.setAttribute("d", d + " Z");
    };

    nav.addEventListener("pointermove", move);
    nav.addEventListener("pointerleave", leave);
    nav.addEventListener("focusout", leave);

    gsap.ticker.add(tick);

    return () => {

        gsap.ticker.remove(tick);

        nav.removeEventListener("pointermove", move);
        nav.removeEventListener("pointerleave", leave);
        nav.removeEventListener("focusout", leave);

        listeners.forEach(({ item, enter }) => {
            item.removeEventListener(
                "pointerenter", enter
            );

            item.removeEventListener(
                "focusin", enter
            );
        });

        gsap.killTweensOf([
            cursor,
            indicator,
            ...items
        ]);

        gsap.killTweensOf(
            nav.querySelectorAll("a")
        );
    };

}, []);


// ==========================================
// MAGNETIC NAVIGATION EFFECT
// ==========================================

const magnetic = {

    onPointerMove: (
        e: React.PointerEvent<HTMLAnchorElement>
    ) => {

        const el = e.currentTarget;
        const rect = el.getBoundingClientRect();

        gsap.to(el, {
            x: (
                e.clientX -
                rect.left -
                rect.width / 2
            ) * 0.12,

            y: (
                e.clientY -
                rect.top -
                rect.height / 2
            ) * 0.18,

            duration: 0.5,
            ease: "power3.out",
            overwrite: "auto"
        });
    },

    onPointerLeave: (
        e: React.PointerEvent<HTMLAnchorElement>
    ) => {

        gsap.to(e.currentTarget, {
            x: 0,
            y: 0,
            scale: 1,
            duration: 0.9,
            ease: "elastic.out(1, 0.5)",
            overwrite: true
        });
    },

    onPointerDown: (
        e: React.PointerEvent<HTMLAnchorElement>
    ) => {

        gsap.to(e.currentTarget, {
            scale: 0.94,
            duration: 0.2,
            ease: "power3.out"
        });
    },

    onPointerUp: (
        e: React.PointerEvent<HTMLAnchorElement>
    ) => {

        gsap.to(e.currentTarget, {
            scale: 1,
            duration: 0.6,
            ease: "elastic.out(1, 0.5)"
        });
    },

    onPointerCancel: (
        e: React.PointerEvent<HTMLAnchorElement>
    ) => {

        gsap.to(e.currentTarget, {
            x: 0,
            y: 0,
            scale: 1,
            duration: 0.4
        });
    }
};

  
return (
    <div className="min-h-screen flex flex-col items-center
                    bg-[#111511] text-[#edf0e9]
                    px-5 md:px-12 lg:px-20
                    pb-20 gap-6
                    selection:bg-[#c9d9bc]
                    selection:text-black">

        {/* ==========================================
            NAVIGATION — BLUETOOTH PAGE DESIGN
        ========================================== */}

        <div className="navigation relative z-50
                        flex justify-center py-7">

            <nav
                ref={navRef}
                className="relative rounded-full
                           px-4 py-4 bg-transparent
                           select-none"
            >

                <svg
                    viewBox="0 0 360 76"
                    preserveAspectRatio="none"
                    className="absolute inset-0
                               w-full h-full
                               pointer-events-none
                               overflow-visible"
                    aria-hidden="true"
                >

                    <path
                        className="original-border"
                        d="M38 1 H322
                           A37 37 0 0 1 322 75
                           H38
                           A37 37 0 0 1 38 1 Z"
                        fill="none"
                        stroke="none"
                    />

                    <path
                        className="elastic-border"
                        d="M38 1 H322
                           A37 37 0 0 1 322 75
                           H38
                           A37 37 0 0 1 38 1 Z"
                        fill="none"
                        stroke="white"
                        strokeWidth="1.3"
                        strokeOpacity="0.85"
                        vectorEffect="non-scaling-stroke"
                    />

                </svg>

                <ul className="relative flex
                               items-center gap-2">

                    <li
                        aria-hidden="true"
                        className="indicator absolute
                                   left-0 top-0 h-full
                                   rounded-full
                                   bg-[#edf0e9]
                                   opacity-0
                                   pointer-events-none"
                    />

                    {[
                        {
                            name: "Home",
                            href: "/"
                        },
                        {
                            name: "Bluetooth",
                            href: "/bluetooth"
                        },
                        {
                            name: "About Us",
                            href: "/aboutUs"
                        }
                    ].map(item => (

                        <li
                            key={item.href}
                            className="nav-item relative z-10"
                            style={{ color: "#ffffff" }}
                        >

                            <Link
                                href={item.href}
                                {...magnetic}
                                className="block
                                           px-4 sm:px-8 py-3
                                           text-sm font-medium
                                           rounded-full
                                           cursor-pointer
                                           whitespace-nowrap"
                            >

                                {item.name}

                            </Link>

                        </li>

                    ))}

                </ul>

            </nav>

        </div>


        {/* ==========================================
            HEADER
        ========================================== */}

        <header className="w-full max-w-[1440px]
                           pt-10 md:pt-16 pb-10
                           border-b border-white/20">

            <h1 className="text-[clamp(2.8rem,7vw,7rem)]
                           leading-[1.05]
                           tracking-[-0.07em]
                           font-medium
                           text-[#edf0e9]">

                Disaster Alert App

            </h1>

            <p className="mt-5 max-w-[680px]
                          text-base md:text-lg
                          leading-relaxed
                          text-[#a4ada0]">

                Submit regional zone data to run hazard
                assessment and store results.

            </p>

        </header>


        {/* ==========================================
            MAIN ASSESSMENT DASHBOARD
        ========================================== */}

        <main className="w-full max-w-[1440px]
                         grid grid-cols-1 md:grid-cols-2
                         gap-5 lg:gap-8 items-start">


            {/* ======================================
                INPUT DATA
            ====================================== */}

            <section className="min-w-0
                                p-5 md:p-8
                                border border-white/15
                                bg-white/[0.025]
                                rounded-lg">

                <h2 className="text-3xl
                               tracking-[-0.05em]
                               font-medium mb-7
                               text-[#c9d9bc]">

                    Input Data

                </h2>

                <form
                    onSubmit={handleSubmit}
                    className="space-y-4"
                >

                    {/* REGION ID */}

                    <div>

                        <label
                            htmlFor="region_id"
                            className="block break-words
                                       text-sm font-medium
                                       text-[#b4c1ae]"
                        >

                            region_id

                        </label>

                        <input
                            type="text"
                            id="region_id"
                            required
                            value={regionId}
                            onChange={(e) =>
                                setRegionId(e.target.value)
                            }
                            placeholder="R"
                            className="mt-2 block w-full min-w-0
                                       border border-white/20
                                       rounded-md px-3 py-3
                                       bg-[#111511]/60
                                       text-[#edf0e9]
                                       outline-none
                                       focus:border-[#c9d9bc]
                                       focus:ring-1
                                       focus:ring-[#c9d9bc]/30
                                       transition-colors
                                       duration-300
                                       [color-scheme:dark]"
                        />

                    </div>


                    {/* ZONES */}

                    <div className="space-y-4">

                        <div className="flex flex-wrap
                                        items-center
                                        justify-between gap-2">

                            <span className="text-sm font-medium
                                             text-[#b4c1ae]">

                                Zones ({zones.length})

                            </span>

                            <button
                                type="button"
                                onClick={addZone}
                                className="text-sm px-4 py-2
                                           border
                                           border-[#c9d9bc]/40
                                           rounded-full
                                           text-[#c9d9bc]
                                           hover:bg-[#c9d9bc]
                                           hover:text-[#111511]
                                           transition-colors
                                           duration-300"
                            >

                                + Add Zone

                            </button>

                        </div>


                        {zones.map((zone, idx) => (

                            <div
                                key={idx}
                                className="p-5
                                           border border-white/15
                                           rounded-md
                                           space-y-4
                                           bg-white/[0.025]"
                            >

                                <div className="flex flex-wrap
                                                items-center
                                                justify-between
                                                gap-2">

                                    <span className="text-xs
                                                     font-medium
                                                     uppercase
                                                     tracking-widest
                                                     text-[#a4ada0]">

                                        Zone #{idx + 1}

                                    </span>

                                    {zones.length > 1 && (

                                        <button
                                            type="button"
                                            onClick={() =>
                                                removeZone(idx)
                                            }
                                            className="text-xs
                                                       text-[#f1a8a0]
                                                       hover:underline"
                                        >

                                            Remove

                                        </button>

                                    )}

                                </div>


                                {/* ZONE ID */}

                                <div>

                                    <label
                                        htmlFor={`zone_id_${idx}`}
                                        className="block break-words
                                                   text-sm font-medium
                                                   text-[#b4c1ae]"
                                    >

                                        zone_id

                                    </label>

                                    <input
                                        type="text"
                                        id={`zone_id_${idx}`}
                                        required
                                        value={zone.zone_id}
                                        onChange={(e) =>
                                            handleZoneChange(
                                                idx,
                                                "zone_id",
                                                e.target.value
                                            )
                                        }
                                        placeholder="A_UPHILL"
                                        className="mt-2 block
                                                   w-full min-w-0
                                                   border
                                                   border-white/20
                                                   rounded-md
                                                   px-3 py-3
                                                   bg-[#111511]/60
                                                   text-[#edf0e9]
                                                   outline-none
                                                   focus:border-[#c9d9bc]
                                                   focus:ring-1
                                                   focus:ring-[#c9d9bc]/30
                                                   transition-colors
                                                   duration-300
                                                   [color-scheme:dark]"
                                    />

                                </div>


                                {/* SLOPE */}

                                <div>

                                    <label
                                        htmlFor={`slope_deg_${idx}`}
                                        className="block break-words
                                                   text-sm font-medium
                                                   text-[#b4c1ae]"
                                    >

                                        slope_deg

                                    </label>

                                    <input
                                        type="number"
                                        step="any"
                                        id={`slope_deg_${idx}`}
                                        required
                                        value={zone.slope_deg}
                                        onChange={(e) =>
                                            handleZoneChange(
                                                idx,
                                                "slope_deg",
                                                e.target.value
                                            )
                                        }
                                        className="mt-2 block
                                                   w-full min-w-0
                                                   border
                                                   border-white/20
                                                   rounded-md
                                                   px-3 py-3
                                                   bg-[#111511]/60
                                                   text-[#edf0e9]
                                                   outline-none
                                                   focus:border-[#c9d9bc]
                                                   focus:ring-1
                                                   focus:ring-[#c9d9bc]/30
                                                   transition-colors
                                                   duration-300
                                                   [color-scheme:dark]"
                                    />

                                </div>


                                {/* ELEVATION */}

                                <div>

                                    <label
                                        htmlFor={`elevation_m_${idx}`}
                                        className="block break-words
                                                   text-sm font-medium
                                                   text-[#b4c1ae]"
                                    >

                                        elevation_m

                                    </label>

                                    <input
                                        type="number"
                                        step="any"
                                        id={`elevation_m_${idx}`}
                                        required
                                        value={zone.elevation_m}
                                        onChange={(e) =>
                                            handleZoneChange(
                                                idx,
                                                "elevation_m",
                                                e.target.value
                                            )
                                        }
                                        className="mt-2 block
                                                   w-full min-w-0
                                                   border
                                                   border-white/20
                                                   rounded-md
                                                   px-3 py-3
                                                   bg-[#111511]/60
                                                   text-[#edf0e9]
                                                   outline-none
                                                   focus:border-[#c9d9bc]
                                                   focus:ring-1
                                                   focus:ring-[#c9d9bc]/30
                                                   transition-colors
                                                   duration-300
                                                   [color-scheme:dark]"
                                    />

                                </div>


                                {/* MONSOON RAINFALL */}

                                <div>

                                    <label
                                        htmlFor={`rainfall_${idx}`}
                                        className="block break-words
                                                   text-sm font-medium
                                                   text-[#b4c1ae]"
                                    >

                                        avg_daily_monsoon_rainfall_mm

                                    </label>

                                    <input
                                        type="number"
                                        step="any"
                                        id={`rainfall_${idx}`}
                                        required
                                        value={
                                            zone.avg_daily_monsoon_rainfall_mm
                                        }
                                        onChange={(e) =>
                                            handleZoneChange(
                                                idx,
                                                "avg_daily_monsoon_rainfall_mm",
                                                e.target.value
                                            )
                                        }
                                        className="mt-2 block
                                                   w-full min-w-0
                                                   border
                                                   border-white/20
                                                   rounded-md
                                                   px-3 py-3
                                                   bg-[#111511]/60
                                                   text-[#edf0e9]
                                                   outline-none
                                                   focus:border-[#c9d9bc]
                                                   focus:ring-1
                                                   focus:ring-[#c9d9bc]/30
                                                   transition-colors
                                                   duration-300
                                                   [color-scheme:dark]"
                                    />

                                </div>

                            </div>

                        ))}

                    </div>


                    {/* ERROR MESSAGE */}

                    {error && (

                        <p className="text-sm
                                      text-[#f1a8a0]
                                      border border-red-400/30
                                      bg-red-400/10
                                      p-2 rounded">

                            {error}

                        </p>

                    )}


                    {/* SUBMIT BUTTON */}

                    <button
                        type="submit"
                        disabled={loading}
                        className="w-full
                                   bg-[#c9d9bc]
                                   hover:bg-[#e0ebd8]
                                   disabled:opacity-50
                                   text-[#111511]
                                   font-medium
                                   py-4 px-5
                                   rounded-full
                                   transition-colors
                                   duration-300"
                    >

                        {loading
                            ? "Running Assessment..."
                            : "Submit"
                        }

                    </button>

                </form>

            </section>


            {/* ======================================
                OUTPUT SECTION
            ====================================== */}

            <section className="min-w-0
                                p-5 md:p-8
                                border border-white/15
                                bg-white/[0.025]
                                rounded-lg
                                space-y-6">

                <div className="flex flex-wrap
                                items-center
                                justify-between gap-2">

                    <h2 className="text-3xl
                                   tracking-[-0.05em]
                                   font-medium
                                   text-[#c9d9bc]">

                        Output

                    </h2>

                    {result && (

                        <div className="flex items-center gap-2">

                            <span className="text-xs
                                             px-2 py-0.5
                                             rounded
                                             bg-white/10
                                             text-[#b4c1ae]">

                                source: {result.ml_source}

                            </span>

                            <button
                                type="button"
                                disabled={deletingId === result._id}
                                onClick={() =>
                                    handleDelete(result._id)
                                }
                                className="text-xs
                                           px-2 py-0.5
                                           rounded
                                           border border-red-400/40
                                           text-[#f1a8a0]
                                           hover:bg-red-400/10
                                           disabled:opacity-50"
                            >

                                {deletingId === result._id
                                    ? "Deleting..."
                                    : "Delete"
                                }

                            </button>

                        </div>

                    )}

                </div>


                {!result ? (

                    <p className="text-sm text-[#a4ada0]">

                        Submit the form or select a saved
                        record below to view output_1,
                        output_2, and output_3.

                    </p>

                ) : (

                    <div className="space-y-4 text-sm">


                        {/* OUTPUT 1 — REGIONAL HAZARD */}

                        <div className="p-5
                                        border border-white/15
                                        rounded-md
                                        bg-white/[0.025]
                                        break-words">

                            <h3 className="font-medium
                                           mb-3
                                           text-[#c9d9bc]">

                                output_1 — Regional Hazard:{" "}

                                <span className="uppercase">

                                    {
                                        result.output_1
                                            .regional_hazard_level
                                    }

                                </span>

                            </h3>

                            <p className="text-[#b4c1ae] mb-2">

                                {result.output_1.message}

                            </p>

                            <ul className="space-y-1">

                                {result.output_1.zones.map(z => (

                                    <li key={z.zone_id}>

                                        {z.zone_id}: score{" "}
                                        {z.susceptibility_score}{" "}
                                        ({z.hazard_level})

                                    </li>

                                ))}

                            </ul>

                        </div>


                        {/* OUTPUT 2 — VILLAGE ASSESSMENT */}

                        <div className="p-5
                                        border border-white/15
                                        rounded-md
                                        bg-white/[0.025]
                                        break-words">

                            <h3 className="font-medium
                                           mb-3
                                           text-[#c9d9bc]">

                                output_2 — Most Affected Village:{" "}

                                {
                                    result.output_2
                                        .most_affected_village
                                }

                            </h3>

                            <ul className="space-y-1">

                                {result.output_2.villages.map(v => (

                                    <li
                                        key={`${v.zone_id}-${v.village}`}
                                    >

                                        {v.village} ({v.zone_id}) —{" "}
                                        {v.hazard_level}, impact:{" "}
                                        {v.impact_score},
                                        access difficulty:{" "}
                                        {v.access_difficulty},
                                        roads:{" "}
                                        {v.access_roads.join(", ")}

                                    </li>

                                ))}

                            </ul>

                        </div>


                        {/* OUTPUT 3 — PRIORITY & ACCESS */}

                        <div className="p-5
                                        border border-white/15
                                        rounded-md
                                        bg-white/[0.025]
                                        break-words">

                            <h3 className="font-medium
                                           mb-3
                                           text-[#c9d9bc]">

                                output_3 — Priority & Access

                            </h3>

                            <p className="text-[#b4c1ae] mb-1">

                                {result.output_3.message}

                            </p>

                            <p>

                                Priority order:{" "}

                                {
                                    result.output_3
                                        .priority_order.join(" → ")
                                }

                            </p>

                            <p>

                                First priority access roads:{" "}

                                {
                                    result.output_3
                                        .first_priority_access_roads
                                        .join(", ")
                                }

                            </p>

                        </div>

                    </div>

                )}


                {/* ==================================
                    MONGODB ASSESSMENT HISTORY
                ================================== */}

                <div className="pt-4
                                border-t border-white/15">

                    <div className="flex flex-wrap
                                    items-center
                                    justify-between
                                    gap-2 mb-2">

                        <h3 className="text-base
                                       font-medium
                                       text-[#c9d9bc]">

                            Recent Saved Assessments (MongoDB)

                        </h3>

                        {history.length > 0 && (

                            <button
                                type="button"
                                disabled={deletingId === "all"}
                                onClick={handleClearAll}
                                className="text-xs
                                           text-[#f1a8a0]
                                           hover:underline
                                           disabled:opacity-50"
                            >

                                {deletingId === "all"
                                    ? "Clearing..."
                                    : "Clear All"
                                }

                            </button>

                        )}

                    </div>


                    {historyLoading ? (

                        <p className="text-xs text-[#a4ada0]">

                            Loading...

                        </p>

                    ) : history.length === 0 ? (

                        <p className="text-xs text-[#a4ada0]">

                            No saved records yet.

                        </p>

                    ) : (

                        <ul className="space-y-1 text-xs">

                            {history.map(item => (

                                <li
                                    key={item._id}
                                    className="flex items-center
                                               justify-between
                                               gap-3 p-3
                                               rounded-md
                                               hover:bg-white/5
                                               border
                                               border-transparent
                                               hover:border-white/15
                                               transition-colors
                                               duration-300"
                                >

                                    <button
                                        type="button"
                                        onClick={() =>
                                            setResult(item)
                                        }
                                        className="text-left flex-1"
                                    >

                                        Region{" "}

                                        <strong>

                                            {item.region_id}

                                        </strong>

                                        {" — "}

                                        {
                                            item.output_1
                                                .regional_hazard_level
                                        }

                                        {" ("}

                                        {item.zones.length} zone

                                        {
                                            item.zones.length === 1
                                                ? ""
                                                : "s"
                                        }

                                        {") · "}

                                        {
                                            new Date(
                                                item.createdAt
                                            ).toLocaleString()
                                        }

                                    </button>


                                    <button
                                        type="button"
                                        disabled={
                                            deletingId === item._id
                                        }
                                        onClick={() =>
                                            handleDelete(item._id)
                                        }
                                        className="text-[#f1a8a0]
                                                   hover:underline
                                                   shrink-0
                                                   disabled:opacity-50"
                                    >

                                        {deletingId === item._id
                                            ? "Deleting..."
                                            : "Delete"
                                        }

                                    </button>

                                </li>

                            ))}

                        </ul>

                    )}

                </div>

            </section>

        </main>

    </div>
);
}
