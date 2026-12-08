import React, { useEffect, useRef } from "react";
import type { KokinaMood } from "../types";

interface KokinaMascotProps {
  mood: KokinaMood;
  size?: number;
  spinTrigger?: number;
  swipeProgress?: number;
  swipeRef?: React.MutableRefObject<number>;
  activeTabIndex?: number;
  paused?: boolean;
  onClick?: () => void;
}

/**
 * Android v1.0 KokinaMascot ile birebir aynı geometri + sıfır React re-render'lı
 * requestAnimationFrame (60/120/144 Hz VSYNC) göz kırpma, 360° sürekli göz dönmesi,
 * sekme kaydırma fiziği ve görünmezken/gizliyken sıfır döngü durdurma.
 */
export const KokinaMascot: React.FC<KokinaMascotProps> = React.memo(({
  mood,
  size = 32,
  spinTrigger = 0,
  swipeProgress = 0,
  swipeRef,
  activeTabIndex = 0,
  paused = false,
  onClick,
}) => {
  const effectiveMood: KokinaMood = mood === "CALM" && activeTabIndex === 2 ? "FOCUSED" : mood;

  const leafGroupRef = useRef<SVGGElement | null>(null);
  const bodyGroupRef = useRef<SVGGElement | null>(null);
  const leftPupilGroupRef = useRef<SVGGElement | null>(null);
  const rightPupilGroupRef = useRef<SVGGElement | null>(null);
  const leftBlinkRef = useRef<SVGRectElement | null>(null);
  const rightBlinkRef = useRef<SVGRectElement | null>(null);

  const spinStartRef = useRef<number | null>(null);
  const lastTriggerRef = useRef(spinTrigger);
  const fallbackSwipeRef = useRef(swipeProgress);
  const physRef = useRef({
    tilt: 0,
    tiltVel: 0,
    leaf: 0,
    leafVel: 0,
    eye: 0,
    eyeVel: 0,
    lastTime: 0,
  });

  useEffect(() => {
    fallbackSwipeRef.current = Math.max(-1, Math.min(1, swipeProgress));
  }, [swipeProgress]);

  useEffect(() => {
    if (spinTrigger !== lastTriggerRef.current) {
      lastTriggerRef.current = spinTrigger;
      spinStartRef.current = performance.now();
    }
  }, [spinTrigger]);

  useEffect(() => {
    let rafId = 0;
    const canBlink = effectiveMood === "CALM" || effectiveMood === "EMPATHETIC";
    const naturalDx = effectiveMood === "FOCUSED" ? 1.0 : effectiveMood === "EMPATHETIC" ? 0 : 1.2;
    const naturalDy = effectiveMood === "FOCUSED" ? 0.4 : effectiveMood === "EMPATHETIC" ? 0.8 : -0.8;
    const baseAngle = Math.atan2(naturalDy, naturalDx);
    const naturalR = Math.hypot(naturalDx, naturalDy);
    const maxR = 3.8;

    const stepSpring = (pos: number, vel: number, target: number, stiffness: number, damping: number, dt: number) => {
      const force = (target - pos) * stiffness;
      const nextVel = (vel + force * dt) * Math.exp(-damping * dt);
      const nextPos = pos + nextVel * dt;
      return [nextPos, nextVel] as const;
    };

    const applyDom = (tilt: number, leafSwing: number, eyeSwipe: number, blink: number, orbitDeg: number) => {
      const squashAmt = Math.abs(tilt) / 12;
      const sx = 1 + squashAmt * 0.045;
      const sy = 1 - squashAmt * 0.035;

      if (leafGroupRef.current) {
        leafGroupRef.current.setAttribute("transform", `rotate(${leafSwing.toFixed(2)} 50 78)`);
      }
      if (bodyGroupRef.current) {
        bodyGroupRef.current.setAttribute(
          "transform",
          `translate(50 42) rotate(${tilt.toFixed(2)}) scale(${sx.toFixed(3)} ${sy.toFixed(3)}) translate(-50 -42)`
        );
      }

      const orbitRad = (orbitDeg * Math.PI) / 180;
      const halfSin = Math.sin(orbitRad / 2);
      const r = naturalR + (maxR - naturalR) * halfSin * halfSin;
      const dx = Math.max(-3.9, Math.min(3.9, r * Math.cos(baseAngle + orbitRad) + eyeSwipe));
      const dy = r * Math.sin(baseAngle + orbitRad);
      const pupilTransform = `translate(${dx.toFixed(2)} ${dy.toFixed(2)})`;

      if (leftPupilGroupRef.current) leftPupilGroupRef.current.setAttribute("transform", pupilTransform);
      if (rightPupilGroupRef.current) rightPupilGroupRef.current.setAttribute("transform", pupilTransform);

      const blinkH = blink > 0.01 ? (16.8 * blink).toFixed(2) : "0";
      if (leftBlinkRef.current) leftBlinkRef.current.setAttribute("height", blinkH);
      if (rightBlinkRef.current) rightBlinkRef.current.setAttribute("height", blinkH);
    };

    const loop = (now: number) => {
      if (paused || document.hidden) {
        rafId = 0;
        physRef.current.lastTime = 0;
        return;
      }

      const p = physRef.current;
      const dt = p.lastTime > 0 ? Math.min(0.05, (now - p.lastTime) / 1000) : 0.016;
      p.lastTime = now;

      const rawSwipe = swipeRef ? swipeRef.current : fallbackSwipeRef.current;
      const targetSwipe = Math.max(-1, Math.min(1, rawSwipe));
      [p.tilt, p.tiltVel] = stepSpring(p.tilt, p.tiltVel, targetSwipe * 12, 180, 14, dt);
      [p.leaf, p.leafVel] = stepSpring(p.leaf, p.leafVel, -targetSwipe * 18, 95, 7.5, dt);
      [p.eye, p.eyeVel] = stepSpring(p.eye, p.eyeVel, targetSwipe * 3.6, 160, 13, dt);

      const cleanTilt = Math.abs(p.tilt) < 0.02 ? 0 : p.tilt;
      const cleanLeaf = Math.abs(p.leaf) < 0.02 ? 0 : p.leaf;
      const cleanEye = Math.abs(p.eye) < 0.01 ? 0 : p.eye;

      let blink = 0;
      if (canBlink) {
        const cycle = now % 4600;
        if (cycle >= 4300 && cycle <= 4450) {
          blink = (cycle - 4300) / 150;
        } else if (cycle > 4450) {
          blink = 1 - (cycle - 4450) / 150;
        }
      }

      let orbitDeg = 0;
      if (spinStartRef.current !== null) {
        const elapsed = now - spinStartRef.current;
        const duration = 320;
        if (elapsed >= duration) {
          spinStartRef.current = null;
          orbitDeg = 0;
        } else {
          const t = elapsed / duration;
          const eased = t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2;
          orbitDeg = eased * 360;
        }
      }

      applyDom(cleanTilt, cleanLeaf, cleanEye, blink, orbitDeg);
      rafId = requestAnimationFrame(loop);
    };

    const startIfActive = () => {
      if (!paused && !document.hidden && rafId === 0) {
        physRef.current.lastTime = 0;
        rafId = requestAnimationFrame(loop);
      } else if ((paused || document.hidden) && rafId !== 0) {
        cancelAnimationFrame(rafId);
        rafId = 0;
        physRef.current.lastTime = 0;
      }
    };

    // İlk karede başlangıç durumunu uygula
    applyDom(0, 0, 0, 0, 0);
    startIfActive();

    const onVisChange = () => startIfActive();
    document.addEventListener("visibilitychange", onVisChange);

    return () => {
      document.removeEventListener("visibilitychange", onVisChange);
      if (rafId !== 0) cancelAnimationFrame(rafId);
      physRef.current.lastTime = 0;
    };
  }, [effectiveMood, paused, swipeRef]);

  const isRotten = effectiveMood === "ROTTEN";
  const berryColor = isRotten ? "#7A3535" : "#DC2626";
  const leafColor = isRotten ? "#6E683B" : "#2EB872";

  const mouthPath =
    effectiveMood === "FOCUSED"
      ? "M 46 57.5 L 54 57.5"
      : effectiveMood === "EMPATHETIC"
      ? "M 45.5 57.5 Q 50 59.8 54.5 57.5"
      : effectiveMood === "PROUD"
      ? "M 44 55.5 Q 50 62.5 56 55.5"
      : effectiveMood === "ROTTEN"
      ? "M 43.5 61.5 C 46.5 56.5 53.5 56.5 56.5 61.5"
      : "M 45 56.5 Q 50 61.5 55 56.5";

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 100 100"
      onClick={onClick}
      style={{ cursor: onClick ? "pointer" : "default", flexShrink: 0 }}
    >
      {/* Sap & Papyon Yapraklar (ikincil yay ataletiyle salınır) */}
      <g ref={leafGroupRef} style={{ willChange: "transform" }}>
        <line x1="50" y1="74" x2="50" y2="87" stroke={leafColor} strokeWidth="5.6" strokeLinecap="round" />
        <polygon
          fill={leafColor}
          transform={isRotten ? "rotate(-14 50 84)" : undefined}
          points="50,82.5 40,75.5 36,79.5 27,76.5 25,81 16,84 25,87 27,91.5 36,88.5 40,92.5 50,85.5"
        />
        <polygon
          fill={leafColor}
          transform={isRotten ? "rotate(14 50 84)" : undefined}
          points="50,82.5 60,75.5 64,79.5 73,76.5 75,81 84,84 75,87 73,91.5 64,88.5 60,92.5 50,85.5"
        />
      </g>

      {/* Gövde + Yüz (kaydırma ivmesiyle ±12° eğim + hafif squash-stretch) */}
      <g ref={bodyGroupRef} style={{ willChange: "transform" }}>
        <circle cx="50" cy="42" r="34" fill={berryColor} />

        {isRotten && (
          <>
            <circle cx="29" cy="57" r="4.6" fill="#4F2020" />
            <circle cx="68" cy="23" r="3.4" fill="#4F2020" />
          </>
        )}

        {[37, 63].map((cx, idx) => (
          <g key={cx}>
            <circle cx={cx} cy="40" r="11.4" fill="#14181C" />
            <circle cx={cx} cy="40" r="8.4" fill="#FFFFFF" />

            {effectiveMood === "PROUD" ? (
              <path
                d={`M ${cx - 4.8} 41.5 Q ${cx} 35.4 ${cx + 4.8} 41.5`}
                fill="none"
                stroke="#14181C"
                strokeWidth="2.8"
                strokeLinecap="round"
              />
            ) : effectiveMood === "SLEEPY" ? (
              <>
                <circle cx={cx} cy="41.8" r="3.4" fill="#14181C" />
                <path
                  d={`M ${cx - 8.4} 40 A 8.4 8.4 0 0 1 ${cx + 8.4} 40 Z`}
                  fill="#14181C"
                />
              </>
            ) : effectiveMood === "ROTTEN" ? (
              <>
                <circle cx={cx + (idx === 0 ? -1.2 : 1.4)} cy="42.4" r="3.1" fill="#14181C" />
                <path
                  d={`M ${cx - 8.4} 41 A 8.4 8.4 0 0 1 ${cx + 8.4} 41 Z`}
                  fill={berryColor}
                  transform={`rotate(${idx === 0 ? -10 : 10} ${cx} 40)`}
                />
                <line
                  x1={cx - 8.2}
                  y1="41"
                  x2={cx + 8.2}
                  y2="41"
                  stroke="#14181C"
                  strokeWidth="2.4"
                  strokeLinecap="round"
                  transform={`rotate(${idx === 0 ? -10 : 10} ${cx} 40)`}
                />
              </>
            ) : (
              <>
                <g
                  ref={idx === 0 ? leftPupilGroupRef : rightPupilGroupRef}
                  style={{ willChange: "transform" }}
                >
                  <circle cx={cx} cy="40" r="4.1" fill="#14181C" />
                  <circle cx={cx + 1.65} cy="38.35" r="1.55" fill="#FFFFFF" />
                </g>
                {effectiveMood === "FOCUSED" && (
                  <line
                    x1={cx - 6.5}
                    y1={idx === 0 ? 34.9 : 36.3}
                    x2={cx + 6.5}
                    y2={idx === 0 ? 36.3 : 34.9}
                    stroke="#14181C"
                    strokeWidth="2.6"
                    strokeLinecap="round"
                  />
                )}
                <rect
                  ref={idx === 0 ? leftBlinkRef : rightBlinkRef}
                  x={cx - 8.4}
                  y={40 - 8.4}
                  width="16.8"
                  height="0"
                  rx="4"
                  fill="#14181C"
                />
              </>
            )}
          </g>
        ))}

        <path d={mouthPath} fill="none" stroke="#14181C" strokeWidth="2.8" strokeLinecap="round" />
      </g>
    </svg>
  );
});
