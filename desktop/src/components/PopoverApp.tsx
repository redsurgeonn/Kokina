import React, { useEffect, useMemo, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { open as openDialog, save as saveDialog } from "@tauri-apps/plugin-dialog";
import {
  enable as enableAutostart,
  disable as disableAutostart,
  isEnabled as isAutostartEnabled,
} from "@tauri-apps/plugin-autostart";
import { KokinaMascot } from "./KokinaMascot";
import {
  type ActionFeedbackResponse,
  type ActiveFocusSession,
  type DesktopLocalState,
  type HabitTrackingMode,
  type KokinaMood,
  type PendingEvaluationItem,
  type RoutineReminderConfig,
  type SkipReason,
  type TaskDto,
  type TaskType,
  SKIP_REASON_LABELS,
  evaluateHabitStatus,
  isNewerVersion,
  playSoftBell,
  scoreForLog,
  todayDateKey,
} from "../types";

type ActiveScreen = "HOME" | "PERFORMANCE" | "SETTINGS";
type PerfPeriod = "WEEKLY" | "MONTHLY" | "YEARLY";

interface BlindEvalState {
  task: TaskDto;
  lockedPre: number;
  usedTimerMinutes: number | null;
  pendingItem: PendingEvaluationItem | null;
  queuePos: number | null;
  queueTotal: number | null;
}

const SleepZzzIcon: React.FC<{ size?: number; color?: string }> = ({ size = 14, color = "currentColor" }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" fill="none">
    <path d="M3.5 13.5 H11.5 L3.5 20.5 H11.5" stroke={color} strokeWidth="2.3" strokeLinecap="round" strokeLinejoin="round" />
    <path d="M11.5 7.5 H17.5 L11.5 12.5 H17.5" stroke={color} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
    <path d="M16.5 3.2 H20.8 L16.5 6.6 H20.8" stroke={color} strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" />
  </svg>
);

const ResistanceRing: React.FC<{ score: number; size?: number }> = ({ score, size = 34 }) => {
  const s = Math.max(1, Math.min(10, score));
  const color = s <= 3 ? "#2EB872" : s <= 6 ? "#F5A623" : "#C9644A";
  return (
    <div
      style={{
        width: size,
        height: size,
        borderRadius: "50%",
        border: `2.5px solid ${color}`,
        display: "inline-flex",
        alignItems: "center",
        justifyContent: "center",
        fontSize: 12,
        fontWeight: 800,
        color,
        flexShrink: 0,
      }}
    >
      {s}
    </div>
  );
};

function lerpHex(hexA: string, hexB: string, t: number): string {
  const clamped = Math.max(0, Math.min(1, t));
  const pa = parseInt(hexA.slice(1), 16);
  const pb = parseInt(hexB.slice(1), 16);
  const r = Math.round(((pa >> 16) & 255) + (((pb >> 16) & 255) - ((pa >> 16) & 255)) * clamped);
  const g = Math.round(((pa >> 8) & 255) + (((pb >> 8) & 255) - ((pa >> 8) & 255)) * clamped);
  const b = Math.round((pa & 255) + ((pb & 255) - (pa & 255)) * clamped);
  return `#${((1 << 24) | (r << 16) | (g << 8) | b).toString(16).slice(1)}`;
}

export const PopoverApp: React.FC = () => {
  const [state, setState] = useState<DesktopLocalState | null>(null);
  const [screen, setScreen] = useState<ActiveScreen>("HOME");
  const [activeTabIdx, setActiveTabIdx] = useState<number>(0); // 0: Görevler, 1: Rutinler, 2: Odak
  const [dragOffset, setDragOffset] = useState<number>(0); // -1..+1 while dragging
  const dragStartRef = useRef<{ x: number; y: number; locked: "h" | "v" | null } | null>(null);
  const wheelAccumRef = useRef(0);
  const wheelTimeoutRef = useRef<number | null>(null);

  const [spinTrigger, setSpinTrigger] = useState(0);
  const [cheer, setCheer] = useState(false);

  const [island, setIsland] = useState<{ text: string; mood: KokinaMood; border: string; showOffDay?: boolean } | null>(null);
  const islandTimerRef = useRef<number | null>(null);

  const [blindEval, setBlindEval] = useState<BlindEvalState | null>(null);
  const [blindScore, setBlindScore] = useState(5);
  const [queueSessionTotal, setQueueSessionTotal] = useState(0);
  const [suppressQueue, setSuppressQueue] = useState(false);

  const [skipTaskTarget, setSkipTaskTarget] = useState<TaskDto | null>(null);
  const [editorTask, setEditorTask] = useState<TaskDto | "NEW" | null>(null);

  // Focus tab state
  const [focusTaskLink, setFocusTaskLink] = useState<TaskDto | null>(null);
  const [focusMinInput, setFocusMinInput] = useState("25");
  const [breakMinInput, setBreakMinInput] = useState("5");
  const [cyclesInput, setCyclesInput] = useState("1");
  const [nowMs, setNowMs] = useState(() => Date.now());
  const audioRef = useRef<HTMLAudioElement | null>(null);

  // Performance & Settings local form states
  const [perfPeriod, setPerfPeriod] = useState<PerfPeriod>("WEEKLY");
  const [sbEmailInput, setSbEmailInput] = useState("");
  const [sbPassInput, setSbPassInput] = useState("");
  const [showPass, setShowPass] = useState(false);
  const [syncBusy, setSyncBusy] = useState(false);
  const [autostartOn, setAutostartOn] = useState(false);

  const showIsland = (text: string, mood: KokinaMood, border: string, durationMs = 4500, showOffDay = false) => {
    if (islandTimerRef.current) window.clearTimeout(islandTimerRef.current);
    setIsland({ text, mood, border, showOffDay });
    islandTimerRef.current = window.setTimeout(() => setIsland(null), durationMs);
  };

  useEffect(() => {
    invoke<DesktopLocalState>("get_state")
      .then((s) => {
        setState(s);
        setSbEmailInput(s.supabaseConfig?.email ?? "");
        setFocusMinInput(String(s.payload.preferences.focusPreferences.defaultFocusMinutes || 25));
        setBreakMinInput(String(s.payload.preferences.focusPreferences.defaultBreakMinutes || 5));
        setCyclesInput(String(s.payload.preferences.focusPreferences.defaultCycles || 1));
      })
      .catch(() => {});

    isAutostartEnabled().then(setAutostartOn).catch(() => {});

    const unlistenState = listen<DesktopLocalState>("kokina-state-updated", (e) => {
      setState(e.payload);
    });
    const unlistenHide = listen("kokina-popover-hiding", () => {
      setSpinTrigger((n) => n + 1);
      setSuppressQueue(false);
    });
    const unlistenFocusDone = listen<ActiveFocusSession>("kokina-focus-completed", async () => {
      setScreen("HOME");
      setActiveTabIdx(2);
      setCheer(true);
      setTimeout(() => setCheer(false), 1600);
      const latest = await invoke<DesktopLocalState>("get_state").catch(() => null);
      const customPath = latest?.payload.preferences.focusPreferences.customSoundUri;
      if (customPath) {
        try {
          const dataUrl = await invoke<string>("read_audio_file_base64", { filePath: customPath });
          if (audioRef.current) audioRef.current.pause();
          const el = new Audio(dataUrl);
          el.loop = true;
          audioRef.current = el;
          await el.play();
        } catch {
          playSoftBell();
        }
      } else {
        playSoftBell();
      }
    });

    return () => {
      unlistenState.then((f) => f());
      unlistenHide.then((f) => f());
      unlistenFocusDone.then((f) => f());
    };
  }, []);

  useEffect(() => {
    const active = state?.activeFocusSession;
    if (!active || active.isPaused || active.completedTriggered) return;
    const id = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [state?.activeFocusSession]);

  // Widget FIFO değerlendirme kuyruğu
  useEffect(() => {
    if (!state || blindEval || suppressQueue) return;
    const queue = state.payload.pendingEvaluations;
    if (queue.length === 0) {
      setQueueSessionTotal(0);
      return;
    }
    const head = queue[0];
    const task = state.payload.tasks.find((t) => t.id === head.taskId && !t.isArchived);
    if (!task) return;
    const total = Math.max(queueSessionTotal, queue.length);
    if (total !== queueSessionTotal) setQueueSessionTotal(total);
    const pos = Math.max(1, total - queue.length + 1);
    setBlindScore(5);
    setBlindEval({
      task,
      lockedPre: head.preResistanceSnapshot,
      usedTimerMinutes: null,
      pendingItem: head,
      queuePos: pos,
      queueTotal: total,
    });
  }, [state, blindEval, suppressQueue, queueSessionTotal]);

  const prefs = state?.payload.preferences;
  const theme = prefs?.themeMode ?? "DARK";
  const isDark = theme === "DARK";
  const isOffDay = prefs?.isOffDayMode ?? false;
  const today = todayDateKey();

  const tasksById = useMemo(() => {
    const map = new Map<number, TaskDto>();
    for (const t of state?.payload.tasks ?? []) map.set(t.id, t);
    return map;
  }, [state?.payload.tasks]);

  const todayLogs = useMemo(
    () => (state?.payload.taskLogs ?? []).filter((l) => l.dateKey === today),
    [state?.payload.taskLogs, today]
  );

  const todayScore = useMemo(
    () => todayLogs.reduce((acc, l) => acc + scoreForLog(l, tasksById), 0),
    [todayLogs, tasksById]
  );

  const activeTasks = useMemo(
    () => (state?.payload.tasks ?? []).filter((t) => !t.isArchived),
    [state?.payload.tasks]
  );

  const latestTodayLogByTask = useMemo(() => {
    const m = new Map<number, (typeof todayLogs)[number]>();
    for (const l of todayLogs) m.set(l.taskId, l);
    return m;
  }, [todayLogs]);

  const weeklyFocusTask = useMemo(
    () => activeTasks.find((t) => t.isWeeklyFocus && (!isOffDay || t.isOffDayTask)) ?? null,
    [activeTasks, isOffDay]
  );

  const splitTasks = (type: TaskType) => {
    const all = activeTasks.filter(
      (t) => t.type === type && t.id !== weeklyFocusTask?.id && (!isOffDay || t.isOffDayTask)
    );
    return {
      pending: all.filter((t) => !latestTodayLogByTask.has(t.id)),
      handled: all.filter((t) => latestTodayLogByTask.has(t.id)),
    };
  };

  const oneTimeSplit = useMemo(() => splitTasks("ONE_TIME"), [activeTasks, weeklyFocusTask, isOffDay, latestTodayLogByTask]);
  const routineSplit = useMemo(() => splitTasks("DAILY_ROUTINE"), [activeTasks, weeklyFocusTask, isOffDay, latestTodayLogByTask]);

  const stopAlarmAudio = () => {
    if (audioRef.current) {
      audioRef.current.pause();
      audioRef.current.currentTime = 0;
      audioRef.current = null;
    }
  };

  const handleDirectTick = async (task: TaskDto, preOverride?: number, timerMin?: number) => {
    if (!state) return;
    if (task.type === "DAILY_ROUTINE") {
      const mode = state.payload.preferences.routineTrackingModes[String(task.id)] ?? "AUTO";
      const grad = evaluateHabitStatus(state.payload.taskLogs, task.id, task.resistanceScore);
      const shouldAsk = mode === "ALWAYS_ASK" ? true : mode === "OFF" ? false : !grad.isAutoGraduated;
      if (!shouldAsk) {
        const res = await invoke<ActionFeedbackResponse>("quick_complete_graduated", { taskId: task.id });
        setState(res.state);
        if (res.islandMessage) showIsland(res.islandMessage, "PROUD", "var(--routines-edge)", 3000);
        return;
      }
    }
    setBlindScore(5);
    setBlindEval({
      task,
      lockedPre: preOverride ?? task.resistanceScore,
      usedTimerMinutes: timerMin ?? null,
      pendingItem: null,
      queuePos: null,
      queueTotal: null,
    });
  };

  const confirmBlindEval = async () => {
    if (!blindEval) return;
    try {
      const res = blindEval.pendingItem
        ? await invoke<ActionFeedbackResponse>("submit_pending_evaluation", {
            taskId: blindEval.pendingItem.taskId,
            completedAtMillis: blindEval.pendingItem.completedAtMillis,
            postDifficultyScore: blindScore,
          })
        : await invoke<ActionFeedbackResponse>("complete_task", {
            taskId: blindEval.task.id,
            lockedPreResistance: blindEval.lockedPre,
            postDifficultyScore: blindScore,
            usedTimerMinutes: blindEval.usedTimerMinutes,
          });
      setState(res.state);
      setBlindEval(null);
      if (res.islandMessage) {
        showIsland(
          res.islandMessage,
          "PROUD",
          res.graduatedNow ? "var(--routines-edge)" : "var(--amber-edge)",
          4500
        );
      }
    } catch {
      setBlindEval(null);
    }
  };

  const activeFocus = state?.activeFocusSession ?? null;
  const focusRemainingSec = activeFocus
    ? activeFocus.isPaused
      ? activeFocus.pausedRemainingSeconds
      : Math.max(0, Math.floor((activeFocus.endTimeMillis - nowMs) / 1000))
    : 0;
  const fmtSec = (sec: number) => `${String(Math.floor(sec / 60)).padStart(2, "0")}:${String(sec % 60).padStart(2, "0")}`;

  const updateTag = state?.updateCache?.latestReleaseTag ?? "";
  const updateUrl = state?.updateCache?.latestReleaseUrl ?? "";
  const hasUpdate = isNewerVersion(updateTag, "0.9.1") && Boolean(updateUrl);

  // 3-tab sürekli konum (0..2) ve renk enterpolasyonu
  const pagePos = Math.max(0, Math.min(2, activeTabIdx + dragOffset));
  const cTasksFill = isDark ? "#2EA8F2" : "#1D8FE1";
  const cTasksEdge = isDark ? "#1A78B5" : "#1269A8";
  const cTasksOn = isDark ? "#041C2C" : "#FFFFFF";
  const cRoutFill = isDark ? "#2EB872" : "#1FA363";
  const cRoutEdge = isDark ? "#1D824E" : "#147546";
  const cRoutOn = isDark ? "#042112" : "#FFFFFF";
  const cAmberFill = isDark ? "#F5A623" : "#D98A0F";
  const cAmberEdge = isDark ? "#B8760B" : "#A36304";
  const cAmberOn = isDark ? "#241600" : "#FFFFFF";

  const pillFill = pagePos <= 1 ? lerpHex(cTasksFill, cRoutFill, pagePos) : lerpHex(cRoutFill, cAmberFill, pagePos - 1);
  const pillEdge = pagePos <= 1 ? lerpHex(cTasksEdge, cRoutEdge, pagePos) : lerpHex(cRoutEdge, cAmberEdge, pagePos - 1);
  const pillOn = pagePos <= 1 ? lerpHex(cTasksOn, cRoutOn, pagePos) : lerpHex(cRoutOn, cAmberOn, pagePos - 1);

  const fabScale = Math.max(0, Math.min(1, 1 - Math.max(0, pagePos - 1)));

  // Fare / dokunmatik / touchpad yatay kaydırma yönetimi
  const onPagerPointerDown = (e: React.PointerEvent) => {
    if ((e.target as HTMLElement).closest("button, input, textarea, label")) return;
    dragStartRef.current = { x: e.clientX, y: e.clientY, locked: null };
  };

  const onPagerPointerMove = (e: React.PointerEvent) => {
    const start = dragStartRef.current;
    if (!start) return;
    const dx = e.clientX - start.x;
    const dy = e.clientY - start.y;
    if (!start.locked) {
      if (Math.abs(dx) > 10 && Math.abs(dx) > Math.abs(dy) * 1.2) {
        start.locked = "h";
      } else if (Math.abs(dy) > 10) {
        start.locked = "v";
      }
    }
    if (start.locked === "h") {
      setDragOffset(Math.max(-1, Math.min(1, -dx / 280)));
    }
  };

  const finishPagerDrag = () => {
    if (!dragStartRef.current) return;
    if (dragStartRef.current.locked === "h") {
      if (dragOffset > 0.22 && activeTabIdx < 2) setActiveTabIdx((i) => i + 1);
      else if (dragOffset < -0.22 && activeTabIdx > 0) setActiveTabIdx((i) => i - 1);
    }
    dragStartRef.current = null;
    setDragOffset(0);
  };

  const onPagerWheel = (e: React.WheelEvent) => {
    if (Math.abs(e.deltaX) > Math.abs(e.deltaY) && Math.abs(e.deltaX) > 6) {
      wheelAccumRef.current += e.deltaX;
      setDragOffset(Math.max(-0.9, Math.min(0.9, wheelAccumRef.current / 220)));
      if (wheelTimeoutRef.current) window.clearTimeout(wheelTimeoutRef.current);
      wheelTimeoutRef.current = window.setTimeout(() => {
        if (wheelAccumRef.current > 70 && activeTabIdx < 2) setActiveTabIdx((i) => i + 1);
        else if (wheelAccumRef.current < -70 && activeTabIdx > 0) setActiveTabIdx((i) => i - 1);
        wheelAccumRef.current = 0;
        setDragOffset(0);
      }, 90);
    }
  };

  const startTaskToOdak = (task: TaskDto) => {
    setFocusTaskLink(task);
    setScreen("HOME");
    setActiveTabIdx(2);
  };

  const isSupabaseAuthed = Boolean(state?.supabaseConfig?.userId && (state?.supabaseConfig?.accessToken || state?.supabaseConfig?.refreshToken));

  return (
    <div data-theme={theme} className="popover-shell">
      {/* TEMİZ ÜST BAR (kronometre ikonu kaldırıldı) */}
      <div
        style={{
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          padding: "10px 12px 8px",
          borderBottom: "1.5px solid var(--card-border)",
          background: "var(--bg)",
        }}
      >
        <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <KokinaMascot
            mood={cheer ? "PROUD" : isOffDay ? "SLEEPY" : "CALM"}
            size={30}
            spinTrigger={spinTrigger}
            swipeProgress={dragOffset}
            activeTabIndex={screen === "HOME" ? activeTabIdx : 0}
            onClick={() => {
              setCheer(true);
              setSpinTrigger((n) => n + 1);
              setTimeout(() => setCheer(false), 1200);
            }}
          />
          <div>
            <div style={{ fontWeight: 800, fontSize: 15, lineHeight: 1.1 }}>Kokina</div>
            <div
              onClick={() => setScreen("PERFORMANCE")}
              style={{
                marginTop: 2,
                display: "inline-flex",
                alignItems: "center",
                gap: 4,
                padding: "1px 6px",
                borderRadius: 6,
                background: "var(--surface-var)",
                border: "1px solid var(--amber-edge)",
                fontSize: 11,
                fontWeight: 800,
                cursor: "pointer",
              }}
            >
              <span style={{ color: "var(--amber-fill)" }}>⚡</span>
              <span>
                {todayScore} / {prefs?.dailyScoreTarget ?? 150}
              </span>
            </div>
          </div>
        </div>

        <div style={{ display: "flex", alignItems: "center", gap: 5 }}>
          <button
            className={`tactile-btn ${isOffDay ? "offday" : ""}`}
            style={{ padding: "5px 8px", fontSize: 11 }}
            onClick={() => {
              const next = !isOffDay;
              invoke<DesktopLocalState>("set_off_day_mode", { enabled: next }).then(setState);
              if (next) showIsland("Off-Day aktif • Hafif adımlar", "SLEEPY", "var(--offday-edge)", 2500);
            }}
          >
            <SleepZzzIcon size={13} color={isOffDay ? "#FFFFFF" : "var(--offday-fill)"} />
            Off-Day
          </button>

          <button
            className={`icon-btn ${state?.popoverPinned ? "active" : ""}`}
            title={state?.popoverPinned ? "Sabitlemeyi Kaldır" : "Açık Kilitle"}
            onClick={() =>
              invoke<DesktopLocalState>("set_popover_pinned", { pinned: !(state?.popoverPinned ?? false) }).then(setState)
            }
          >
            📌
          </button>
          <button
            className={`icon-btn ${screen === "PERFORMANCE" ? "active" : ""}`}
            title="Performans"
            onClick={() => setScreen(screen === "PERFORMANCE" ? "HOME" : "PERFORMANCE")}
          >
            📊
          </button>
          <button
            className={`icon-btn ${screen === "SETTINGS" ? "active" : ""}`}
            title="Ayarlar"
            onClick={() => setScreen(screen === "SETTINGS" ? "HOME" : "SETTINGS")}
          >
            ⚙
          </button>
        </div>
      </div>

      {/* KOKINA ISLAND */}
      {(island || (activeFocus && !(screen === "HOME" && activeTabIdx === 2))) && (
        <div style={{ padding: "8px 12px 0" }}>
          <div
            className="tactile-card"
            style={{
              padding: "8px 10px",
              borderColor: island ? island.border : "var(--amber-edge)",
              boxShadow: `0 3.5px 0 ${island ? island.border : "var(--amber-edge)"}`,
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              gap: 8,
            }}
          >
            <div
              style={{ display: "flex", alignItems: "center", gap: 8, flex: 1, cursor: activeFocus ? "pointer" : "default" }}
              onClick={() => {
                if (!island && activeFocus) {
                  setScreen("HOME");
                  setActiveTabIdx(2);
                }
              }}
            >
              <KokinaMascot mood={island ? island.mood : "FOCUSED"} size={24} />
              <div style={{ fontSize: 11.5, fontWeight: 700, lineHeight: 1.3 }}>
                {island
                  ? island.text
                  : `${fmtSec(focusRemainingSec)} • ${activeFocus?.phase === "BREAK" ? "Mola" : activeFocus?.taskTitle || "Odak"}`}
              </div>
            </div>
            {island?.showOffDay && !isOffDay && (
              <button
                className="tactile-btn offday"
                style={{ padding: "4px 7px", fontSize: 11 }}
                onClick={() => {
                  invoke<DesktopLocalState>("set_off_day_mode", { enabled: true }).then(setState);
                  setIsland(null);
                }}
              >
                <SleepZzzIcon size={12} color="#FFFFFF" /> Off-Day
              </button>
            )}
          </div>
        </div>
      )}

      {/* ANA 3 SEKMELİ YATAY KAYDIRMALI EKRAN */}
      {screen === "HOME" && (
        <div style={{ flex: 1, display: "flex", flexDirection: "column", overflow: "hidden" }}>
          {/* Akıcı Renk Enterpolasyonlu 3'lü Dokunsal Sekme Çubuğu */}
          <div style={{ padding: "8px 12px 4px" }}>
            <div
              style={{
                position: "relative",
                height: 40,
                borderRadius: 13,
                background: "var(--surface-var)",
                border: "1.5px solid var(--card-border)",
                padding: 3,
                display: "flex",
              }}
            >
              {/* Kayan 3D dokunsal kapsül */}
              <div
                style={{
                  position: "absolute",
                  top: 3,
                  bottom: 6,
                  left: `calc(3px + ${(pagePos / 3) * 100}% - ${(pagePos / 3) * 6}px)`,
                  width: "calc(33.333% - 2px)",
                  borderRadius: 9,
                  background: pillFill,
                  border: `1.5px solid ${pillEdge}`,
                  boxShadow: `0 3px 0 ${pillEdge}`,
                  transition: dragOffset === 0 ? "left 260ms cubic-bezier(0.22, 1, 0.36, 1), background 220ms ease" : "none",
                  pointerEvents: "none",
                }}
              />
              {["Görevler", "Rutinler", "Odak"].map((label, idx) => {
                const isNear = Math.abs(pagePos - idx) < 0.5;
                return (
                  <button
                    key={label}
                    onClick={() => setActiveTabIdx(idx)}
                    style={{
                      flex: 1,
                      position: "relative",
                      zIndex: 2,
                      background: "transparent",
                      border: "none",
                      fontSize: 12,
                      fontWeight: isNear ? 800 : 600,
                      color: isNear ? pillOn : "var(--on-muted)",
                      cursor: "pointer",
                      paddingBottom: 2,
                    }}
                  >
                    {label}
                  </button>
                );
              })}
            </div>
          </div>

          {/* 3 Sayfalı Yatay Kaydırma Alanı */}
          <div
            onPointerDown={onPagerPointerDown}
            onPointerMove={onPagerPointerMove}
            onPointerUp={finishPagerDrag}
            onPointerCancel={finishPagerDrag}
            onWheel={onPagerWheel}
            style={{ flex: 1, overflow: "hidden", position: "relative" }}
          >
            <div
              style={{
                display: "flex",
                width: "300%",
                height: "100%",
                transform: `translateX(-${(pagePos / 3) * 100}%)`,
                transition: dragOffset === 0 ? "transform 300ms cubic-bezier(0.22, 1, 0.36, 1)" : "none",
              }}
            >
              {/* SAYFA 0: GÖREVLER */}
              <div
                className="scroll-body"
                style={{
                  width: "33.3333%",
                  transform: `scale(${1 - Math.min(1, Math.abs(pagePos - 0)) * 0.04})`,
                  opacity: 1 - Math.min(1, Math.abs(pagePos - 0)) * 0.35,
                  transition: dragOffset === 0 ? "transform 280ms ease, opacity 280ms ease" : "none",
                }}
              >
                {hasUpdate && (
                  <div
                    className="tactile-card"
                    onClick={() => invoke("open_external_url", { url: updateUrl }).catch(() => {})}
                    style={{
                      borderColor: "var(--amber-edge)",
                      boxShadow: "0 3.5px 0 var(--amber-edge)",
                      display: "flex",
                      alignItems: "center",
                      gap: 10,
                      padding: "8px 10px",
                      cursor: "pointer",
                    }}
                  >
                    <KokinaMascot mood="ROTTEN" size={28} />
                    <div style={{ flex: 1 }}>
                      <div style={{ fontSize: 12, fontWeight: 800 }}>Güncelleme var, Kokina'nı güncelle</div>
                      <div style={{ fontSize: 11, color: "var(--on-muted)" }}>
                        Yeni sürüm: {updateTag} • GitHub'da aç
                      </div>
                    </div>
                  </div>
                )}

                <TaskListSection
                  isOffDay={isOffDay}
                  weeklyFocusTask={weeklyFocusTask?.type === "ONE_TIME" ? weeklyFocusTask : null}
                  pendingTasks={oneTimeSplit.pending}
                  handledTasks={oneTimeSplit.handled}
                  latestTodayLogByTask={latestTodayLogByTask}
                  spinTrigger={spinTrigger}
                  onStart={startTaskToOdak}
                  onTick={(t) => handleDirectTick(t)}
                  onSkip={(t) => setSkipTaskTarget(t)}
                  onEdit={(t) => setEditorTask(t)}
                />
              </div>

              {/* SAYFA 1: RUTİNLER */}
              <div
                className="scroll-body"
                style={{
                  width: "33.3333%",
                  transform: `scale(${1 - Math.min(1, Math.abs(pagePos - 1)) * 0.04})`,
                  opacity: 1 - Math.min(1, Math.abs(pagePos - 1)) * 0.35,
                  transition: dragOffset === 0 ? "transform 280ms ease, opacity 280ms ease" : "none",
                }}
              >
                <TaskListSection
                  isOffDay={isOffDay}
                  weeklyFocusTask={weeklyFocusTask?.type === "DAILY_ROUTINE" ? weeklyFocusTask : null}
                  pendingTasks={routineSplit.pending}
                  handledTasks={routineSplit.handled}
                  latestTodayLogByTask={latestTodayLogByTask}
                  spinTrigger={spinTrigger}
                  onStart={startTaskToOdak}
                  onTick={(t) => handleDirectTick(t)}
                  onSkip={(t) => setSkipTaskTarget(t)}
                  onEdit={(t) => setEditorTask(t)}
                />
              </div>

              {/* SAYFA 2: ODAK */}
              <div
                className="scroll-body"
                style={{
                  width: "33.3333%",
                  paddingBottom: 24,
                  transform: `scale(${1 - Math.min(1, Math.abs(pagePos - 2)) * 0.04})`,
                  opacity: 1 - Math.min(1, Math.abs(pagePos - 2)) * 0.35,
                  transition: dragOffset === 0 ? "transform 280ms ease, opacity 280ms ease" : "none",
                }}
              >
                {/* Bağlı görev şeridi */}
                <div
                  className="tactile-card"
                  style={{
                    borderColor: focusTaskLink ? "var(--amber-edge)" : "var(--card-border)",
                    boxShadow: `0 3.5px 0 ${focusTaskLink ? "var(--amber-edge)" : "var(--card-edge)"}`,
                    display: "flex",
                    justifyContent: "space-between",
                    alignItems: "center",
                    gap: 8,
                  }}
                >
                  <div style={{ flex: 1 }}>
                    <div style={{ fontSize: 10.5, fontWeight: 800, color: "var(--amber-fill)" }}>
                      {focusTaskLink ? "ODAK HEDEFİ" : "BAĞIMSIZ ODAK"}
                    </div>
                    <div style={{ fontSize: 12.5, fontWeight: 700, marginTop: 2 }}>
                      {focusTaskLink ? focusTaskLink.title : "Görevler veya Rutinler'den Başla ile bağlayabilirsin."}
                    </div>
                  </div>
                  {focusTaskLink && !activeFocus && (
                    <button
                      className="tactile-btn"
                      style={{ padding: "4px 8px", fontSize: 11 }}
                      onClick={() => setFocusTaskLink(null)}
                    >
                      Kaldır
                    </button>
                  )}
                </div>

                {activeFocus ? (
                  <div
                    className="tactile-card"
                    style={{
                      textAlign: "center",
                      borderColor: "var(--amber-edge)",
                      boxShadow: "0 3.5px 0 var(--amber-edge)",
                      display: "flex",
                      flexDirection: "column",
                      alignItems: "center",
                      gap: 10,
                    }}
                  >
                    <div style={{ fontSize: 12, fontWeight: 800, color: "var(--amber-fill)" }}>
                      {activeFocus.phase === "BREAK"
                        ? `Mola (${activeFocus.breakMinutes} dk)`
                        : `Odak (${activeFocus.focusMinutes} dk) • Döngü ${activeFocus.currentCycle}/${activeFocus.totalCycles}`}
                    </div>
                    <KokinaMascot mood={focusRemainingSec === 0 ? "PROUD" : "FOCUSED"} size={60} />
                    <div style={{ fontSize: 32, fontWeight: 900, color: "var(--amber-fill)" }}>
                      {focusRemainingSec === 0 ? "Süre Doldu" : fmtSec(focusRemainingSec)}
                    </div>

                    {audioRef.current && (
                      <button className="tactile-btn" style={{ width: "100%" }} onClick={stopAlarmAudio}>
                        Sesi Sustur
                      </button>
                    )}

                    <div style={{ display: "flex", gap: 8, width: "100%" }}>
                      {focusRemainingSec > 0 && (
                        <button
                          className="tactile-btn"
                          style={{ flex: 1 }}
                          onClick={() => invoke<DesktopLocalState>("toggle_focus_pause").then(setState)}
                        >
                          {activeFocus.isPaused ? "Devam Et" : "Duraklat"}
                        </button>
                      )}
                      {focusRemainingSec === 0 &&
                        ((activeFocus.phase === "FOCUS" && activeFocus.breakMinutes > 0) ||
                          (activeFocus.phase === "BREAK" && activeFocus.currentCycle < activeFocus.totalCycles)) && (
                          <button
                            className="tactile-btn routines"
                            style={{ flex: 1 }}
                            onClick={() => {
                              stopAlarmAudio();
                              invoke<DesktopLocalState>("advance_focus_phase").then(setState);
                            }}
                          >
                            {activeFocus.phase === "FOCUS" ? "Molaya Geç" : "Sonraki Döngü"}
                          </button>
                        )}
                      <button
                        className="tactile-btn"
                        style={{ flex: 1 }}
                        onClick={() => {
                          stopAlarmAudio();
                          invoke<DesktopLocalState>("stop_focus_session").then(setState);
                        }}
                      >
                        Durdur
                      </button>
                    </div>

                    {activeFocus.taskId && (
                      <button
                        className="tactile-btn amber"
                        style={{ width: "100%" }}
                        onClick={async () => {
                          stopAlarmAudio();
                          const linked = tasksById.get(activeFocus.taskId!);
                          const s = await invoke<DesktopLocalState>("stop_focus_session");
                          setState(s);
                          setFocusTaskLink(null);
                          if (linked) {
                            handleDirectTick(linked, activeFocus.preTensionScore ?? linked.resistanceScore, activeFocus.focusMinutes);
                          }
                        }}
                      >
                        Görevi Tamamla (Kör Değerlendirme)
                      </button>
                    )}
                  </div>
                ) : (
                  <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 10 }}>
                    <div style={{ fontSize: 11.5, fontWeight: 700, color: "var(--on-muted)" }}>Hızlı Başlangıç</div>
                    <div style={{ display: "flex", gap: 8 }}>
                      {[2, 5].map((qm) => (
                        <button
                          key={qm}
                          className="tactile-btn amber"
                          style={{ flex: 1 }}
                          onClick={async () => {
                            const s = await invoke<DesktopLocalState>("start_focus_session", {
                              focusMinutes: qm,
                              breakMinutes: 0,
                              totalCycles: 1,
                              taskId: focusTaskLink?.id ?? null,
                              taskTitle: focusTaskLink?.title ?? null,
                              preTensionScore: focusTaskLink?.resistanceScore ?? null,
                            });
                            setState(s);
                          }}
                        >
                          {qm} dk Başla
                        </button>
                      ))}
                    </div>

                    <div style={{ fontSize: 11.5, fontWeight: 700, color: "var(--on-muted)" }}>Standart Odak</div>
                    <div style={{ display: "flex", gap: 6 }}>
                      {[15, 25, 45].map((m) => (
                        <button
                          key={m}
                          className={`tactile-btn ${Number(focusMinInput) === m ? "amber" : ""}`}
                          style={{ flex: 1, padding: "6px 0" }}
                          onClick={() => setFocusMinInput(String(m))}
                        >
                          {m} dk
                        </button>
                      ))}
                    </div>

                    <div style={{ display: "flex", gap: 6 }}>
                      <div style={{ flex: 1 }}>
                        <div style={{ fontSize: 11, color: "var(--on-muted)", marginBottom: 3 }}>Odak (dk)</div>
                        <input className="field" type="number" min={1} max={240} value={focusMinInput} onChange={(e) => setFocusMinInput(e.target.value)} />
                      </div>
                      <div style={{ flex: 1 }}>
                        <div style={{ fontSize: 11, color: "var(--on-muted)", marginBottom: 3 }}>Mola (dk)</div>
                        <input className="field" type="number" min={0} max={60} value={breakMinInput} onChange={(e) => setBreakMinInput(e.target.value)} />
                      </div>
                      <div style={{ flex: 1 }}>
                        <div style={{ fontSize: 11, color: "var(--on-muted)", marginBottom: 3 }}>Döngü</div>
                        <input className="field" type="number" min={1} max={12} value={cyclesInput} onChange={(e) => setCyclesInput(e.target.value)} />
                      </div>
                    </div>

                    <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
                      <div style={{ fontSize: 11.5, color: "var(--on-muted)", overflow: "hidden", textOverflow: "ellipsis" }}>
                        Ses: {prefs?.focusPreferences.customSoundLabel || "Yerleşik yumuşak çan"}
                      </div>
                      <button
                        className="tactile-btn"
                        style={{ padding: "5px 8px" }}
                        onClick={async () => {
                          const selected = await openDialog({
                            multiple: false,
                            filters: [{ name: "Ses", extensions: ["mp3", "wav", "ogg", "m4a"] }],
                          });
                          if (typeof selected === "string" && prefs) {
                            const label = selected.split(/[\\/]/).pop() ?? "Özel ses";
                            const updated = await invoke<DesktopLocalState>("update_focus_preferences", {
                              prefs: { ...prefs.focusPreferences, customSoundUri: selected, customSoundLabel: label },
                            });
                            setState(updated);
                          }
                        }}
                      >
                        Ses Seç
                      </button>
                    </div>

                    <button
                      className="tactile-btn amber"
                      style={{ width: "100%" }}
                      onClick={async () => {
                        const fm = Math.max(1, Math.min(240, Number(focusMinInput) || 25));
                        const bm = Math.max(0, Math.min(60, Number(breakMinInput) || 0));
                        const cy = Math.max(1, Math.min(12, Number(cyclesInput) || 1));
                        if (prefs) {
                          await invoke("update_focus_preferences", {
                            prefs: {
                              ...prefs.focusPreferences,
                              defaultFocusMinutes: fm,
                              defaultBreakMinutes: bm,
                              defaultCycles: cy,
                            },
                          });
                        }
                        const s = await invoke<DesktopLocalState>("start_focus_session", {
                          focusMinutes: fm,
                          breakMinutes: bm,
                          totalCycles: cy,
                          taskId: focusTaskLink?.id ?? null,
                          taskTitle: focusTaskLink?.title ?? null,
                          preTensionScore: focusTaskLink?.resistanceScore ?? null,
                        });
                        setState(s);
                      }}
                    >
                      Odağı Başlat ({focusMinInput} dk)
                    </button>
                  </div>
                )}
              </div>
            </div>
          </div>
        </div>
      )}

      {/* PERFORMANCE SCREEN */}
      {screen === "PERFORMANCE" && (
        <PerformancePanel
          state={state}
          tasksById={tasksById}
          period={perfPeriod}
          onSelectPeriod={setPerfPeriod}
          onBack={() => setScreen("HOME")}
        />
      )}

      {/* SETTINGS SCREEN (SADE HESAP VE SENKRONİZASYON) */}
      {screen === "SETTINGS" && prefs && (
        <div className="scroll-body">
          <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
            <span style={{ fontWeight: 800, fontSize: 15 }}>Ayarlar</span>
            <button className="tactile-btn" onClick={() => setScreen("HOME")}>
              Geri
            </button>
          </div>

          <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div style={{ fontWeight: 700, fontSize: 13 }}>Tema</div>
            <div style={{ display: "flex", gap: 8 }}>
              <button
                className={`tactile-btn ${theme === "DARK" ? "amber" : ""}`}
                style={{ flex: 1 }}
                onClick={() => invoke<DesktopLocalState>("set_theme_mode", { mode: "DARK" }).then(setState)}
              >
                Karanlık (AMOLED)
              </button>
              <button
                className={`tactile-btn ${theme === "LIGHT" ? "amber" : ""}`}
                style={{ flex: 1 }}
                onClick={() => invoke<DesktopLocalState>("set_theme_mode", { mode: "LIGHT" }).then(setState)}
              >
                Aydınlık
              </button>
            </div>
          </div>

          <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div style={{ fontWeight: 700, fontSize: 13 }}>Masaüstü Widget & Başlangıç</div>
            <div style={{ display: "flex", gap: 6 }}>
              <button
                className={`tactile-btn ${state?.widgetTasks.visible ? "tasks" : ""}`}
                style={{ flex: 1 }}
                onClick={() =>
                  invoke<DesktopLocalState>("set_widget_options", {
                    label: "widget-tasks",
                    visible: !(state?.widgetTasks.visible ?? false),
                  }).then(setState)
                }
              >
                Görevler Widget
              </button>
              <button
                className={`tactile-btn ${state?.widgetRoutines.visible ? "routines" : ""}`}
                style={{ flex: 1 }}
                onClick={() =>
                  invoke<DesktopLocalState>("set_widget_options", {
                    label: "widget-routines",
                    visible: !(state?.widgetRoutines.visible ?? false),
                  }).then(setState)
                }
              >
                Rutinler Widget
              </button>
            </div>
            <button
              className={`tactile-btn ${autostartOn ? "amber" : ""}`}
              onClick={async () => {
                if (autostartOn) {
                  await disableAutostart();
                  setAutostartOn(false);
                } else {
                  await enableAutostart();
                  setAutostartOn(true);
                }
              }}
            >
              Windows ile Başlat: {autostartOn ? "Açık" : "Kapalı"}
            </button>
          </div>

          {/* SADE HESAP VE SENKRONİZASYON KARTI (YALNIZCA E-POSTA + ŞİFRE) */}
          <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div>
              <div style={{ fontWeight: 700, fontSize: 13 }}>Hesap ve Senkronizasyon</div>
              <div style={{ fontSize: 11, color: "var(--on-muted)", marginTop: 2 }}>
                Verilerin hesabınla cihazlar arasında anlık eşitlenir.
              </div>
            </div>

            {!isSupabaseAuthed ? (
              <>
                <input
                  className="field"
                  placeholder="E-posta"
                  value={sbEmailInput}
                  onChange={(e) => setSbEmailInput(e.target.value)}
                />
                <div style={{ position: "relative" }}>
                  <input
                    className="field"
                    style={{ paddingRight: 34 }}
                    type={showPass ? "text" : "password"}
                    placeholder="Şifre"
                    value={sbPassInput}
                    onChange={(e) => setSbPassInput(e.target.value)}
                  />
                  <button
                    type="button"
                    onClick={() => setShowPass((v) => !v)}
                    style={{
                      position: "absolute",
                      right: 6,
                      top: "50%",
                      transform: "translateY(-50%)",
                      background: "none",
                      border: "none",
                      color: "var(--on-muted)",
                      cursor: "pointer",
                      fontSize: 13,
                    }}
                    title={showPass ? "Şifreyi gizle" : "Şifreyi göster"}
                  >
                    {showPass ? "🙈" : "👁"}
                  </button>
                </div>
                <button
                  className="tactile-btn amber"
                  disabled={syncBusy || !sbEmailInput.trim() || !sbPassInput}
                  onClick={async () => {
                    setSyncBusy(true);
                    try {
                      const msg = await invoke<string>("connect_supabase_and_sync", {
                        email: sbEmailInput,
                        password: sbPassInput,
                      });
                      setSbPassInput("");
                      showIsland(msg, "PROUD", "var(--routines-edge)", 3500);
                    } catch (err) {
                      showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                    } finally {
                      setSyncBusy(false);
                    }
                  }}
                >
                  {syncBusy ? "Giriş yapılıyor..." : "Giriş Yap"}
                </button>
              </>
            ) : (
              <>
                <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
                  <div>
                    <div style={{ fontSize: 12.5, fontWeight: 700 }}>
                      {state?.supabaseConfig.email || "Bağlı hesap"}
                    </div>
                    {(state?.supabaseConfig.lastSyncedAtMillis ?? 0) > 0 && (
                      <div style={{ fontSize: 10.5, color: "var(--on-muted)" }}>
                        Son eşitleme:{" "}
                        {new Date(state!.supabaseConfig.lastSyncedAtMillis).toLocaleTimeString("tr-TR", {
                          hour: "2-digit",
                          minute: "2-digit",
                        })}
                      </div>
                    )}
                  </div>
                  <span
                    style={{
                      fontSize: 10.5,
                      fontWeight: 800,
                      padding: "2px 7px",
                      borderRadius: 6,
                      background: state?.realtimeConnected ? "var(--routines-fill)" : "var(--surface-var)",
                      color: state?.realtimeConnected ? "var(--on-routines)" : "var(--on-muted)",
                      border: `1.5px solid ${state?.realtimeConnected ? "var(--routines-edge)" : "var(--card-border)"}`,
                    }}
                  >
                    {state?.realtimeConnected ? "Canlı Bağlı" : "Çevrimdışı"}
                  </span>
                </div>

                <div style={{ display: "flex", gap: 8 }}>
                  <button
                    className="tactile-btn amber"
                    style={{ flex: 1 }}
                    disabled={syncBusy}
                    onClick={async () => {
                      setSyncBusy(true);
                      try {
                        const msg = await invoke<string>("sync_primary_now");
                        showIsland(msg, "PROUD", "var(--routines-edge)", 3500);
                      } catch (err) {
                        showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                      } finally {
                        setSyncBusy(false);
                      }
                    }}
                  >
                    Şimdi Eşitle
                  </button>
                  <button
                    className="tactile-btn"
                    style={{ flex: 1 }}
                    disabled={syncBusy}
                    onClick={async () => {
                      const s = await invoke<DesktopLocalState>("sign_out_supabase");
                      setState(s);
                      showIsland("Hesaptan çıkış yapıldı.", "CALM", "var(--card-border)", 2500);
                    }}
                  >
                    Çıkış Yap
                  </button>
                </div>
              </>
            )}

            {state?.supabaseConfig?.lastSyncStatus && (
              <div style={{ fontSize: 11, color: "var(--on-muted)" }}>
                {state.supabaseConfig.lastSyncStatus}
              </div>
            )}
          </div>

          <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div style={{ fontWeight: 700, fontSize: 13 }}>Yerel Yedekleme (.json)</div>
            <div style={{ display: "flex", gap: 8 }}>
              <button
                className="tactile-btn"
                style={{ flex: 1 }}
                onClick={async () => {
                  const path = await saveDialog({
                    defaultPath: `kokina-backup-${today}.json`,
                    filters: [{ name: "JSON", extensions: ["json"] }],
                  });
                  if (path) {
                    const msg = await invoke<string>("export_backup_json", { filePath: path });
                    showIsland(msg, "PROUD", "var(--routines-edge)", 3000);
                  }
                }}
              >
                Dışa Aktar
              </button>
              <button
                className="tactile-btn"
                style={{ flex: 1 }}
                onClick={async () => {
                  const path = await openDialog({
                    multiple: false,
                    filters: [{ name: "JSON", extensions: ["json"] }],
                  });
                  if (typeof path === "string") {
                    const msg = await invoke<string>("import_backup_json", { filePath: path });
                    showIsland(msg, "PROUD", "var(--routines-edge)", 3000);
                  }
                }}
              >
                İçe Aktar
              </button>
            </div>
          </div>

          <button
            className="tactile-btn"
            disabled={syncBusy}
            onClick={async () => {
              setSyncBusy(true);
              try {
                const msg = await invoke<string>("check_updates_now", { force: true });
                showIsland(msg, "CALM", "var(--amber-edge)", 3500);
              } catch (err) {
                showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500);
              } finally {
                setSyncBusy(false);
              }
            }}
          >
            Güncellemeleri Kontrol Et
          </button>

          <div style={{ fontSize: 11, color: "var(--on-muted)", textAlign: "center" }}>
            Kokina Windows v0.9.1 • Offline-first
          </div>
        </div>
      )}

      {/* AMBER FAB (ODAK SEKMESİNDE AKICI ÖLÇEKLE GİZLENİR) */}
      {screen === "HOME" && fabScale > 0.04 && (
        <button
          className="tactile-btn amber"
          style={{
            position: "fixed",
            right: 16,
            bottom: 16,
            width: 46,
            height: 46,
            borderRadius: 14,
            fontSize: 22,
            padding: 0,
            transform: `scale(${fabScale})`,
            opacity: fabScale,
            transition: dragOffset === 0 ? "transform 220ms ease, opacity 220ms ease" : "none",
          }}
          onClick={() => setEditorTask("NEW")}
        >
          +
        </button>
      )}

      {/* BLIND DIFFICULTY MODAL */}
      {blindEval && (
        <div className="modal-backdrop">
          <div
            className="tactile-card"
            style={{
              width: "100%",
              borderColor: "var(--amber-edge)",
              boxShadow: "0 3.5px 0 var(--amber-edge)",
              display: "flex",
              flexDirection: "column",
              gap: 12,
              textAlign: "center",
            }}
          >
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
              <span style={{ fontWeight: 800, fontSize: 14 }}>Aslında ne kadar zordu?</span>
              {blindEval.queuePos && blindEval.queueTotal && (
                <span
                  style={{
                    background: "var(--amber-fill)",
                    color: "var(--on-amber)",
                    borderRadius: 7,
                    padding: "2px 7px",
                    fontSize: 11,
                    fontWeight: 800,
                  }}
                >
                  {blindEval.queuePos} / {blindEval.queueTotal}
                </span>
              )}
            </div>
            <div style={{ fontSize: 13, fontWeight: 600, color: "var(--on-muted)" }}>
              {blindEval.task.title}
            </div>
            <div style={{ display: "grid", gridTemplateColumns: "repeat(5, 1fr)", gap: 6 }}>
              {[1, 2, 3, 4, 5, 6, 7, 8, 9, 10].map((n) => (
                <button
                  key={n}
                  className={`tactile-btn ${blindScore === n ? "amber" : ""}`}
                  style={{ padding: "8px 0" }}
                  onClick={() => setBlindScore(n)}
                >
                  {n}
                </button>
              ))}
            </div>
            <div style={{ display: "flex", gap: 8 }}>
              <button
                className="tactile-btn"
                style={{ flex: 1 }}
                onClick={() => {
                  if (blindEval.pendingItem) setSuppressQueue(true);
                  setBlindEval(null);
                }}
              >
                {blindEval.pendingItem ? "Sonra" : "Vazgeç"}
              </button>
              <button className="tactile-btn amber" style={{ flex: 1 }} onClick={confirmBlindEval}>
                Onayla
              </button>
            </div>
          </div>
        </div>
      )}

      {/* SKIP MODAL */}
      {skipTaskTarget && (
        <div className="modal-backdrop">
          <div className="tactile-card" style={{ width: "100%", display: "flex", flexDirection: "column", gap: 8 }}>
            <div style={{ fontWeight: 800, fontSize: 14 }}>Bugün Pas: {skipTaskTarget.title}</div>
            {(Object.keys(SKIP_REASON_LABELS) as SkipReason[]).map((reason) => (
              <button
                key={reason}
                className="tactile-btn"
                onClick={async () => {
                  const s = await invoke<DesktopLocalState>("skip_task", {
                    taskId: skipTaskTarget.id,
                    reason,
                  });
                  setState(s);
                  setSkipTaskTarget(null);
                  showIsland("Pas kaydedildi", "EMPATHETIC", "var(--card-border)", 4500, !isOffDay);
                }}
              >
                {SKIP_REASON_LABELS[reason]}
              </button>
            ))}
            <button className="tactile-btn" onClick={() => setSkipTaskTarget(null)}>
              Vazgeç
            </button>
          </div>
        </div>
      )}

      {/* TASK EDITOR MODAL */}
      {editorTask && state && (
        <TaskEditorModal
          editingTask={editorTask === "NEW" ? null : editorTask}
          defaultType={activeTabIdx === 1 ? "DAILY_ROUTINE" : "ONE_TIME"}
          state={state}
          onClose={() => setEditorTask(null)}
          onSaved={(s) => {
            setState(s);
            setEditorTask(null);
          }}
        />
      )}
    </div>
  );
};

