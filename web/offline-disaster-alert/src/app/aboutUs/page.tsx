
"use client";

import { useEffect, useRef } from "react";
import gsap from "gsap";
import { ScrollTrigger } from "gsap/ScrollTrigger";

gsap.registerPlugin(ScrollTrigger);



// ==========================================
// TEAM MEMBERS
// ==========================================

const TEAM = [
    {
        name: "Mayank",
        role: "Front End",
        image: "mayank.png"
    },
    {
        name: "Suhas",
        role: "Back End",
        image: "suhas.png"
    },
    {
        name: "Gagan",
        role: "Offline Connectivity",
        image: "gagan.png"
    },
    {
        name: "Janya",
        role: "AI Model",
        image: "janya.png"
    }
];


function MissionSection() {

    const missionRef = useRef(null);
    const stageRef = useRef(null);
    const cubeRef = useRef(null);
    const hoverRef = useRef(null);

    const features = [
        {
            number: "01",
            title: "Offline Connectivity",
            description:
                "Communicate without relying on conventional internet infrastructure.",
            rotation: "rotateY(0deg)"
        },
        {
            number: "02",
            title: "Artificial Intelligence",
            description:
                "Intelligent assistance designed to support decision-making during emergencies.",
            rotation: "rotateY(90deg)"
        },
        {
            number: "03",
            title: "Device Discovery",
            description:
                "Discover nearby devices and establish local connections.",
            rotation: "rotateY(180deg)"
        },
        {
            number: "04",
            title: "Data Sharing",
            description:
                "Exchange messages and essential information between connected devices.",
            rotation: "rotateY(270deg)"
        },
        {
            number: "05",
            title: "Our Mission",
            description:
                "When networks fail, connections shouldn't.",
            rotation: "rotateX(90deg)"
        },
        {
            number: "06",
            title: "Disaster Response",
            description:
                "Help isolated communities remain connected when conventional communication fails.",
            rotation: "rotateX(-90deg)"
        }
    ];


    useEffect(() => {

        const section = missionRef.current;
        const stage = stageRef.current;
        const cube = cubeRef.current;
        const hoverLayer = hoverRef.current;

        if (!section || !stage || !cube || !hoverLayer)
            return;


        // =====================================
        // ROTATION AND MOMENTUM
        // =====================================

        const rotation = {
            x: -14,
            y: 24
        };

        const velocity = {
            x: 0,
            y: 0.12
        };

        let dragging = false;
        let hovering = false;
        let pointerId = null;

        let lastX = 0;
        let lastY = 0;

        const reducedMotion = window.matchMedia(
            "(prefers-reduced-motion: reduce)"
        ).matches;


        // =====================================
        // RESPONSIVE CUBE DIMENSIONS
        // =====================================

        const resize = () => {

            const size = Math.min(
                stage.clientWidth * 0.62,
                stage.clientHeight * 0.62,
                600
            );

            cube.style.setProperty(
                "--mission-cube-size",
                `${size}px`
            );

            cube.style.setProperty(
                "--mission-cube-depth",
                `${size / 2}px`
            );

        };

        const observer = new ResizeObserver(resize);

        observer.observe(stage);

        resize();


        // =====================================
        // SMOOTH ROTATION LOOP
        // =====================================

        const render = () => {

            const dt = Math.min(
                gsap.ticker.deltaRatio(60),
                2
            );

            if (!dragging) {

                rotation.x += velocity.x * dt;
                rotation.y += velocity.y * dt;

                velocity.x *= Math.pow(0.94, dt);

                const idleSpeed =
                    hovering || reducedMotion
                        ? 0
                        : 0.12;

                velocity.y +=
                    (idleSpeed - velocity.y)
                    * 0.035 * dt;

            }

            cube.style.transform = `
                rotateX(${rotation.x}deg)
                rotateY(${rotation.y}deg)
            `;

        };

        gsap.ticker.add(render);


        // =====================================
        // DRAG INTERACTION
        // =====================================

        const pointerDown = e => {

            if (dragging) return;

            if (e.pointerType === "mouse" && e.button !== 0)
                return;

            dragging = true;
            pointerId = e.pointerId;

            lastX = e.clientX;
            lastY = e.clientY;

            velocity.x = 0;
            velocity.y = 0;

            stage.setPointerCapture(e.pointerId);

            stage.style.cursor = "grabbing";

            gsap.to(hoverLayer, {
                scale: 0.97,
                duration: 0.4,
                ease: "power3.out",
                overwrite: "auto"
            });

        };


        const pointerMove = e => {

            if (!dragging || e.pointerId !== pointerId)
                return;

            const dx = e.clientX - lastX;
            const dy = e.clientY - lastY;

            velocity.x = Math.max(
                -15,
                Math.min(15, -dy * 0.45)
            );

            velocity.y = Math.max(
                -15,
                Math.min(15, dx * 0.45)
            );

            rotation.x += -dy * 0.45;
            rotation.y += dx * 0.45;

            lastX = e.clientX;
            lastY = e.clientY;

        };


        const pointerUp = e => {

            if (!dragging || e.pointerId !== pointerId)
                return;

            dragging = false;
            pointerId = null;

            stage.style.cursor = "grab";

            if (stage.hasPointerCapture(e.pointerId)) {

                stage.releasePointerCapture(e.pointerId);

            }

            if (reducedMotion) {

                velocity.x = 0;
                velocity.y = 0;

            }

            gsap.to(hoverLayer, {
                scale: 1,
                duration: 0.9,
                ease: "elastic.out(1, 0.5)",
                overwrite: "auto"
            });

        };


        // =====================================
        // ELASTIC HOVER JERK
        // =====================================

        const pointerEnter = () => {

            hovering = true;

            if (dragging || reducedMotion) return;

            gsap.killTweensOf(hoverLayer);

            gsap.fromTo(
                hoverLayer,
                {
                    y: -24,
                    rotationZ: -9,
                    scale: 1.025
                },
                {
                    y: 0,
                    rotationZ: 0,
                    scale: 1,
                    duration: 1.8,
                    ease: "elastic.out(1, 0.3)",
                    overwrite: true
                }
            );

        };


        const pointerLeave = () => {

            hovering = false;

            if (dragging) return;

            gsap.to(hoverLayer, {
                y: 0,
                rotationZ: 0,
                scale: 1,
                duration: 1.2,
                ease: "elastic.out(1, 0.45)",
                overwrite: true
            });

        };


        // =====================================
        // KEYBOARD ROTATION
        // =====================================

        const keyDown = e => {

            const directions = {
                ArrowLeft: [0, -45],
                ArrowRight: [0, 45],
                ArrowUp: [-45, 0],
                ArrowDown: [45, 0]
            };

            const direction = directions[e.key];

            if (!direction) return;

            e.preventDefault();

            velocity.x = 0;
            velocity.y = 0;

            gsap.to(rotation, {
                x: rotation.x + direction[0],
                y: rotation.y + direction[1],
                duration: reducedMotion ? 0 : 0.8,
                ease: "power3.out",
                overwrite: true
            });

        };


        stage.addEventListener(
            "pointerdown", pointerDown
        );

        stage.addEventListener(
            "pointermove", pointerMove
        );

        stage.addEventListener(
            "pointerup", pointerUp
        );

        stage.addEventListener(
            "pointercancel", pointerUp
        );

        stage.addEventListener(
            "lostpointercapture", pointerUp
        );

        hoverLayer.addEventListener(
            "pointerenter", pointerEnter
        );

        hoverLayer.addEventListener(
            "pointerleave", pointerLeave
        );

        stage.addEventListener(
            "keydown", keyDown
        );


        // =====================================
        // SECTION ENTRANCE ANIMATIONS
        // =====================================

        const ctx = gsap.context(() => {

            if (reducedMotion) return;

            const entrance = gsap.timeline({

                scrollTrigger: {
                    trigger: section,
                    start: "top 90%",
                    once: true
                }

            });

            entrance.from(
                ".mission-section-label",
                {
                    opacity: 0,
                    y: 15,
                    duration: 0.8,
                    ease: "power3.out"
                }
            );

            entrance.from(
                ".mission-section-divider",
                {
                    scaleX: 0,
                    transformOrigin: "left center",
                    duration: 1.2,
                    ease: "expo.inOut"
                },
                "-=0.5"
            );

            entrance.from(
                ".mission-title-word",
                {
                    yPercent: 110,
                    opacity: 0,
                    duration: 1.4,
                    stagger: 0.08,
                    ease: "expo.out"
                },
                "-=0.7"
            );

            entrance.from(
                ".mission-introduction",
                {
                    y: 25,
                    opacity: 0,
                    duration: 1.2,
                    ease: "power3.out"
                },
                "-=0.9"
            );

            entrance.from(
                ".mission-cube-entrance",
                {
                    opacity: 0,
                    y: 65,
                    scale: 0.85,
                    duration: 1.8,
                    ease: "expo.out"
                },
                "-=0.8"
            );

        }, section);


        // =====================================
        // ISOLATED CLEANUP
        // =====================================

        return () => {

            ctx.revert();

            observer.disconnect();

            gsap.ticker.remove(render);

            gsap.killTweensOf([
                hoverLayer,
                rotation
            ]);

            stage.removeEventListener(
                "pointerdown", pointerDown
            );

            stage.removeEventListener(
                "pointermove", pointerMove
            );

            stage.removeEventListener(
                "pointerup", pointerUp
            );

            stage.removeEventListener(
                "pointercancel", pointerUp
            );

            stage.removeEventListener(
                "lostpointercapture", pointerUp
            );

            hoverLayer.removeEventListener(
                "pointerenter", pointerEnter
            );

            hoverLayer.removeEventListener(
                "pointerleave", pointerLeave
            );

            stage.removeEventListener(
                "keydown", keyDown
            );

        };

    }, []);


    return (

        <section
            ref={missionRef}
            className="relative w-full
                       pt-16 md:pt-24
                       pb-20 md:pb-32"
        >


            {/* SECTION LABEL */}

            <div className="mission-section-label
                            flex items-center
                            justify-between
                            text-[11px]
                            font-mono
                            tracking-wider
                            text-[#9ba496]">

                <span>creAIte / Our Purpose</span>

                <span>01 — OUR MISSION</span>

            </div>


            <div className="mission-section-divider
                            h-px bg-white/20
                            mt-5 mb-12"/>


            {/* SECTION HEADING */}

            <h1
                aria-label="Built for the unexpected."
                className="flex flex-wrap
                           gap-x-[0.23em]
                           text-[clamp(3rem,8vw,8rem)]
                           leading-[1.05]
                           tracking-[-0.075em]
                           font-medium"
            >

                {["Built", "for", "the", "unexpected."]
                    .map((word, index) => (

                    <span
                        key={index}
                        aria-hidden="true"
                        className="overflow-hidden
                                   inline-block
                                   pb-2"
                    >

                        <span
                            className="mission-title-word
                                       inline-block"
                            style={{
                                color: index === 3
                                    ? "#c9d9bc"
                                    : "#edf0e9"
                            }}
                        >

                            {word}

                        </span>

                    </span>

                ))}

            </h1>


            {/* SECTION INTRODUCTION */}

            <div className="mission-introduction
                            flex flex-col md:flex-row
                            md:items-end
                            md:justify-between
                            gap-6 mt-8">

                <p className="max-w-[680px]
                              text-base md:text-lg
                              leading-[1.8]
                              text-[#a4ada0]">

                    At creAIte, we believe communication
                    should remain accessible even when
                    conventional networks fail. By combining
                    offline connectivity, artificial intelligence
                    and local data sharing, our project aims
                    to support communities during emergencies
                    and unexpected disruptions.

                </p>

                <span className="font-mono
                                 text-[10px]
                                 tracking-widest
                                 text-[#879281]">

                    OFFLINE. CONNECTED. RESILIENT.

                </span>

            </div>


            {/* =====================================
                INTERACTIVE 3D FEATURE CONTAINER
            ===================================== */}

            <div
                ref={stageRef}
                tabIndex={0}
                aria-label="Interactive feature cube. Drag or use arrow keys to rotate."
                className="relative w-full
                           flex items-center justify-center
                           h-[480px]
                           sm:h-[650px]
                           lg:h-[850px]
                           mt-8
                           cursor-grab
                           select-none
                           focus-visible:outline
                           focus-visible:outline-[#c9d9bc]"
                style={{
                    perspective: "1800px",
                    touchAction: "pan-y"
                }}
            >


                {/* SUBTLE BACKGROUND GLOW */}

                <div
                    aria-hidden="true"
                    className="absolute
                               left-1/2 top-1/2
                               -translate-x-1/2
                               -translate-y-1/2
                               w-[65%] aspect-square
                               rounded-full
                               pointer-events-none"
                    style={{
                        background:
                            "radial-gradient(circle, " +
                            "rgba(130,160,115,0.07), " +
                            "transparent 70%)"
                    }}
                />


                {/* ENTRANCE ANIMATION LAYER */}

                <div
                    className="mission-cube-entrance"
                    style={{
                        transformStyle: "preserve-3d"
                    }}
                >


                    {/* ELASTIC HOVER LAYER */}

                    <div
                        ref={hoverRef}
                        style={{
                            transformStyle: "preserve-3d",
                            willChange: "transform"
                        }}
                    >


                        {/* ROTATING CUBE */}

                        <div
                            ref={cubeRef}
                            className="relative"
                            style={{
                                "--mission-cube-size": "300px",
                                "--mission-cube-depth": "150px",
                                width: "var(--mission-cube-size)",
                                height: "var(--mission-cube-size)",
                                transformStyle: "preserve-3d",
                                transform:
                                    "rotateX(-14deg) rotateY(24deg)",
                                willChange: "transform",
                                containerType: "inline-size"
                            }}
                        >

                            {features.map(feature => (

                                <div
                                    key={feature.number}
                                    className="absolute inset-0
                                               flex flex-col
                                               justify-between
                                               overflow-hidden
                                               border
                                               border-[#9cba8b]/50"
                                    style={{
                                        transform:
                                            `${feature.rotation} ` +
                                            `translateZ(var(--mission-cube-depth))`,

                                        backfaceVisibility: "hidden",

                                        padding: "8%",

                                        background:
                                            "linear-gradient(145deg, " +
                                            "#354334 0%, " +
                                            "#242f25 45%, " +
                                            "#19221b 100%)",

                                        boxShadow:
                                            "inset 0 0 70px " +
                                            "rgba(0,0,0,0.15)"
                                    }}
                                >


                                    {/* FACE HEADER */}

                                    <div className="flex
                                                    justify-between
                                                    items-center
                                                    border-b
                                                    border-[#c9d9bc]/20
                                                    pb-4">

                                        <span
                                            className="font-mono
                                                       tracking-widest
                                                       text-[#c9d9bc]"
                                            style={{
                                                fontSize: "3cqw"
                                            }}
                                        >

                                            creAIte

                                        </span>

                                        <span
                                            className="font-mono
                                                       text-[#a4ada0]"
                                            style={{
                                                fontSize: "3cqw"
                                            }}
                                        >

                                            {feature.number} / 06

                                        </span>

                                    </div>


                                    {/* FEATURE NUMBER */}

                                    <span
                                        aria-hidden="true"
                                        className="absolute
                                                   right-[7%]
                                                   top-[15%]
                                                   font-medium
                                                   tracking-tighter
                                                   text-white/[0.035]
                                                   pointer-events-none"
                                        style={{
                                            fontSize: "45cqw"
                                        }}
                                    >

                                        {feature.number}

                                    </span>


                                    {/* FEATURE TITLE */}

                                    <h2
                                        className="relative
                                                   font-medium
                                                   leading-[1.02]
                                                   tracking-[-0.055em]
                                                   text-[#edf0e9]"
                                        style={{
                                            fontSize: "11cqw"
                                        }}
                                    >

                                        {feature.title}

                                    </h2>


                                    {/* FEATURE DESCRIPTION */}

                                    <p
                                        className="relative
                                                   leading-relaxed
                                                   text-[#b4c1ae]"
                                        style={{
                                            fontSize: "4.3cqw"
                                        }}
                                    >

                                        {feature.description}

                                    </p>


                                    {/* FACE FOOTER */}

                                    <div className="border-t
                                                    border-[#c9d9bc]/20
                                                    pt-4">

                                        <span
                                            className="font-mono
                                                       tracking-wider
                                                       text-[#879b80]"
                                            style={{
                                                fontSize: "2.6cqw"
                                            }}
                                        >

                                            DESIGNED FOR THE UNEXPECTED

                                        </span>

                                    </div>

                                </div>

                            ))}

                        </div>

                    </div>

                </div>

            </div>


            {/* INTERACTION INSTRUCTIONS */}

            <div className="flex flex-col
                            items-center gap-3">

                <div className="flex items-center
                                gap-3
                                text-[#c9d9bc]">

                    <svg
                        width="20"
                        height="20"
                        viewBox="0 0 24 24"
                        fill="none"
                        stroke="currentColor"
                        strokeWidth="1.3"
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        aria-hidden="true"
                    >

                        <path d="M12 3v18M3 12h18"/>
                        <path d="m9 6 3-3 3 3"/>
                        <path d="m9 18 3 3 3-3"/>
                        <path d="m6 9-3 3 3 3"/>
                        <path d="m18 9 3 3-3 3"/>

                    </svg>

                    <span className="text-[11px]
                                     font-mono
                                     tracking-widest">

                        DRAG TO EXPLORE

                    </span>

                </div>

                <p className="text-xs
                              text-[#879281]
                              text-center">


                </p>

            </div>


            {/* SECTION FOOTER */}

            

        </section>

    );

}

export default function Home() {

    const pageRef = useRef(null);
    const navRef = useRef(null);
    const teamRef = useRef(null);


    // ==========================================
    // PAGE ENTRANCE
    // ==========================================

    useEffect(() => {

        const ctx = gsap.context(() => {

            gsap.from(".navigation", {
                y: -30,
                opacity: 0,
                duration: 1.2,
                ease: "expo.out"
            });

        }, pageRef);

        return () => ctx.revert();

    }, []);


    // ==========================================
    // ORIGINAL ELASTIC NAVIGATION BAR
    // ==========================================

    useEffect(() => {

        const nav = navRef.current;

        if (!nav) return;

        const base = nav.querySelector (".original-border");
        const border = nav.querySelector(".elastic-border");
        const indicator = nav.querySelector(".indicator");

        const items = [
            ...nav.querySelectorAll(".nav-item")
        ];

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


        const move = e => {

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


        // ORIGINAL SPRING PHYSICS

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

        };

    }, []);


    // ==========================================
    // ORIGINAL MAGNETIC BUTTONS
    // ==========================================

    const magnetic = {

        onPointerMove: e => {

            const el = e.currentTarget;

            if (el.disabled) return;

            const rect = el.getBoundingClientRect();

            gsap.to(el, {

                x: (
                    e.clientX - rect.left - rect.width / 2
                ) * 0.12,

                y: (
                    e.clientY - rect.top - rect.height / 2
                ) * 0.18,

                duration: 0.5,
                ease: "power3.out",
                overwrite: "auto"

            });

        },

        onPointerLeave: e => {

            gsap.to(e.currentTarget, {

                x: 0,
                y: 0,
                scale: 1,
                duration: 0.9,
                ease: "elastic.out(1, 0.5)",
                overwrite: true

            });

        },

        onPointerDown: e => {

            gsap.to(e.currentTarget, {

                scale: 0.94,
                duration: 0.2,
                ease: "power3.out"

            });

        },

        onPointerUp: e => {

            gsap.to(e.currentTarget, {

                scale: 1,
                duration: 0.6,
                ease: "elastic.out(1, 0.5)"

            });

        },

        onPointerCancel: e => {

            gsap.to(e.currentTarget, {

                x: 0,
                y: 0,
                scale: 1,
                duration: 0.4

            });

        }

    };


    // ==========================================
    // INTERACTIVE FLOATING TYPOGRAPHY
    // ==========================================

    const headingHover = e => {

        const letters = [
            ...e.currentTarget.querySelectorAll(
                ".floating-letter"
            )
        ];

        const rect =
            e.currentTarget.getBoundingClientRect();

        const cursorX = e.clientX - rect.left;

        letters.forEach((letter, index) => {

            const distance = Math.abs(
                cursorX -
                letter.offsetLeft -
                letter.offsetWidth / 2
            );

            const influence = Math.exp(
                -(distance * distance) / (110 * 110)
            );

            gsap.to(letter, {

                y: -30 * influence,

                rotation:
                    (index % 2 === 0 ? -7 : 7)
                    * influence,

                scale: 1 + 0.08 * influence,

                duration: 0.65,

                ease: "power3.out",

                overwrite: "auto"

            });

        });

    };


    const headingLeave = e => {

        gsap.to(
            e.currentTarget.querySelectorAll(
                ".floating-letter"
            ),
            {

                y: 0,
                rotation: 0,
                scale: 1,

                duration: 1.4,

                stagger: {
                    each: 0.025,
                    from: "center"
                },

                ease: "elastic.out(1, 0.35)",

                overwrite: true

            }
        );

    };


    // ==========================================
    // MEMBER PHOTO — FLOAT AND 3D TILT
    // ==========================================

    const photoEnter = e => {

        const card = e.currentTarget.querySelector(
            ".photo-surface"
        );

        gsap.to(card, {

            y: -12,
            scale: 1.035,

            duration: 0.7,

            ease: "power3.out",

            overwrite: "auto"

        });

    };


    const photoMove = e => {

        const el = e.currentTarget;

        const card = el.querySelector(
            ".photo-surface"
        );

        const image = el.querySelector(
            ".profile-image"
        );

        const rect = el.getBoundingClientRect();

        const x =
            (e.clientX - rect.left) / rect.width - 0.5;

        const y =
            (e.clientY - rect.top) / rect.height - 0.5;


        gsap.to(card, {

            rotationY: x * 16,
            rotationX: -y * 16,

            transformPerspective: 1000,

            duration: 0.65,

            ease: "power3.out",

            overwrite: "auto"

        });


        gsap.to(image, {

            x: x * 12,
            y: y * 12,
            scale: 1.08,

            duration: 0.8,

            ease: "power3.out",

            overwrite: "auto"

        });

    };


    const photoLeave = e => {

        const card = e.currentTarget.querySelector(
            ".photo-surface"
        );

        const image = e.currentTarget.querySelector(
            ".profile-image"
        );


        gsap.to(card, {

            y: 0,
            scale: 1,
            rotationX: 0,
            rotationY: 0,

            duration: 1.2,

            ease: "elastic.out(1, 0.5)",

            overwrite: true

        });


        gsap.to(image, {

            x: 0,
            y: 0,
            scale: 1,

            duration: 1,

            ease: "power3.out",

            overwrite: true

        });

    };


    // ==========================================
    // MEMBER NAME — FLOATING LETTERS
    // ==========================================

    const nameEnter = e => {

        const letters = e.currentTarget.querySelectorAll(
            ".name-letter"
        );

        gsap.to(letters, {

            y: -7,
            rotation: -3,
            color: "#c9d9bc",

            duration: 0.65,

            stagger: 0.035,

            ease: "back.out(2)",

            overwrite: true

        });

    };


    const nameLeave = e => {

        const letters = e.currentTarget.querySelectorAll(
            ".name-letter"
        );

        gsap.to(letters, {

            y: 0,
            rotation: 0,
            color: "#edf0e9",

            duration: 1,

            stagger: 0.025,

            ease: "elastic.out(1, 0.45)",

            overwrite: true

        });

    };


    // ==========================================
    // ROLE HOVER ANIMATION
    // ==========================================

    const roleEnter = e => {

        gsap.to(e.currentTarget, {

            y: -6,
            color: "#c9d9bc",

            duration: 0.6,

            ease: "power3.out",

            overwrite: true

        });

    };


    const roleLeave = e => {

        gsap.to(e.currentTarget, {

            y: 0,
            color: "#edf0e9",

            duration: 1,

            ease: "elastic.out(1, 0.45)",

            overwrite: true

        });

    };


    // ==========================================
    // TEAM SECTION — SCROLL ANIMATIONS
    // ==========================================

    useEffect(() => {

        const section = teamRef.current;

        if (!section) return;

        const ctx = gsap.context(() => {

            const members = gsap.utils.toArray(
                ".team-member"
            );


            // HEADING LETTER ENTRANCE

            gsap.from(".heading-letter", {

                yPercent: 110,
                rotation: 8,
                opacity: 0,

                duration: 1.5,

                stagger: 0.045,

                ease: "expo.out",

                scrollTrigger: {

                    trigger: ".meet-heading",
                    start: "top 95%",
                    once: true

                }

            });


            // INTRODUCTION TEXT

            gsap.from(".team-description", {

                opacity: 0,
                y: 20,

                duration: 1.2,

                ease: "expo.out",

                scrollTrigger: {

                    trigger: ".team-description",
                    start: "top 95%",
                    once: true

                }

            });


            // SECTION DIVIDER

            gsap.from(".team-divider", {

                scaleX: 0,

                transformOrigin: "left center",

                duration: 1.5,

                ease: "expo.inOut",

                scrollTrigger: {

                    trigger: section,
                    start: "top 95%",
                    once: true

                }

            });


            // INITIAL CONNECTOR STATE

            gsap.set(".team-connector", {
                width: "8%"
            });

            gsap.set(".member-role", {
                opacity: 0.4
            });


            // MASTER SCROLL TIMELINE

            const timeline = gsap.timeline({

                scrollTrigger: {

                    trigger: section,

                    start: "top 85%",

                    end: "bottom bottom",

                    scrub: 1.5,

                    invalidateOnRefresh: true

                }

            });


            // SEQUENTIAL CONNECTOR ANIMATION

            members.forEach((member, index) => {

                const connector = member.querySelector(
                    ".team-connector"
                );

                const role = member.querySelector(
                    ".member-role"
                );

                const photo = member.querySelector(
                    ".member-photo"
                );


                timeline.to(connector, {

                    width: "100%",

                    duration: 1,

                    ease: "none"

                }, index * 0.75);


                timeline.to(role, {

                    opacity: 1,

                    duration: 1,

                    ease: "none"

                }, index * 0.75);


                // MEMBER PHOTO ENTRANCE

                gsap.fromTo(photo, {

                    opacity: 0,
                    y: 40,
                    scale: 0.95

                }, {

                    opacity: 1,
                    y: 0,
                    scale: 1,

                    duration: 1.5,

                    ease: "expo.out",

                    scrollTrigger: {

                        trigger: member,
                        start: "top 95%",
                        once: true

                    }

                });

            });

        }, teamRef);

        return () => ctx.revert();

    }, []);


    // ==========================================
    // CLEAN UP HOVER ANIMATIONS
    // ==========================================

    useEffect(() => {

        const section = teamRef.current;

        return () => {

            if (!section) return;

            gsap.killTweensOf(
                section.querySelectorAll(
                    ".floating-letter, .photo-surface, " +
                    ".profile-image, .name-letter, .role-text"
                )
            );

        };

    }, []);


    // ==========================================
    // USER INTERFACE
    // ==========================================

    return (

        <div
            ref={pageRef}
            className="relative min-h-screen w-full
                       bg-[#111511] text-[#edf0e9]
                       selection:bg-[#c9d9bc]
                       selection:text-black"
        >


            {/* ==================================
                ORIGINAL NAVIGATION BAR
            ================================== */}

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
                                       rounded-full bg-[#edf0e9]
                                       opacity-0 pointer-events-none"
                        />


                        {/* {["Home", "Bluetooth", "About Us"]
                            .map(item => (

                            <li
                                key={item}
                                className="nav-item relative z-10"
                                style={{ color: "#ffffff" }}
                            >

                                <button
                                    {...magnetic}
                                    className="px-4 sm:px-8 py-3
                                               text-sm font-medium
                                               rounded-full
                                               cursor-pointer
                                               whitespace-nowrap"
                                >

                                    {item}

                                </button>

                            </li>

                        ))
                        } */}
                        {[
    { name: "Home", href: "/" },
    { name: "Bluetooth", href: "/bluetooth" },
    { name: "About Us", href: "/aboutUs" }
].map(item => (

    <li
        key={item.name}
        className="nav-item relative z-10"
        style={{ color: "#ffffff" }}
    >

        <a
            href={item.href}
            {...magnetic}
            className="px-4 sm:px-8 py-3
                       text-sm font-medium
                       rounded-full
                       cursor-pointer
                       whitespace-nowrap"
        >
            {item.name}
        </a>

    </li>

))}

                    </ul>

                </nav>

            </div>


            {/* ==================================
                MAIN CONTENT
            ================================== */}

            <main className="max-w-[1440px]
                             mx-auto px-5
                             md:px-12 lg:px-20">
                                    <MissionSection />

                {/* ==================================
                    MEET THE TEAM
                ================================== */}

                <section
                    ref={teamRef}
                    className="relative w-full
                               pt-20 md:pt-28
                               pb-32 md:pb-48"
                >


                    {/* SECTION LABEL */}

                    <div className="flex justify-between
                                    items-center
                                    text-[11px]
                                    font-mono
                                    tracking-wider
                                    text-[#9ba496]">

                        <span>creAIte / Our Team</span>

                        <span>01 — THE TEAM</span>

                    </div>


                    <div className="team-divider
                                    h-px bg-white/20
                                    mt-5 mb-12"/>


                    {/* ==================================
                        INTERACTIVE HEADING
                    ================================== */}

                    <div className="relative py-8">

                        <h1
                            aria-label="Meet the team."
                            onPointerMove={headingHover}
                            onPointerLeave={headingLeave}
                            className="meet-heading
                                       relative
                                       flex flex-wrap
                                       gap-x-[0.23em]
                                       gap-y-2
                                       text-[clamp(3.5rem,11vw,10rem)]
                                       leading-[1.05]
                                       tracking-[-0.075em]
                                       font-medium
                                       select-none
                                       cursor-default"
                        >

                            {["Meet", "the", "team."]
                                .map((word, i) => (

                                <span
                                    key={i}
                                    aria-hidden="true"
                                    className="inline-flex
                                               whitespace-nowrap"
                                >

                                    {word.split("")
                                        .map((letter, j) => (

                                        <span
                                            key={j}
                                            className="floating-letter
                                                       inline-block"
                                            style={{
                                                color: i === 2
                                                    ? "#c9d9bc"
                                                    : "#edf0e9"
                                            }}
                                        >

                                            <span className="heading-letter
                                                             inline-block">

                                                {letter}

                                            </span>

                                        </span>

                                    ))}

                                </span>

                            ))}

                        </h1>

                    </div>


                    {/* INTRODUCTION */}

                    <p className="team-description
                                  mt-2
                                  text-sm md:text-base
                                  text-[#a4ada0]
                                  max-w-[450px]
                                  leading-relaxed">

                        Four minds. One shared purpose.

                    </p>


                    {/* ==================================
                        TEAM MEMBERS
                    ================================== */}

                    <div className="flex flex-col
                                    gap-24 md:gap-36
                                    mt-24 md:mt-32">

                        {TEAM.map((member, index) => (

                            <article
                                key={member.name}
                                className="team-member
                                           flex items-center
                                           w-full
                                           gap-4 sm:gap-8
                                           md:gap-12"
                            >


                                {/* ==================================
                                    MEMBER PHOTO AND NAME
                                ================================== */}

                                <div className="member-photo
                                                shrink-0
                                                w-[95px]
                                                sm:w-[150px]
                                                md:w-[220px]
                                                lg:w-[260px]">


                                    {/* STABLE HOVER AREA */}

                                    <div
                                        onPointerEnter={photoEnter}
                                        onPointerMove={photoMove}
                                        onPointerLeave={photoLeave}
                                        className="relative
                                                   aspect-[4/5]
                                                   cursor-default"
                                    >


                                        {/* FLOATING PHOTO SURFACE */}

                                        <div className="photo-surface
                                                        absolute inset-0
                                                        overflow-hidden
                                                        rounded-[6px]
                                                        border border-white/20
                                                        bg-[#202820]">

                                            <img
                                                src={member.image}
                                                alt={`${member.name} — profile placeholder`}
                                                draggable={false}
                                                className="profile-image
                                                           absolute inset-0
                                                           w-full h-full
                                                           object-cover
                                                           pointer-events-none
                                                           select-none"
                                            />


                                            {/* MEMBER NUMBER */}

                                            <span className="absolute
                                                             top-3 left-3
                                                             text-[10px]
                                                             font-mono
                                                             text-[#c9d9bc]
                                                             bg-[#111511]/70
                                                             backdrop-blur-md
                                                             px-3 py-2
                                                             rounded
                                                             pointer-events-none">

                                                0{index + 1}

                                            </span>

                                        </div>

                                    </div>


                                    {/* INTERACTIVE MEMBER NAME */}

                                    <h2
                                        aria-label={member.name}
                                        onPointerEnter={nameEnter}
                                        onPointerLeave={nameLeave}
                                        className="mt-5
                                                   text-xl
                                                   sm:text-3xl
                                                   md:text-4xl
                                                   tracking-[-0.05em]
                                                   font-medium
                                                   cursor-default
                                                   select-none"
                                    >

                                        {member.name.split("")
                                            .map((letter, i) => (

                                            <span
                                                key={i}
                                                aria-hidden="true"
                                                className="name-letter
                                                           inline-block"
                                            >

                                                {letter}

                                            </span>

                                        ))}

                                    </h2>

                                </div>


                                {/* ==================================
                                    CONNECTOR AND ROLE
                                ================================== */}

                                <div className="relative
                                                flex-1
                                                min-w-0
                                                pb-8">


                                    {/* AVAILABLE CONNECTOR SPACE */}

                                    <div className="relative
                                                    mr-[90px]
                                                    sm:mr-[155px]
                                                    md:mr-[240px]
                                                    lg:mr-[290px]">


                                        {/* EXPANDING LINE */}

                                        <div
                                            className="team-connector
                                                       relative
                                                       h-px
                                                       bg-[#c9d9bc]"
                                            style={{
                                                width: "8%"
                                            }}
                                        >


                                            {/* STARTING DOT */}

                                            <span className="absolute
                                                             left-0
                                                             top-1/2
                                                             -translate-x-1/2
                                                             -translate-y-1/2
                                                             w-[7px]
                                                             h-[7px]
                                                             rounded-full
                                                             bg-[#c9d9bc]"/>


                                            {/* MOVING END DOT */}

                                            <span className="absolute
                                                             right-0
                                                             top-1/2
                                                             translate-x-1/2
                                                             -translate-y-1/2
                                                             w-[7px]
                                                             h-[7px]
                                                             rounded-full
                                                             bg-[#c9d9bc]"/>


                                            {/* ROLE ATTACHED TO ENDPOINT */}

                                            <div className="member-role
                                                            absolute
                                                            left-full
                                                            top-1/2
                                                            -translate-y-1/2
                                                            ml-3 sm:ml-5
                                                            md:ml-8
                                                            w-[78px]
                                                            sm:w-[130px]
                                                            md:w-[200px]
                                                            lg:w-[250px]">

                                                <div
                                                    onPointerEnter={roleEnter}
                                                    onPointerLeave={roleLeave}
                                                    className="relative
                                                               cursor-default"
                                                >

                                                    <p className="text-[8px]
                                                                  sm:text-[10px]
                                                                  md:text-[11px]
                                                                  font-mono
                                                                  tracking-wider
                                                                  text-[#879281]
                                                                  mb-2">

                                                        ROLE / 0{index + 1}

                                                    </p>

                                                    <h3 className="role-text
                                                                   text-sm
                                                                   sm:text-xl
                                                                   md:text-3xl
                                                                   lg:text-4xl
                                                                   leading-tight
                                                                   tracking-[-0.04em]
                                                                   font-medium
                                                                   text-[#edf0e9]">

                                                        {member.role}

                                                    </h3>

                                                </div>

                                            </div>

                                        </div>

                                    </div>

                                </div>

                            </article>

                        ))}

                    </div>

                </section>

            </main>

        </div>

    );

}
