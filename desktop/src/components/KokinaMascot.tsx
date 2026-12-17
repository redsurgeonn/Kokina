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

const MAX_SNOW_PARTICLES = 14;
const FIELD_SIZE = 175; // 48px layoutta ~84px hayali kare alan (~1.75x)
const FIELD_ORIGIN = 50 - FIELD_SIZE * 0.5;
const IDLE_SLEEP_SEC = 17.5;
const IDLE_FADE_SEC = 2.0;
const SNOW_WHITE = "#F8FAFC";
const PARTICLE_INDICES = Array.from({ length: MAX_SNOW_PARTICLES }, (_, i) => i);

function smoothstep01(t: number): number {
  const c = t < 0 ? 0 : t > 1 ? 1 : t;
  return c * c * (3 - 2 * c);
}

function edgeFadeAlpha(u: number, v: number, margin = 0.25): number {
  const dx = Math.min(u, 1 - u);
  const dy = Math.min(v, 1 - v);
  if (dx <= 0 || dy <= 0) return 0;
  return smoothstep01(dx / margin) * smoothstep01(dy / margin);
}

/**
 * Kokina v1.5.3 maskotu: sıfır React re-render'lı, 0-FPS uyku korumalı requestAnimationFrame
 * göz kırpma, 360° göz dönmesi, sekme kaydırma fiziği, kafaya tam oturan hareketli ponponlu yılbaşı beresi,
 * bere/yaprak üzerinde temiz kar birikmesi ve görünmez kenardan eriyen mikro kar alanı.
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
  const effectiveMood: KokinaMood =
    (mood === "CALM" || mood === "MORNING_FRESH") && activeTabIndex === 2 ? "FOCUSED" : mood;

  const leafGroupRef = useRef<SVGGElement | null>(null);
  const bodyGroupRef = useRef<SVGGElement | null>(null);
  const pomPomGroupRef = useRef<SVGGElement | null>(null);
  const leftPupilGroupRef = useRef<SVGGElement | null>(null);
  const rightPupilGroupRef = useRef<SVGGElement | null>(null);
  const leftBlinkRef = useRef<SVGRectElement | null>(null);
  const rightBlinkRef = useRef<SVGRectElement | null>(null);
  const beanieSnowRef = useRef<SVGPathElement | null>(null);
  const leftLeafSnowRef = useRef<SVGPathElement | null>(null);
  const rightLeafSnowRef = useRef<SVGPathElement | null>(null);
  const particleRefs = useRef<(SVGCircleElement | null)[]>([]);
  const sleepZRefs = useRef<(SVGPathElement | null)[]>([]);
  const sleepPhaseRef = useRef(0);

  const spinStartRef = useRef<number | null>(null);
  const lastTriggerRef = useRef(spinTrigger);
  const lastShedTriggerRef = useRef(shedTrigger);
  const fallbackSwipeRef = useRef(swipeProgress);
  const wakeFnRef = useRef<(() => void) | null>(null);
  const impulseFnRef = useRef<((wind: number, pomVel: number) => void) | null>(null);

  const physRef = useRef({
    tilt: 0,
    tiltVel: 0,
    leaf: 0,
    leafVel: 0,
    eye: 0,
    eyeVel: 0,
    pomPom: 0,
    pomPomVel: 0,
    prevSwipe: 0,
    lastTime: 0,
  });

  const snowRef = useRef({
    initialized: false,
    sleeping: true,
    inactivitySec: 0,
    elapsedSec: 0,
    globalAlpha: 0,
    windVx: 0,
    snowAccum: 0,
    pendingDrain: 0,
    scatterCursor: 0,
    u: new Float32Array(MAX_SNOW_PARTICLES),
    v: new Float32Array(MAX_SNOW_PARTICLES),
    fallSpeed: new Float32Array(MAX_SNOW_PARTICLES),
    rad: new Float32Array(MAX_SNOW_PARTICLES),
    swayPhase: new Float32Array(MAX_SNOW_PARTICLES),
    swayFreq: new Float32Array(MAX_SNOW_PARTICLES),
    swayAmp: new Float32Array(MAX_SNOW_PARTICLES),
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
      impulseFnRef.current?.(0.75, 130);
    }
  }, [shedTrigger]);

  useEffect(() => {
    let rafId = 0;
    let blinkTimeoutId = 0;
    let blinkStartMs: number | null = null;
    const canBlink =
      effectiveMood === "CALM" ||
      effectiveMood === "MORNING_FRESH" ||
      effectiveMood === "FOCUSED" ||
      effectiveMood === "EMPATHETIC";
    const naturalDx =
      effectiveMood === "FOCUSED"
        ? 1.0
        : effectiveMood === "EMPATHETIC" || effectiveMood === "NIGHT_TIRED"
        ? 0
        : effectiveMood === "MORNING_FRESH"
        ? 0.8
        : 1.2;
    const naturalDy =
      effectiveMood === "FOCUSED"
        ? 0.4
        : effectiveMood === "EMPATHETIC"
        ? 0.8
        : effectiveMood === "NIGHT_TIRED"
        ? 1.5
        : effectiveMood === "MORNING_FRESH"
        ? -1.0
        : -0.8;
    const baseAngle = Math.atan2(naturalDy, naturalDx);
    const naturalR = Math.hypot(naturalDx, naturalDy);
    const maxR = 3.8;
    const pxToViewBox = 100 / Math.max(16, size);

    const initSnowParticles = () => {
      const sn = snowRef.current;
      for (let i = 0; i < MAX_SNOW_PARTICLES; i++) {
        sn.u[i] = 0.06 + Math.random() * 0.88;
        sn.v[i] = Math.random();
        sn.fallSpeed[i] = 0.10 + Math.random() * 0.08;
        sn.rad[i] = (0.55 + Math.random() * 0.35) * pxToViewBox;
        sn.swayPhase[i] = Math.random() * Math.PI * 2;
        sn.swayFreq[i] = 1.2 + Math.random() * 1.0;
        sn.swayAmp[i] = 0.025 + Math.random() * 0.03;
      }
      sn.initialized = true;
    };

    if (!snowRef.current.initialized) {
      initSnowParticles();
    }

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

    const scatterSnow = (wind: number, amount = 0.30) => {
      const sn = snowRef.current;
      sn.windVx = Math.max(-1.25, Math.min(1.25, sn.windVx + wind));
      sn.inactivitySec = 0;
      sn.sleeping = false;
      if (sn.snowAccum > 0.01 && amount > 0) {
        sn.pendingDrain = Math.min(sn.snowAccum, sn.pendingDrain + amount);
        const burst = Math.min(4, MAX_SNOW_PARTICLES);
        for (let k = 0; k < burst; k++) {
          const idx = sn.scatterCursor % MAX_SNOW_PARTICLES;
          sn.scatterCursor += 1;
          sn.u[idx] = 0.30 + Math.random() * 0.40;
          sn.v[idx] = 0.24 + Math.random() * 0.44;
        }
      }
    };

    const applySnowDom = () => {
      const sn = snowRef.current;
      const show = snowEnabled && !paused && !document.hidden && sn.globalAlpha > 0.005;
      for (let i = 0; i < MAX_SNOW_PARTICLES; i++) {
        const el = particleRefs.current[i];
        if (!el) continue;
        if (!show) {
          el.style.opacity = "0";
          continue;
        }
        const alpha = edgeFadeAlpha(sn.u[i], sn.v[i], 0.25) * sn.globalAlpha;
        if (alpha > 0.005) {
          const x = FIELD_ORIGIN + sn.u[i] * FIELD_SIZE;
          const y = FIELD_ORIGIN + sn.v[i] * FIELD_SIZE;
          el.setAttribute("r", sn.rad[i].toFixed(2));
          el.style.transform = `translate3d(${x.toFixed(2)}px, ${y.toFixed(2)}px, 0)`;
          el.style.opacity = alpha.toFixed(3);
        } else {
          el.style.opacity = "0";
        }
      }

      const acc = snowEnabled && !paused && !document.hidden ? sn.snowAccum : 0;
      const showAcc = acc > 0.01;
      const accAlpha = showAcc ? (0.35 + 0.65 * acc).toFixed(3) : "0";

      if (beanieSnowRef.current) {
        if (showAcc && effectiveMood !== "ROTTEN") {
          const t = 0.8 + 3.2 * acc;
          beanieSnowRef.current.setAttribute(
            "d",
            `M 19.5 8.5 C 26 -3.5 51 -11.5 74.5 -0.5 Q 84 3.5 87.5 9 Q 84 ${(3.5 - t * 0.7).toFixed(2)} 74.5 ${(-0.5 - t * 0.9).toFixed(2)} C 51 ${(-11.5 - t * 1.15).toFixed(2)} 26 ${(-3.5 - t).toFixed(2)} 19.5 8.5 Z`
          );
          beanieSnowRef.current.setAttribute("fill-opacity", accAlpha);
          beanieSnowRef.current.setAttribute("visibility", "visible");
        } else {
          beanieSnowRef.current.setAttribute("visibility", "hidden");
        }
      }

      const lt = 0.6 + 2.1 * acc;
      if (leftLeafSnowRef.current) {
        if (showAcc) {
          leftLeafSnowRef.current.setAttribute(
            "d",
            `M 48 81.1 L 40 75.5 L 36 79.5 L 27 76.5 L 25 81 L 17.5 83.5 Q 25 ${(79.5 - lt).toFixed(2)} 27 ${(76.5 - lt).toFixed(2)} L 36 ${(79.5 - lt * 0.85).toFixed(2)} L 40 ${(75.5 - lt).toFixed(2)} Q 44.5 ${(77.5 - lt * 0.6).toFixed(2)} 48 81.1 Z`
          );
          leftLeafSnowRef.current.setAttribute("fill-opacity", accAlpha);
          leftLeafSnowRef.current.setAttribute("visibility", "visible");
        } else {
          leftLeafSnowRef.current.setAttribute("visibility", "hidden");
        }
      }
      if (rightLeafSnowRef.current) {
        if (showAcc) {
          rightLeafSnowRef.current.setAttribute(
            "d",
            `M 52 81.1 L 60 75.5 L 64 79.5 L 73 76.5 L 75 81 L 82.5 83.5 Q 75 ${(79.5 - lt).toFixed(2)} 73 ${(76.5 - lt).toFixed(2)} L 64 ${(79.5 - lt * 0.85).toFixed(2)} L 60 ${(75.5 - lt).toFixed(2)} Q 55.5 ${(77.5 - lt * 0.6).toFixed(2)} 52 81.1 Z`
          );
          rightLeafSnowRef.current.setAttribute("fill-opacity", accAlpha);
          rightLeafSnowRef.current.setAttribute("visibility", "visible");
        } else {
          rightLeafSnowRef.current.setAttribute("visibility", "hidden");
        }
      }
    };

    const applyDom = (
      tilt: number,
      leafSwing: number,
      eyeSwipe: number,
      pomPomAngle: number,
      blink: number,
      orbitDeg: number
    ) => {
      const isSleeping = effectiveMood === "SLEEPING";
      const sleepPhase = sleepPhaseRef.current;
      const breathWave = isSleeping ? 0.5 - 0.5 * Math.cos(sleepPhase * Math.PI * 2) : 0;
      const squashAmt = Math.abs(tilt) / 12;
      const sx = (1 + squashAmt * 0.045) * (1 - breathWave * 0.014);
      const sy = (1 - squashAmt * 0.035) * (1 + breathWave * 0.034);

      if (leafGroupRef.current) {
        leafGroupRef.current.setAttribute("transform", `rotate(${leafSwing.toFixed(2)} 50 78)`);
      }
      if (bodyGroupRef.current) {
        const pivotY = isSleeping ? 66 : 42;
        bodyGroupRef.current.setAttribute(
          "transform",
          `translate(50 ${pivotY}) rotate(${tilt.toFixed(2)}) scale(${sx.toFixed(3)} ${sy.toFixed(3)}) translate(-50 -${pivotY})`
        );
      }
      if (pomPomGroupRef.current) {
        pomPomGroupRef.current.setAttribute("transform", `rotate(${pomPomAngle.toFixed(2)} 88 11)`);
      }
      if (isSleeping) {
        for (let i = 0; i < 3; i++) {
          const el = sleepZRefs.current[i];
          if (!el) continue;
          const p = (sleepPhase + i / 3) % 1;
          const zx = 79 + i * 2.2 + Math.sin(p * Math.PI * 2) * 3.2;
          const zy = 24 - p * 21;
          const zScale = 0.58 + p * 0.46;
          const zOpacity = p < 0.2 ? (p / 0.2) * 0.88 : p > 0.72 ? ((1 - p) / 0.28) * 0.88 : 0.88;
          el.style.transform = `translate3d(${zx.toFixed(1)}px, ${zy.toFixed(1)}px, 0) scale(${zScale.toFixed(2)})`;
          el.style.opacity = zOpacity.toFixed(2);
        }
      }

      const orbitRad = (orbitDeg * Math.PI) / 180;
      const halfSin = Math.sin(orbitRad / 2);
      const r = naturalR + (maxR - naturalR) * halfSin * halfSin;
      const dx = Math.max(-3.9, Math.min(3.9, r * Math.cos(baseAngle + orbitRad) + eyeSwipe));
      const dy = r * Math.sin(baseAngle + orbitRad);
      if (leftPupilGroupRef.current) {
        leftPupilGroupRef.current.style.transform = `translate3d(${dx.toFixed(2)}px, ${dy.toFixed(2)}px, 0)`;
      }
      if (rightPupilGroupRef.current) {
        rightPupilGroupRef.current.style.transform = `translate3d(${dx.toFixed(2)}px, ${dy.toFixed(2)}px, 0)`;
      }

      const blinkH = blink > 0.01 ? (16.8 * blink).toFixed(2) : "0";
      if (leftBlinkRef.current) leftBlinkRef.current.setAttribute("height", blinkH);
      if (rightBlinkRef.current) rightBlinkRef.current.setAttribute("height", blinkH);

      applySnowDom();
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
      const dt = p.lastTime > 0 ? Math.min(0.033, Math.max(0.001, (now - p.lastTime) / 1000)) : 0.016;
      p.lastTime = now;

      const rawSwipe = swipeRef ? swipeRef.current : fallbackSwipeRef.current;
      const targetSwipe = Math.max(-1, Math.min(1, rawSwipe));
      const swipeDelta = targetSwipe - p.prevSwipe;
      p.prevSwipe = targetSwipe;

      const sn = snowRef.current;
      if (snowEnabled && Math.abs(swipeDelta / dt) > 0.4) {
        const swipeSpeed = Math.max(-3, Math.min(3, -swipeDelta / dt));
        if (Math.abs(swipeDelta / dt) > 1.2 && sn.snowAccum > 0.08) {
          scatterSnow(swipeSpeed * 0.28, 0.24);
        } else {
          sn.windVx = Math.max(-1.25, Math.min(1.25, sn.windVx + swipeSpeed * 0.28));
          sn.inactivitySec = 0;
          sn.sleeping = false;
        }
        p.pomPomVel = Math.max(-220, Math.min(220, p.pomPomVel + Math.max(-140, Math.min(140, -swipeDelta * 260))));
      }

      [p.tilt, p.tiltVel] = stepSpring(p.tilt, p.tiltVel, targetSwipe * 12, 180, 21.5, dt);
      [p.leaf, p.leafVel] = stepSpring(p.leaf, p.leafVel, -targetSwipe * 18, 140, 18.9, dt);
      [p.eye, p.eyeVel] = stepSpring(p.eye, p.eyeVel, targetSwipe * 3.6, 160, 20.2, dt);
      [p.pomPom, p.pomPomVel] = stepSpring(p.pomPom, p.pomPomVel, -targetSwipe * 16, 140, 18.9, dt);

      const cleanTilt = Math.abs(p.tilt) < 0.02 && Math.abs(targetSwipe) < 0.01 ? 0 : p.tilt;
      const cleanLeaf = Math.abs(p.leaf) < 0.02 && Math.abs(targetSwipe) < 0.01 ? 0 : p.leaf;
      const cleanEye = Math.abs(p.eye) < 0.01 && Math.abs(targetSwipe) < 0.01 ? 0 : p.eye;
      const cleanPom = Math.abs(p.pomPom) < 0.02 && Math.abs(targetSwipe) < 0.01 ? 0 : p.pomPom;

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

      if (snowEnabled && !sn.sleeping) {
        sn.elapsedSec += dt;
        sn.inactivitySec += dt;
        if (sn.inactivitySec >= IDLE_SLEEP_SEC) {
          sn.sleeping = true;
          sn.globalAlpha = 0;
        } else {
          const fadeStart = IDLE_SLEEP_SEC - IDLE_FADE_SEC;
          sn.globalAlpha =
            sn.inactivitySec >= fadeStart
              ? 1 - smoothstep01((sn.inactivitySec - fadeStart) / IDLE_FADE_SEC)
              : Math.min(1, sn.globalAlpha + dt * 2.5);

          if (sn.pendingDrain > 0) {
            const drainStep = Math.min(sn.pendingDrain, dt * 1.15);
            sn.snowAccum = Math.max(0, sn.snowAccum - drainStep);
            sn.pendingDrain -= drainStep;
          } else if (sn.inactivitySec < fadeStart) {
            sn.snowAccum = Math.min(1, sn.snowAccum + dt / 7.0);
          }

          sn.windVx *= 1 - Math.min(1, 3.2 * dt);
          if (Math.abs(sn.windVx) < 0.005) sn.windVx = 0;

          for (let i = 0; i < MAX_SNOW_PARTICLES; i++) {
            sn.v[i] += sn.fallSpeed[i] * dt;
            if (sn.v[i] > 1) {
              sn.v[i] -= 1;
              sn.u[i] = 0.06 + Math.random() * 0.88;
            }
            sn.u[i] += (Math.sin(sn.elapsedSec * sn.swayFreq[i] + sn.swayPhase[i]) * sn.swayAmp[i] + sn.windVx) * dt;
            if (sn.u[i] < 0) sn.u[i] += 1;
            else if (sn.u[i] > 1) sn.u[i] -= 1;
          }
        }
      }

      if (effectiveMood === "SLEEPING") {
        sleepPhaseRef.current = (sleepPhaseRef.current + dt / 4.0) % 1;
      }

      applyDom(cleanTilt, cleanLeaf, cleanEye, cleanPom, blink, orbitDeg);

      const springSettled =
        Math.abs(targetSwipe) < 0.01 &&
        Math.abs(p.tilt) < 0.02 &&
        Math.abs(p.tiltVel) < 0.3 &&
        Math.abs(p.leaf) < 0.02 &&
        Math.abs(p.leafVel) < 0.3 &&
        Math.abs(p.eye) < 0.01 &&
        Math.abs(p.eyeVel) < 0.2 &&
        Math.abs(p.pomPom) < 0.02 &&
        Math.abs(p.pomPomVel) < 0.3;

      const snowAnimating = snowEnabled && !sn.sleeping;
      const stillAnimating =
        !springSettled ||
        spinStartRef.current !== null ||
        blinkStartMs !== null ||
        snowAnimating ||
        effectiveMood === "SLEEPING";

      if (stillAnimating) {
        rafId = requestAnimationFrame(loop);
      } else {
        rafId = 0;
        p.lastTime = 0;
        if (cleanTilt !== p.tilt || cleanLeaf !== p.leaf || cleanEye !== p.eye || cleanPom !== p.pomPom) {
          p.tilt = 0;
          p.tiltVel = 0;
          p.leaf = 0;
          p.leafVel = 0;
          p.eye = 0;
          p.eyeVel = 0;
          p.pomPom = 0;
          p.pomPomVel = 0;
          applyDom(0, 0, 0, 0, 0, 0);
        }
      }
    };

    const wake = () => {
      if (!paused && !document.hidden && rafId === 0) {
        physRef.current.lastTime = 0;
        rafId = requestAnimationFrame(loop);
      }
    };

    const triggerImpulse = (wind: number, pomVel: number) => {
      const p = physRef.current;
      if (snowEnabled && !paused && !document.hidden) {
        scatterSnow(wind, 0.30);
        p.pomPomVel = Math.max(-220, Math.min(220, p.pomPomVel + pomVel));
        wake();
      }
    };

    wakeFnRef.current = wake;
    impulseFnRef.current = triggerImpulse;
    if (swipeWakeRef) swipeWakeRef.current = wake;

    const startOrStop = () => {
      const sn = snowRef.current;
      if (paused || document.hidden) {
        if (rafId !== 0) {
          cancelAnimationFrame(rafId);
          rafId = 0;
        }
        clearBlinkTimer();
        blinkStartMs = null;
        physRef.current.lastTime = 0;
        applySnowDom();
        return;
      }

      if (snowEnabled) {
        sn.inactivitySec = 0;
        sn.sleeping = false;
      } else {
        sn.sleeping = true;
        sn.globalAlpha = 0;
        sn.windVx = 0;
        sn.snowAccum = 0;
        sn.pendingDrain = 0;
      }

      applyDom(0, 0, 0, 0, 0, 0);
      scheduleNextBlink();
      if (snowEnabled || effectiveMood === "SLEEPING") wake();
    };

    startOrStop();
    const onVisChange = () => startOrStop();
    document.addEventListener("visibilitychange", onVisChange);

    return () => {
      document.removeEventListener("visibilitychange", onVisChange);
      if (rafId !== 0) cancelAnimationFrame(rafId);
      clearBlinkTimer();
      wakeFnRef.current = null;
      impulseFnRef.current = null;
      if (swipeWakeRef) swipeWakeRef.current = null;
      physRef.current.lastTime = 0;
    };
  }, [effectiveMood, paused, snowEnabled, size, swipeRef, swipeWakeRef]);

  const isRotten = effectiveMood === "ROTTEN";
  const berryColor = isRotten ? "#7A3535" : "#DC2626";
  const leafColor = isRotten ? "#6E683B" : "#2EB872";
  const beanieStroke = (1.5 * (100 / Math.max(16, size))).toFixed(2);

  const mouthPath =
    effectiveMood === "FOCUSED"
      ? "M 44.6 56.8 Q 50 61.6 55.4 56.8"
      : effectiveMood === "EMPATHETIC"
      ? "M 45.5 57.5 Q 50 59.8 54.5 57.5"
      : effectiveMood === "PROUD"
      ? "M 43.8 55.5 Q 50 63.0 56.2 55.5"
      : effectiveMood === "MORNING_FRESH"
      ? "M 44.4 56.0 Q 50 62.2 55.6 56.0"
      : effectiveMood === "NIGHT_TIRED"
      ? "M 46.4 58.6 Q 50 59.0 53.6 58.6"
      : effectiveMood === "SLEEPING"
      ? "M 47.0 58.0 Q 50 59.5 53.0 58.0"
      : effectiveMood === "SLEEPY"
      ? "M 46.4 58.0 Q 50 60.2 53.6 58.0"
      : effectiveMood === "ROTTEN"
      ? "M 43.5 61.5 C 46.5 56.5 53.5 56.5 56.5 61.5"
      : "M 45 56.5 Q 50 61.5 55 56.5";

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 100 100"
      onClick={() => {
        impulseFnRef.current?.(0.7, 125);
        onClick?.();
      }}
      onMouseEnter={() => {
        impulseFnRef.current?.(0.4, 85);
      }}
      style={{ cursor: onClick ? "pointer" : "default", flexShrink: 0, overflow: "visible" }}
    >
      {/* Sap & Papyon Yapraklar */}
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
        <path
          ref={leftLeafSnowRef}
          fill="#FFFFFF"
          transform={isRotten ? "rotate(-14 50 84)" : undefined}
          visibility="hidden"
        />
        <path
          ref={rightLeafSnowRef}
          fill="#FFFFFF"
          transform={isRotten ? "rotate(14 50 84)" : undefined}
          visibility="hidden"
        />
      </g>

      {/* Gövde + Yüz + Mat 3D Yılbaşı Beresi */}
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
                d={`M ${cx - 4.8} 41.6 Q ${cx} 35.2 ${cx + 4.8} 41.6`}
                fill="none"
                stroke="#14181C"
                strokeWidth="2.8"
                strokeLinecap="round"
              />
            ) : effectiveMood === "SLEEPY" || effectiveMood === "SLEEPING" ? (
              <path
                d={`M ${cx - 4.7} 39.7 Q ${cx} 44.3 ${cx + 4.7} 39.7`}
                fill="none"
                stroke="#14181C"
                strokeWidth="2.7"
                strokeLinecap="round"
              />
            ) : effectiveMood === "NIGHT_TIRED" ? (
              <>
                <circle cx={cx} cy="42.4" r="3.2" fill="#14181C" />
                <circle cx={cx + 1.0} cy="41.2" r="1.05" fill="#FFFFFF" />
                <path
                  d={`M ${cx - 8.4} 40.5 A 8.4 8.4 0 0 1 ${cx + 8.4} 40.5 Z`}
                  fill={berryColor}
                />
                <line
                  x1={cx - 8.2}
                  y1="40.5"
                  x2={cx + 8.2}
                  y2="40.5"
                  stroke="#14181C"
                  strokeWidth="2.5"
                  strokeLinecap="round"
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
                  <circle
                    cx={cx}
                    cy="40"
                    r={
                      effectiveMood === "MORNING_FRESH"
                        ? "4.6"
                        : effectiveMood === "FOCUSED"
                        ? "4.25"
                        : "4.1"
                    }
                    fill="#14181C"
                  />
                  <circle
                    cx={cx + 1.65}
                    cy="38.35"
                    r={effectiveMood === "MORNING_FRESH" ? "1.75" : "1.55"}
                    fill="#FFFFFF"
                  />
                  {effectiveMood === "MORNING_FRESH" && (
                    <circle cx={cx - 1.4} cy="41.4" r="0.85" fill="#FFFFFF" />
                  )}
                </g>
                {effectiveMood === "FOCUSED" && (
                  <line
                    x1={idx === 0 ? cx - 7.8 : cx - 6.6}
                    y1={idx === 0 ? 25.4 : 27.8}
                    x2={idx === 0 ? cx + 6.6 : cx + 7.8}
                    y2={idx === 0 ? 27.8 : 25.4}
                    stroke="#14181C"
                    strokeWidth="2.5"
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

        {snowEnabled && !isRotten && (
          <g transform="rotate(12 50 42)">
            <path
              d="M 16.5 20.5 C 17 -1 50 -13 75 -1 Q 89 5 89 13.5 C 87.5 17.5 85 19.5 83.5 20.5 Q 50 10.5 16.5 20.5 Z"
              fill="#E11D2E"
            />
            <path
              d="M 70 -2 Q 87.5 4 88.8 13.5 C 87.5 17.5 85 19.5 83.5 20.5 Q 83 8 70 -2 Z"
              fill="#B91C1C"
            />
            <path
              d="M 16.5 20.5 C 17 -1 50 -13 75 -1 Q 89 5 89 13.5 C 87.5 17.5 85 19.5 83.5 20.5 Q 50 10.5 16.5 20.5 Z"
              fill="none"
              stroke="#14181C"
              strokeWidth={beanieStroke}
              strokeLinecap="round"
              strokeLinejoin="round"
            />
            <path ref={beanieSnowRef} fill="#FFFFFF" visibility="hidden" />
            <path
              d="M 16.5 20.5 Q 50 10.5 83.5 20.5 C 85.8 21.5 86.2 26.2 84.2 27.2 Q 50 18.2 15.8 27.2 C 13.8 26.2 14.2 21.5 16.5 20.5 Z"
              fill="#F6F4EF"
              stroke="#14181C"
              strokeWidth={beanieStroke}
              strokeLinecap="round"
              strokeLinejoin="round"
            />
            <g ref={pomPomGroupRef} style={{ willChange: "transform" }}>
              <circle
                cx="88"
                cy="16.5"
                r="6.5"
                fill="#F6F4EF"
                stroke="#14181C"
                strokeWidth={beanieStroke}
              />
            </g>
          </g>
        )}
      </g>

      {/* Gece 2+ saat hareketsizlikte süzülüp solan vektör z harfleri */}
      {effectiveMood === "SLEEPING" && (
        <g pointerEvents="none">
          {[0, 1, 2].map((idx) => (
            <path
              key={idx}
              ref={(el) => {
                sleepZRefs.current[idx] = el;
              }}
              d="M -3.1 -3.4 L 3.1 -3.4 L -3.1 3.4 L 3.1 3.4"
              fill="none"
              stroke="#9CA3AF"
              strokeWidth="1.9"
              strokeLinecap="round"
              strokeLinejoin="round"
              style={{ opacity: 0, willChange: "transform, opacity" }}
            />
          ))}
        </g>
      )}

      {/* Görünmez kare alanlı 14 parçacıklık mikro kar havuzu (GPU-composited) */}
      <g>
        {PARTICLE_INDICES.map((i) => (
          <circle
            key={i}
            ref={(el) => {
              particleRefs.current[i] = el;
            }}
            cx={0}
            cy={0}
            fill={SNOW_WHITE}
            style={{ opacity: 0, willChange: "transform, opacity" }}
          />
        ))}
      </g>
    </svg>
  );
});

export const MiniPartnerKokina: React.FC<{
  isLit: boolean;
  size?: number;
  title?: string;
}> = React.memo(({ isLit, size = 24, title }) => {
  const berryColor = isLit ? "#DC2626" : "#8A6A6A";
  const leafColor = isLit ? "#2EB872" : "#5E7469";

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 100 100"
      aria-label={title}
      style={{
        flexShrink: 0,
        opacity: isLit ? 1 : 0.38,
        transform: isLit ? "scale(1)" : "scale(0.94)",
        transition: "opacity 220ms ease, transform 240ms cubic-bezier(0.22, 1, 0.36, 1)",
      }}
    >
      {title && <title>{title}</title>}
      <line x1="50" y1="64" x2="50" y2="82" stroke={leafColor} strokeWidth="6.5" strokeLinecap="round" />
      <polygon fill={leafColor} points="50,77 36,70 28,77 16,81 28,87 36,92 50,83" />
      <polygon fill={leafColor} points="50,77 64,70 72,77 84,81 72,87 64,92 50,83" />
      <circle cx="50" cy="39" r="31" fill={berryColor} />
    </svg>
  );
});