const TaskListSection: React.FC<{
  isOffDay: boolean;
  weeklyFocusTask: TaskDto | null;
  pendingTasks: TaskDto[];
  handledTasks: TaskDto[];
  latestTodayLogByTask: Map<number, any>;
  spinTrigger: number;
  onStart: (t: TaskDto) => void;
  onTick: (t: TaskDto) => void;
  onSkip: (t: TaskDto) => void;
  onEdit: (t: TaskDto) => void;
}> = ({
  isOffDay,
  weeklyFocusTask,
  pendingTasks,
  handledTasks,
  latestTodayLogByTask,
  spinTrigger,
  onStart,
  onTick,
  onSkip,
  onEdit,
}) => (
  <>
    {isOffDay && (
      <div
        className="tactile-card"
        style={{
          background: "var(--offday-fill)",
          borderColor: "var(--offday-edge)",
          boxShadow: "0 3.5px 0 var(--offday-edge)",
          color: "var(--on-offday)",
          display: "flex",
          alignItems: "center",
          gap: 8,
          fontSize: 12,
          fontWeight: 600,
        }}
      >
        <SleepZzzIcon size={16} color="#FFFFFF" />
        <span>Düşük enerji modu açık • Yalnızca hafif Off-Day adımları gösteriliyor.</span>
      </div>
    )}

    {weeklyFocusTask && (
      <div
        className="tactile-card"
        style={{
          borderColor: "var(--amber-edge)",
          boxShadow: "0 3.5px 0 var(--amber-edge)",
        }}
      >
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginBottom: 4 }}>
          <span style={{ fontSize: 11, fontWeight: 800, color: "var(--amber-fill)" }}>HAFTANIN ODAĞI</span>
          <ResistanceRing score={weeklyFocusTask.resistanceScore} size={30} />
        </div>
        <div
          style={{ fontWeight: 800, fontSize: 14, marginBottom: 4, cursor: "pointer" }}
          onClick={() => onEdit(weeklyFocusTask)}
        >
          {weeklyFocusTask.title}
        </div>
        {weeklyFocusTask.smallestFirstStep && (
          <div style={{ fontSize: 12, color: "var(--on-muted)", marginBottom: 8 }}>
            {weeklyFocusTask.smallestFirstStep}
          </div>
        )}
        {!latestTodayLogByTask.has(weeklyFocusTask.id) && (
          <div style={{ display: "flex", gap: 6 }}>
            <button className="tactile-btn amber" style={{ flex: 1 }} onClick={() => onStart(weeklyFocusTask)}>
              Başla
            </button>
            <button className="tactile-btn" style={{ flex: 1 }} onClick={() => onTick(weeklyFocusTask)}>
              Tik
            </button>
            <button className="tactile-btn" onClick={() => onSkip(weeklyFocusTask)}>
              Pas
            </button>
          </div>
        )}
      </div>
    )}

    {pendingTasks.length === 0 && !weeklyFocusTask ? (
      <div className="tactile-card" style={{ textAlign: "center", padding: "20px 14px" }}>
        <KokinaMascot
          mood={handledTasks.length > 0 ? "PROUD" : isOffDay ? "SLEEPY" : "CALM"}
          size={58}
          spinTrigger={spinTrigger}
        />
        <div style={{ fontSize: 12.5, color: "var(--on-muted)", marginTop: 8 }}>
          {handledTasks.length > 0
            ? "Bugünkü liste tamam, zihnin rahat."
            : isOffDay
            ? "Off-Day için işaretli adım yok."
            : "Bugün için sakin bir alan; + ile yeni adım ekle."}
        </div>
      </div>
    ) : (
      pendingTasks.map((task) => (
        <div key={task.id} className="tactile-card">
          <div style={{ display: "flex", justifyContent: "space-between", gap: 8, marginBottom: 8 }}>
            <div style={{ flex: 1, cursor: "pointer" }} onClick={() => onEdit(task)}>
              <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                <span style={{ fontWeight: 700, fontSize: 13.5 }}>{task.title}</span>
                {task.isOffDayTask && (
                  <span
                    style={{
                      display: "inline-flex",
                      padding: "2px 4px",
                      borderRadius: 5,
                      background: "var(--offday-fill)",
                      border: "1px solid var(--offday-edge)",
                    }}
                  >
                    <SleepZzzIcon size={11} color="#FFFFFF" />
                  </span>
                )}
              </div>
              {task.smallestFirstStep && (
                <div style={{ fontSize: 11.5, color: "var(--on-muted)", marginTop: 3 }}>
                  {task.smallestFirstStep}
                </div>
              )}
            </div>
            <div style={{ display: "flex", flexDirection: "column", alignItems: "center", gap: 4 }}>
              <ResistanceRing score={task.resistanceScore} size={32} />
              <button
                onClick={() => onSkip(task)}
                style={{
                  background: "none",
                  border: "none",
                  color: "var(--on-muted)",
                  fontSize: 11,
                  fontWeight: 700,
                  cursor: "pointer",
                }}
              >
                Pas
              </button>
            </div>
          </div>
          <div style={{ display: "flex", gap: 8 }}>
            <button
              className={`tactile-btn ${task.type === "ONE_TIME" ? "tasks" : "routines"}`}
              style={{ flex: 1 }}
              onClick={() => onStart(task)}
            >
              Başla
            </button>
            <button className="tactile-btn" style={{ flex: 1 }} onClick={() => onTick(task)}>
              Tik
            </button>
          </div>
        </div>
      ))
    )}

    {handledTasks.length > 0 && (
      <>
        <div style={{ fontSize: 11.5, fontWeight: 700, color: "var(--on-muted)", marginTop: 4 }}>
          Bugün Kaydedilenler
        </div>
        {handledTasks.map((task) => {
          const log = latestTodayLogByTask.get(task.id);
          return (
            <div
              key={`h-${task.id}`}
              style={{
                padding: "8px 10px",
                borderRadius: 10,
                background: "var(--surface-var)",
                opacity: 0.72,
              }}
            >
              <div style={{ fontSize: 12.5, fontWeight: 600 }}>{task.title}</div>
              <div style={{ fontSize: 11, color: "var(--on-muted)" }}>
                {log?.status === "COMPLETED"
                  ? `Tamamlandı • Önce ${log.preTensionScore ?? task.resistanceScore} → Sonra ${log.postDifficultyScore ?? "-"}`
                  : `Bugün pas • ${log?.skipReason ? SKIP_REASON_LABELS[log.skipReason as SkipReason] : ""}`}
              </div>
            </div>
          );
        })}
      </>
    )}
  </>
);

