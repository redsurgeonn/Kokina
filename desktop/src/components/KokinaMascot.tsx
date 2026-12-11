import React, { useEffect, useRef } from "react";
import type { KokinaMood } from "../types";

interface KokinaMascotProps {
  mood: KokinaMood;
  size?: number;
  spinTrigger?: number;
  swipeProgress?: number;
  swipeRef?: React.MutableRefObject<number>;
  swipeWakeRef?: React.MutableRefObject<(() => void) | null>;
  activeTabIndex?: number;
  paused?: boolean;
  snowEnabled?: boolean;
  shedTrigger?: number;
  onClick?: () => void;
}

const MAX_SNOW_PARTICLES = 16;
const BURST_DURATION_SEC = 5.0;
const RESNOW_DELAY_MS = 3500;
const SNOW_WHITE = "#F8FAFC";
const PARTICLE_INDICES = Array.from({ length: MAX_SNOW_PARTICLES }, (_, i) => i);

/**
 * Android v1.3 KokinaMascot ile birebir geometri + sıfır React re-render'lı
 * 0-FPS uyku korumalı requestAnimationFrame göz kırpma, 360° göz dönmesi,
 * sekme kaydırma fiziği ve "Yağ–Birik–Dur" kış karı efekti.
 */
export const KokinaMascot: React.FC<KokinaMascotProps> = React.memo(({
  mood,
  size = 32,
  spinTrigger = 0,
  swipeProgress = 0,
  swipeRef,
  swipeWakeRef,
  activeTabIndex = 0,
  paused = false,
  snowEnabled = false,
  shedTrigger = 0,
  onClick,
}) => {
  const effectiveMood: KokinaMood = mood === "CALM" && activeTabIndex === 2 ? "FOCUSED" : mood;

  const leafGroupRef = useRef<SVGGElement | null>(null);
  const bodyGroupRef = useRef<SVGGElement | null>(null);
  const leftPupilGroupRef = useRef<SVGGElement | null>(null);
  const rightPupilGroupRef = useRef<SVGGElement | null>(null);
  const leftBlinkRef = useRef<SVGRectElement | null>(null);
  const rightBlinkRef = useRef<SVGRectElement | null>(null);

  const topSnowCapRef = useRef<SVGPathElement | null>(null);
  const leftLeafSnowRef = useRef<SVGPathElement | null>(null);
  const rightLeafSnowRef = useRef<SVGPathElement | null>(null);
  const particleRefs = useRef<(SVGCircleElement | null)[]>([]);

  const spinStartRef = useRef<number | null>(null);
  const lastTriggerRef = useRef(spinTrigger);
  const lastShedTriggerRef = useRef(shedTrigger);
  const fallbackSwipeRef = useRef(swipeProgress);
  const wakeFnRef = useRef<(() => void) | null>(null);
  const shedFnRef = useRef<((intensity: number) => void) | null>(null);

  const physRef = useRef({
    tilt: 0,
    tiltVel: 0,
    leaf: 0,
    leafVel: 0,
    eye: 0,
    eyeVel: 0,
    prevSwipe: 0,
    lastSwipeShedMs: 0,
    lastTime: 0,
  });

  const snowRef = useRef({
    phase: "IDLE" as "IDLE" | "SNOWING" | "SETTLED",
    depth: 0,
    burstElapsed: 0,
    spawnAccum: 0,
    activeCount: 0,
    needsResnow: false,
    px: new Float32Array(MAX_SNOW_PARTICLES),
    py: new Float32Array(MAX_SNOW_PARTICLES),
    vx: new Float32Array(MAX_SNOW_PARTICLES),
    vy: new Float32Array(MAX_SNOW_PARTICLES),
    rad: new Float32Array(MAX_SNOW_PARTICLES),
    life: new Float32Array(MAX_SNOW_PARTICLES),
    maxLife: new Float32Array(MAX_SNOW_PARTICLES),
  });

  useEffect(() => {
    fallbackSwipeRef.current = Math.max(-1, Math.min(1, swipeProgress));
    wakeFnRef.current?.();
  }, [swipeProgress]);

  useEffect(() => {
    if (spinTrigger !== lastTriggerRef.current) {
      lastTriggerRef.current = spinTrigger;
      spinStartRef.current = performance.now();
      wakeFnRef.current?.();
    }
  }, [spinTrigger]);

  useEffect(() => {
    if (shedTrigger !== lastShedTriggerRef.current) {
      lastShedTriggerRef.current = shedTrigger;
      shedFnRef.current?.(1.25);
    }
  }, [shedTrigger]);

  useEffect(() => {
    let rafId = 0;
    let blinkTimeoutId = 0;
    let resnowTimeoutId = 0;
    let blinkStartMs: number | null = null;
    const isRottenMood = effectiveMood === "ROTTEN";
    const canBlink = effectiveMood === "CALM" || effectiveMood === "EMPATHETIC";
    const naturalDx = effectiveMood === "FOCUSED" ? 1.0 : effectiveMood === "EMPATHETIC" ? 0 : 1.2;
    const naturalDy = effectiveMood === "FOCUSED" ? 0.4 : effectiveMood === "EMPATHETIC" ? 0.8 : -0.8;
    const baseAngle = Math.atan2(naturalDy, naturalDx);
    const naturalR = Math.hypot(naturalDx, naturalDy);
    const maxR = 3.8;

    const clearSnowTimers = () => {
      if (resnowTimeoutId) {
        window.clearTimeout(resnowTimeoutId);
        resnowTimeoutId = 0;
      }
    };

    const clearBlinkTimer = () => {
      if (blinkTimeoutId) {
        window.clearTimeout(blinkTimeoutId);
        blinkTimeoutId = 0;
      }
    };

    const stepSpring = (pos: number, vel: number, target: number, stiffness: number, damping: number, dt: number) => {
      const force = (target - pos) * stiffness;
      const nextVel = (vel + force * dt) * Math.exp(-damping * dt);
      const nextPos = pos + nextVel * dt;
      return [nextPos, nextVel] as const;
    };

    const spawnShedParticle = (i: number) => {
      const sn = snowRef.current;
      const fromBerry = Math.random() < 0.5;
      if (fromBerry) {
        sn.px[i] = 22 + Math.random() * 56;
        sn.py[i] = 9 + Math.random() * 9;
      } else {
        sn.px[i] = 18 + Math.random() * 64;
        sn.py[i] = 76 + Math.random() * 8;
      }
      sn.vx[i] = -28 + Math.random() * 56;
      sn.vy[i] = -14 + Math.random() * 24;
      sn.rad[i] = 1.6 + Math.random() * 1.2;
      const ttl = 0.55 + Math.random() * 0.15;
      sn.life[i] = ttl;
      sn.maxLife[i] = ttl;
    };

    const spawnFallingFlake = () => {
      const sn = snowRef.current;
      for (let i = 0; i < MAX_SNOW_PARTICLES; i++) {
        if (sn.life[i] <= 0) {
          sn.px[i] = 15 + Math.random() * 70;
          sn.py[i] = Math.random() * 8;
          sn.vx[i] = -8 + Math.random() * 16;
          sn.vy[i] = 28 + Math.random() * 17;
          sn.rad[i] = 1.4 + Math.random() * 1.0;
          const ttl = 0.55 + Math.random() * 0.2;
          sn.life[i] = ttl;
          sn.maxLife[i] = ttl;
          break;
        }
      }
    };

    const applySnowDom = () => {
      const sn = snowRef.current;
      const depth = snowEnabled ? sn.depth : 0;

      if (topSnowCapRef.current) {
        if (depth > 0.02) {
          const capDrop = 3.0 + 5.0 * depth;
          const d =
            `M 23 21.5 ` +
            `C 32 6.5 68 6.5 77 21.5 ` +
            `C 67 ${(15.5 + capDrop).toFixed(2)} 59 ${(12.5 + capDrop * 0.7).toFixed(2)} 50 ${(14.5 + capDrop).toFixed(2)} ` +
            `C 41 ${(12.5 + capDrop * 0.7).toFixed(2)} 33 ${(15.5 + capDrop).toFixed(2)} 23 21.5 Z`;
          topSnowCapRef.current.setAttribute("d", d);
          topSnowCapRef.current.setAttribute("visibility", "visible");
        } else {
          topSnowCapRef.current.setAttribute("visibility", "hidden");
        }
      }

      if (leftLeafSnowRef.current && rightLeafSnowRef.current) {
        if (depth > 0.02 && !isRottenMood) {
          const t = 1.1 + 1.6 * depth;
          leftLeafSnowRef.current.setAttribute(
            "d",
            `M 47 81.5 L 40 75.5 L 36 79.5 L 27 76.5 L 25 81.0 L 17 83.6 ` +
              `L 25 ${(81.0 + t).toFixed(2)} L 27 ${(76.5 + t).toFixed(2)} L 36 ${(79.5 + t).toFixed(2)} L 40 ${(75.5 + t).toFixed(2)} Z`
          );
          rightLeafSnowRef.current.setAttribute(
            "d",
            `M 53 81.5 L 60 75.5 L 64 79.5 L 73 76.5 L 75 81.0 L 83 83.6 ` +
              `L 75 ${(81.0 + t).toFixed(2)} L 73 ${(76.5 + t).toFixed(2)} L 64 ${(79.5 + t).toFixed(2)} L 60 ${(75.5 + t).toFixed(2)} Z`
          );
          leftLeafSnowRef.current.setAttribute("visibility", "visible");
          rightLeafSnowRef.current.setAttribute("visibility", "visible");
        } else {
          leftLeafSnowRef.current.setAttribute("visibility", "hidden");
          rightLeafSnowRef.current.setAttribute("visibility", "hidden");
        }
      }

      for (let i = 0; i < MAX_SNOW_PARTICLES; i++) {
        const el = particleRefs.current[i];
        if (!el) continue;
        const life = snowEnabled ? sn.life[i] : 0;
        if (life > 0) {
          const maxL = Math.max(0.01, sn.maxLife[i]);
          const r = sn.rad[i] * Math.max(0, Math.min(1, life / maxL));
          el.setAttribute("cx", sn.px[i].toFixed(2));
          el.setAttribute("cy", sn.py[i].toFixed(2));
          el.setAttribute("r", r.toFixed(2));
          el.setAttribute("visibility", "visible");
        } else {
          el.setAttribute("visibility", "hidden");
        }
      }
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

      applySnowDom();
    };

    const scheduleResnowIfNeeded = () => {
      const sn = snowRef.current;
      if (!snowEnabled || paused || document.hidden || !sn.needsResnow || resnowTimeoutId) return;
      resnowTimeoutId = window.setTimeout(() => {
        resnowTimeoutId = 0;
        if (!paused && !document.hidden && snowEnabled) {
          sn.phase = "SNOWING";
          sn.burstElapsed = 0;
          sn.spawnAccum = 0;
          sn.needsResnow = false;
          wake();
        }
      }, RESNOW_DELAY_MS);
    };

    const triggerShed = (intensity: number) => {
      const sn = snowRef.current;
      if (!snowEnabled || paused || document.hidden || sn.depth <= 0.02) return;
      clearSnowTimers();
      const clamped = Math.max(0, Math.min(1.5, intensity));
      sn.depth = Math.max(0, sn.depth - (0.38 + 0.22 * clamped));
      if (sn.depth <= 0.02) {
        sn.depth = 0;
        sn.phase = "IDLE";
        sn.needsResnow = true;
      }

      const count = Math.max(12, Math.min(MAX_SNOW_PARTICLES, Math.floor(12 + clamped * 4)));
      let spawned = 0;
      for (let i = 0; i < MAX_SNOW_PARTICLES && spawned < count; i++) {
        if (sn.life[i] <= 0) {
          spawnShedParticle(i);
          spawned++;
        }
      }
      let slot = 0;
      while (spawned < count && slot < MAX_SNOW_PARTICLES) {
        spawnShedParticle(slot);
        spawned++;
        slot++;
      }
      sn.activeCount = count;
      scheduleResnowIfNeeded();
      wake();
    };

    const scheduleNextBlink = () => {
      clearBlinkTimer();
      if (!canBlink || paused || document.hidden) return;
      const delayMs = 3000 + Math.floor(Math.random() * 2000);
      blinkTimeoutId = window.setTimeout(() => {
        blinkTimeoutId = 0;
        if (!paused && !document.hidden && canBlink) {
          blinkStartMs = performance.now();
          wake();
        }
      }, delayMs);
    };

    const loop = (now: number) => {
      if (paused || document.hidden) {
        rafId = 0;
        physRef.current.lastTime = 0;
        return;
      }

      const p = physRef.current;
      const dt = p.lastTime > 0 ? Math.min(0.05, Math.max(0.004, (now - p.lastTime) / 1000)) : 0.016;
      p.lastTime = now;

      const rawSwipe = swipeRef ? swipeRef.current : fallbackSwipeRef.current;
      const targetSwipe = Math.max(-1, Math.min(1, rawSwipe));
      const swipeDelta = targetSwipe - p.prevSwipe;
      p.prevSwipe = targetSwipe;

      if (snowEnabled && Math.abs(swipeDelta / dt) > 1.8 && now - p.lastSwipeShedMs >= 250) {
        p.lastSwipeShedMs = now;
        triggerShed(0.9);
      }

      [p.tilt, p.tiltVel] = stepSpring(p.tilt, p.tiltVel, targetSwipe * 12, 180, 14, dt);
      [p.leaf, p.leafVel] = stepSpring(p.leaf, p.leafVel, -targetSwipe * 18, 95, 7.5, dt);
      [p.eye, p.eyeVel] = stepSpring(p.eye, p.eyeVel, targetSwipe * 3.6, 160, 13, dt);

      const cleanTilt = Math.abs(p.tilt) < 0.02 && Math.abs(targetSwipe) < 0.01 ? 0 : p.tilt;
      const cleanLeaf = Math.abs(p.leaf) < 0.02 && Math.abs(targetSwipe) < 0.01 ? 0 : p.leaf;
      const cleanEye = Math.abs(p.eye) < 0.01 && Math.abs(targetSwipe) < 0.01 ? 0 : p.eye;

      let blink = 0;
      if (canBlink && blinkStartMs !== null) {
        const elapsed = now - blinkStartMs;
        if (elapsed >= 260) {
          blinkStartMs = null;
          blink = 0;
          scheduleNextBlink();
        } else if (elapsed <= 130) {
          blink = elapsed / 130;
        } else {
          blink = 1 - (elapsed - 130) / 130;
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

      // Step winter snow state
      const sn = snowRef.current;
      if (snowEnabled) {
        if (sn.phase === "SNOWING") {
          sn.burstElapsed += dt;
          sn.depth = Math.min(1, sn.depth + dt / BURST_DURATION_SEC);
          sn.spawnAccum += dt;
          while (sn.spawnAccum >= 0.22 && sn.burstElapsed < BURST_DURATION_SEC - 0.6) {
            sn.spawnAccum -= 0.22;
            spawnFallingFlake();
          }
          if (sn.burstElapsed >= BURST_DURATION_SEC) {
            sn.depth = 1;
            sn.phase = "SETTLED";
          }
        }
        let active = 0;
        for (let i = 0; i < MAX_SNOW_PARTICLES; i++) {
          const rem = sn.life[i];
          if (rem > 0) {
            const nextL = rem - dt;
            if (nextL <= 0) {
              sn.life[i] = 0;
            } else {
              sn.life[i] = nextL;
              sn.vy[i] += 95 * dt;
              sn.px[i] += sn.vx[i] * dt;
              sn.py[i] += sn.vy[i] * dt;
              active++;
            }
          }
        }
        sn.activeCount = active;
      }

      applyDom(cleanTilt, cleanLeaf, cleanEye, blink, orbitDeg);

      const springSettled =
        Math.abs(targetSwipe) < 0.01 &&
        Math.abs(p.tilt) < 0.02 &&
        Math.abs(p.tiltVel) < 0.3 &&
        Math.abs(p.leaf) < 0.02 &&
        Math.abs(p.leafVel) < 0.3 &&
        Math.abs(p.eye) < 0.01 &&
        Math.abs(p.eyeVel) < 0.2;

      const snowAnimating = snowEnabled && (sn.phase === "SNOWING" || sn.activeCount > 0);
      const stillAnimating =
        !springSettled || spinStartRef.current !== null || blinkStartMs !== null || snowAnimating;

      if (stillAnimating) {
        rafId = requestAnimationFrame(loop);
      } else {
        rafId = 0;
        p.lastTime = 0;
        if (cleanTilt !== p.tilt || cleanLeaf !== p.leaf || cleanEye !== p.eye) {
          p.tilt = 0;
          p.tiltVel = 0;
          p.leaf = 0;
          p.leafVel = 0;
          p.eye = 0;
          p.eyeVel = 0;
          applyDom(0, 0, 0, 0, 0);
        }
      }
    };

    const wake = () => {
      if (!paused && !document.hidden && rafId === 0) {
        physRef.current.lastTime = 0;
        rafId = requestAnimationFrame(loop);
      }
    };

    wakeFnRef.current = wake;
    shedFnRef.current = triggerShed;
    if (swipeWakeRef) swipeWakeRef.current = wake;

    const resetSnowState = () => {
      clearSnowTimers();
      const sn = snowRef.current;
      sn.phase = "IDLE";
      sn.depth = 0;
      sn.burstElapsed = 0;
      sn.spawnAccum = 0;
      sn.activeCount = 0;
      sn.needsResnow = false;
      sn.life.fill(0);
    };

    const startOrStop = () => {
      if (paused || document.hidden) {
        if (rafId !== 0) {
          cancelAnimationFrame(rafId);
          rafId = 0;
        }
        clearBlinkTimer();
        clearSnowTimers();
        blinkStartMs = null;
        physRef.current.lastTime = 0;
        return;
      }

      if (snowEnabled) {
        if (snowRef.current.phase === "IDLE" && !snowRef.current.needsResnow) {
          snowRef.current.phase = "SNOWING";
          snowRef.current.burstElapsed = 0;
          snowRef.current.spawnAccum = 0;
        } else {
          scheduleResnowIfNeeded();
        }
      } else {
        resetSnowState();
      }

      applyDom(0, 0, 0, 0, 0);
      scheduleNextBlink();
      if (snowEnabled && (snowRef.current.phase === "SNOWING" || snowRef.current.activeCount > 0)) {
        wake();
      }
    };

    startOrStop();
    const onVisChange = () => startOrStop();
    document.addEventListener("visibilitychange", onVisChange);

    return () => {
      document.removeEventListener("visibilitychange", onVisChange);
      if (rafId !== 0) cancelAnimationFrame(rafId);
      clearBlinkTimer();
      clearSnowTimers();
      wakeFnRef.current = null;
      shedFnRef.current = null;
      if (swipeWakeRef) swipeWakeRef.current = null;
      physRef.current.lastTime = 0;
    };
  }, [effectiveMood, paused, snowEnabled, swipeRef, swipeWakeRef]);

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
        <path ref={leftLeafSnowRef} fill={SNOW_WHITE} visibility="hidden" />
        <path ref={rightLeafSnowRef} fill={SNOW_WHITE} visibility="hidden" />
      </g>

      {/* Gövde + Yüz (kaydırma ivmesiyle ±12° eğim + hafif squash-stretch) */}
      <g ref={bodyGroupRef} style={{ willChange: "transform" }}>
        <circle cx="50" cy="42" r="34" fill={berryColor} />
        <path ref={topSnowCapRef} fill={SNOW_WHITE} visibility="hidden" />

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

      {/* Önceden ayrılmış 16 parçacıklık mat kar taneciği havuzu */}
      <g>
        {PARTICLE_INDICES.map((i) => (
          <circle
            key={i}
            ref={(el) => {
              particleRefs.current[i] = el;
            }}
            fill={SNOW_WHITE}
            visibility="hidden"
          />
        ))}
      </g>
    </svg>
  );
});
