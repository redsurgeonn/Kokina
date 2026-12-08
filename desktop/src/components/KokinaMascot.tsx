import React, { useEffect, useRef, useState } from "react";
import type { KokinaMood } from "../types";

interface KokinaMascotProps {
  mood: KokinaMood;
  size?: number;
  spinTrigger?: number;
  onClick?: () => void;
}

/**
 * Android v0.8 KokinaMascot ile birebir aynı geometri + requestAnimationFrame (60/120/144 Hz VSYNC)
 * göz kırpma ve 360° sürekli trigonometrik göz dönmesi.
 */
export const KokinaMascot: React.FC<KokinaMascotProps> = ({
  mood,
  size = 32,
  spinTrigger = 0,
  onClick,
}) => {
  const [blink, setBlink] = useState(0);
  const [orbitDeg, setOrbitDeg] = useState(0);
  const spinStartRef = useRef<number | null>(null);
  const lastTriggerRef = useRef(spinTrigger);

  useEffect(() => {
    if (spinTrigger !== lastTriggerRef.current) {
      lastTriggerRef.current = spinTrigger;
      spinStartRef.current = performance.now();
    }
  }, [spinTrigger]);

  useEffect(() => {
    let rafId = 0;
    const canBlink = mood === "CALM" || mood === "EMPATHETIC";

    const loop = (now: number) => {
      if (canBlink) {
        const cycle = now % 4600;
        if (cycle >= 4300 && cycle <= 4450) {
          setBlink((cycle - 4300) / 150);
        } else if (cycle > 4450) {
          setBlink(1 - (cycle - 4450) / 150);
        } else {
          setBlink(0);
        }
      } else {
        setBlink(0);
      }

      if (spinStartRef.current !== null) {
        const elapsed = now - spinStartRef.current;
        const duration = 320;
        if (elapsed >= duration) {
          spinStartRef.current = null;
          setOrbitDeg(0);
        } else {
          const t = elapsed / duration;
          const eased = t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2;
          setOrbitDeg(eased * 360);
        }
      }

      rafId = requestAnimationFrame(loop);
    };

    rafId = requestAnimationFrame(loop);
    return () => cancelAnimationFrame(rafId);
  }, [mood]);

  const naturalDx = mood === "FOCUSED" ? 1.0 : mood === "EMPATHETIC" ? 0 : 1.2;
  const naturalDy = mood === "FOCUSED" ? 0.4 : mood === "EMPATHETIC" ? 0.8 : -0.8;
  const baseAngle = Math.atan2(naturalDy, naturalDx);
  const naturalR = Math.hypot(naturalDx, naturalDy);
  const maxR = 3.8;
  const orbitRad = (orbitDeg * Math.PI) / 180;
  const halfSin = Math.sin(orbitRad / 2);
  const r = naturalR + (maxR - naturalR) * halfSin * halfSin;
  const dx = r * Math.cos(baseAngle + orbitRad);
  const dy = r * Math.sin(baseAngle + orbitRad);

  const isRotten = mood === "ROTTEN";
  const berryColor = isRotten ? "#7A3535" : "#DC2626";
  const leafColor = isRotten ? "#6E683B" : "#2EB872";

  const mouthPath =
    mood === "FOCUSED"
      ? "M 46 57.5 L 54 57.5"
      : mood === "EMPATHETIC"
      ? "M 45.5 57.5 Q 50 59.8 54.5 57.5"
      : mood === "PROUD"
      ? "M 44 55.5 Q 50 62.5 56 55.5"
      : mood === "ROTTEN"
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
      {/* Kısa düz sap */}
      <line x1="50" y1="74" x2="50" y2="87" stroke={leafColor} strokeWidth="5.6" strokeLinecap="round" />

      {/* Simetrik papyon dikenli Kokina yaprakları (ROTTEN modunda ~14° aşağı sarkık) */}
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

      {/* Dış kontursuz tam yuvarlak meyve */}
      <circle cx="50" cy="42" r="34" fill={berryColor} />

      {/* Çürümüş Kokina: 2 ufak düz koyu leke (#4F2020) */}
      {isRotten && (
        <>
          <circle cx="29" cy="57" r="4.6" fill="#4F2020" />
          <circle cx="68" cy="23" r="3.4" fill="#4F2020" />
        </>
      )}

      {/* İki büyük göz (tamamen kırmızı dairenin içinde) */}
      {[37, 63].map((cx, idx) => (
        <g key={cx}>
          <circle cx={cx} cy="40" r="11.4" fill="#14181C" />
          <circle cx={cx} cy="40" r="8.4" fill="#FFFFFF" />

          {mood === "PROUD" ? (
            <path
              d={`M ${cx - 4.8} 41.5 Q ${cx} 35.4 ${cx + 4.8} 41.5`}
              fill="none"
              stroke="#14181C"
              strokeWidth="2.8"
              strokeLinecap="round"
            />
          ) : mood === "SLEEPY" ? (
            <>
              <circle cx={cx} cy="41.8" r="3.4" fill="#14181C" />
              <path
                d={`M ${cx - 8.4} 40 A 8.4 8.4 0 0 1 ${cx + 8.4} 40 Z`}
                fill="#14181C"
              />
            </>
          ) : mood === "ROTTEN" ? (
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
              <circle cx={cx + dx} cy={40 + dy} r="4.1" fill="#14181C" />
              <circle cx={cx + dx + 1.65} cy={40 + dy - 1.65} r="1.55" fill="#FFFFFF" />
              {mood === "FOCUSED" && (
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
              {blink > 0.01 && (
                <rect
                  x={cx - 8.4}
                  y={40 - 8.4}
                  width="16.8"
                  height={16.8 * blink}
                  rx="4"
                  fill="#14181C"
                />
              )}
            </>
          )}
        </g>
      ))}

      {/* Minik kavisli siyah gülümseme */}
      <path d={mouthPath} fill="none" stroke="#14181C" strokeWidth="2.8" strokeLinecap="round" />
    </svg>
  );
};