const TaskEditorModal: React.FC<{
  editingTask: TaskDto | null;
  defaultType: TaskType;
  state: DesktopLocalState;
  onClose: () => void;
  onSaved: (s: DesktopLocalState) => void;
}> = ({ editingTask, defaultType, state, onClose, onSaved }) => {
  const [title, setTitle] = useState(editingTask?.title ?? "");
  const [taskType, setTaskType] = useState<TaskType>(editingTask?.type ?? defaultType);
  const [resistance, setResistance] = useState(editingTask?.resistanceScore ?? 5);
  const [firstStep, setFirstStep] = useState(editingTask?.smallestFirstStep ?? "");
  const [isOffDayTask, setIsOffDayTask] = useState(editingTask?.isOffDayTask ?? false);
  const [isWeeklyFocus, setIsWeeklyFocus] = useState(editingTask?.isWeeklyFocus ?? false);

  const existingMode: HabitTrackingMode = editingTask
    ? state.payload.preferences.routineTrackingModes[String(editingTask.id)] ?? "AUTO"
    : "AUTO";
  const existingRem: RoutineReminderConfig = editingTask
    ? state.payload.preferences.routineReminders[String(editingTask.id)] ?? {
        enabled: false,
        hour: 19,
        minute: 0,
        followUpOffsetHours: 2,
      }
    : { enabled: false, hour: 19, minute: 0, followUpOffsetHours: 2 };

  const [trackingMode, setTrackingMode] = useState<HabitTrackingMode>(existingMode);
  const [remEnabled, setRemEnabled] = useState(existingRem.enabled);
  const [remTime, setRemTime] = useState(
    `${String(existingRem.hour).padStart(2, "0")}:${String(existingRem.minute).padStart(2, "0")}`
  );
  const [followUpHours, setFollowUpHours] = useState(existingRem.followUpOffsetHours);

  const grad =
    editingTask && taskType === "DAILY_ROUTINE"
      ? evaluateHabitStatus(state.payload.taskLogs, editingTask.id, editingTask.resistanceScore)
      : null;

  return (
    <div className="modal-backdrop">
      <div
        className="tactile-card"
        style={{
          width: "100%",
          maxHeight: "92%",
          overflowY: "auto",
          display: "flex",
          flexDirection: "column",
          gap: 10,
        }}
      >
        <div style={{ fontWeight: 800, fontSize: 14 }}>
          {editingTask ? "Görevi Düzenle" : "Yeni Görev / Rutin"}
        </div>

        <input className="field" placeholder="Görev başlığı" value={title} onChange={(e) => setTitle(e.target.value)} />

        <div style={{ display: "flex", gap: 6 }}>
          <button className={`tactile-btn ${taskType === "ONE_TIME" ? "tasks" : ""}`} style={{ flex: 1 }} onClick={() => setTaskType("ONE_TIME")}>
            Tek Seferlik
          </button>
          <button className={`tactile-btn ${taskType === "DAILY_ROUTINE" ? "routines" : ""}`} style={{ flex: 1 }} onClick={() => setTaskType("DAILY_ROUTINE")}>
            Günlük Rutin
          </button>
        </div>

        <div>
          <div style={{ fontSize: 11.5, color: "var(--on-muted)", marginBottom: 4 }}>Başlangıç direnci: {resistance}/10</div>
          <div style={{ display: "grid", gridTemplateColumns: "repeat(5, 1fr)", gap: 4 }}>
            {[1, 2, 3, 4, 5, 6, 7, 8, 9, 10].map((n) => (
              <button key={n} className={`tactile-btn ${resistance === n ? "amber" : ""}`} style={{ padding: "5px 0" }} onClick={() => setResistance(n)}>
                {n}
              </button>
            ))}
          </div>
        </div>

        <input
          className="field"
          placeholder="En küçük ilk adım (opsiyonel)"
          value={firstStep}
          onChange={(e) => setFirstStep(e.target.value)}
        />

        <label style={{ display: "flex", justifyContent: "space-between", fontSize: 12.5 }}>
          <span>Off-Day Görevi</span>
          <input type="checkbox" checked={isOffDayTask} onChange={(e) => setIsOffDayTask(e.target.checked)} />
        </label>
        <label style={{ display: "flex", justifyContent: "space-between", fontSize: 12.5 }}>
          <span>Haftanın Odağı</span>
          <input type="checkbox" checked={isWeeklyFocus} onChange={(e) => setIsWeeklyFocus(e.target.checked)} />
        </label>

        {taskType === "DAILY_ROUTINE" && (
          <>
            <div style={{ borderTop: "1px solid var(--card-border)", paddingTop: 8 }}>
              <div style={{ fontSize: 12, fontWeight: 700, marginBottom: 4 }}>Zorluk Takibi</div>
              {grad && (
                <div style={{ fontSize: 11, color: "var(--on-muted)", marginBottom: 6 }}>
                  Alışma takibi: {grad.completedDays}/14 gün • Son 7 ort:{" "}
                  {grad.recent7Avg !== null ? grad.recent7Avg.toFixed(1) : "–"}
                  {grad.isAutoGraduated ? " • Alışkanlık oturdu" : ""}
                </div>
              )}
              <div style={{ display: "flex", gap: 4 }}>
                {(["AUTO", "ALWAYS_ASK", "OFF"] as HabitTrackingMode[]).map((m) => (
                  <button
                    key={m}
                    className={`tactile-btn ${trackingMode === m ? "routines" : ""}`}
                    style={{ flex: 1, fontSize: 10.5, padding: "5px 2px" }}
                    onClick={() => setTrackingMode(m)}
                  >
                    {m === "AUTO" ? "Otomatik" : m === "ALWAYS_ASK" ? "Her zaman" : "Kapalı"}
                  </button>
                ))}
              </div>
            </div>

            <div style={{ borderTop: "1px solid var(--card-border)", paddingTop: 8, display: "flex", flexDirection: "column", gap: 6 }}>
              <label style={{ display: "flex", justifyContent: "space-between", fontSize: 12.5, fontWeight: 700 }}>
                <span>Hatırlatıcı (2 Aşamalı)</span>
                <input type="checkbox" checked={remEnabled} onChange={(e) => setRemEnabled(e.target.checked)} />
              </label>
              {remEnabled && (
                <>
                  <input className="field" type="time" value={remTime} onChange={(e) => setRemTime(e.target.value)} />
                  <div style={{ display: "flex", gap: 4, flexWrap: "wrap" }}>
                    {[0, 1, 2, 3, 4].map((h) => (
                      <button
                        key={h}
                        className={`tactile-btn ${followUpHours === h ? "routines" : ""}`}
                        style={{ padding: "4px 7px", fontSize: 11 }}
                        onClick={() => setFollowUpHours(h)}
                      >
                        {h === 0 ? "Kapalı" : `+${h}s`}
                      </button>
                    ))}
                  </div>
                </>
              )}
            </div>
          </>
        )}

        <div style={{ display: "flex", gap: 6, marginTop: 4 }}>
          {editingTask && (
            <button
              className="tactile-btn"
              onClick={async () => {
                const s = await invoke<DesktopLocalState>("archive_task", { taskId: editingTask.id });
                onSaved(s);
              }}
            >
              Arşivle
            </button>
          )}
          <button className="tactile-btn" style={{ flex: 1 }} onClick={onClose}>
            Vazgeç
          </button>
          <button
            className="tactile-btn amber"
            style={{ flex: 1 }}
            disabled={!title.trim()}
            onClick={async () => {
              const [hh, mm] = remTime.split(":").map((v) => Number(v) || 0);
              const s = await invoke<DesktopLocalState>("save_task", {
                input: {
                  editingTaskId: editingTask?.id ?? null,
                  title,
                  taskType,
                  resistanceScore: resistance,
                  smallestFirstStep: firstStep || null,
                  isOffDayTask,
                  isWeeklyFocus,
                  trackingMode,
                  reminderConfig: {
                    enabled: remEnabled,
                    hour: hh,
                    minute: mm,
                    followUpOffsetHours: followUpHours,
                  },
                },
              });
              onSaved(s);
            }}
          >
            Kaydet
          </button>
        </div>
      </div>
    </div>
  );
};

const PerformancePanel: React.FC<{
  state: DesktopLocalState | null;
  tasksById: Map<number, TaskDto>;
  period: PerfPeriod;
  onSelectPeriod: (p: PerfPeriod) => void;
  onBack: () => void;
}> = ({ state, tasksById, period, onSelectPeriod, onBack }) => {
  const prefs = state?.payload.preferences;
  const logs = state?.payload.taskLogs ?? [];
  const daysBack = period === "WEEKLY" ? 6 : period === "MONTHLY" ? 29 : 364;
  const target =
    period === "WEEKLY"
      ? prefs?.weeklyScoreTarget ?? 850
      : period === "MONTHLY"
      ? prefs?.monthlyScoreTarget ?? 3500
      : prefs?.yearlyScoreTarget ?? 40000;

  const startDate = new Date();
  startDate.setDate(startDate.getDate() - daysBack);
  const startKey = `${startDate.getFullYear()}-${String(startDate.getMonth() + 1).padStart(2, "0")}-${String(
    startDate.getDate()
  ).padStart(2, "0")}`;

  const inRange = logs.filter((l) => l.status === "COMPLETED" && l.dateKey >= startKey);
  const totalScore = inRange.reduce((acc, l) => acc + scoreForLog(l, tasksById), 0);
  const pct = Math.min(100, Math.round((totalScore / Math.max(1, target)) * 100));

  const last7 = Array.from({ length: 7 }, (_, i) => {
    const d = new Date();
    d.setDate(d.getDate() - (6 - i));
    const key = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
    const score = logs
      .filter((l) => l.status === "COMPLETED" && l.dateKey === key)
      .reduce((acc, l) => acc + scoreForLog(l, tasksById), 0);
    return { label: key.slice(8), score };
  });
  const dailyTarget = prefs?.dailyScoreTarget ?? 150;
  const maxBar = Math.max(dailyTarget, ...last7.map((d) => d.score), 1);

  return (
    <div className="scroll-body">
      <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
        <span style={{ fontWeight: 800, fontSize: 15 }}>Performans</span>
        <button className="tactile-btn" onClick={onBack}>
          Geri
        </button>
      </div>

      <div style={{ display: "flex", gap: 6 }}>
        {(["WEEKLY", "MONTHLY", "YEARLY"] as PerfPeriod[]).map((p) => (
          <button
            key={p}
            className={`tactile-btn ${period === p ? "amber" : ""}`}
            style={{ flex: 1 }}
            onClick={() => onSelectPeriod(p)}
          >
            {p === "WEEKLY" ? "Haftalık" : p === "MONTHLY" ? "Aylık" : "Yıllık"}
          </button>
        ))}
      </div>

      <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 8 }}>
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
          <div>
            <div style={{ fontSize: 24, fontWeight: 900, color: "var(--amber-fill)" }}>{totalScore} p</div>
            <div style={{ fontSize: 11.5, color: "var(--on-muted)" }}>
              Hedef: {target} • {inRange.length} tamamlama (%{pct})
            </div>
          </div>
          <KokinaMascot mood={pct >= 100 ? "PROUD" : "CALM"} size={40} />
        </div>
        <div style={{ height: 8, borderRadius: 6, background: "var(--surface-var)", overflow: "hidden" }}>
          <div style={{ width: `${pct}%`, height: "100%", background: "var(--amber-fill)" }} />
        </div>
      </div>

      <div className="tactile-card">
        <div style={{ fontSize: 12, fontWeight: 700, marginBottom: 8 }}>Son 7 Gün (Günlük Hedef: {dailyTarget})</div>
        <div style={{ display: "flex", alignItems: "flex-end", gap: 6, height: 110 }}>
          {last7.map((d) => (
            <div key={d.label} style={{ flex: 1, display: "flex", flexDirection: "column", alignItems: "center", gap: 4 }}>
              <div style={{ fontSize: 10, color: "var(--on-muted)" }}>{d.score || ""}</div>
              <div
                style={{
                  width: "100%",
                  height: `${Math.max(6, Math.round((d.score / maxBar) * 76))}px`,
                  borderRadius: 6,
                  background: d.score >= dailyTarget ? "var(--routines-fill)" : "var(--amber-fill)",
                }}
              />
              <div style={{ fontSize: 10.5, fontWeight: 700 }}>{d.label}</div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};
