import React, { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { open as openDialog, save as saveDialog } from "@tauri-apps/plugin-dialog";
import { isEnabled as isAutostartEnabled } from "@tauri-apps/plugin-autostart";
import { KokinaMascot, MiniPartnerKokina } from "./KokinaMascot";
import {
  IconBell,
  IconBolt,
  IconCheck,
  IconChevronRight,
  IconClose,
  IconEye,
  IconEyeOff,
  IconPin,
  IconPlay,
  IconPlus,
  IconSettings,
  IconSleepZz,
  IconSync,
} from "./icons/KokinaIcons";
import {
  type ActionFeedbackResponse,
  type ActiveFocusSession,
  type AuthSignUpResponse,
  type DesktopLocalState,
  type HabitTrackingMode,
  type KokinaMood,
  type PendingEvaluationItem,
  type ResolvedFriend,
  type ResolvedSharedItem,
  type RoutineReminderConfig,
  type SkipReason,
  type TaskDto,
  type TaskType,
  DEFAULT_SHARED_ITEM_SCORE,
  SKIP_REASON_LABELS,
  dailyScoreForSharedCompletions,
  effectiveProfileStatsForDate,
  evaluateHabitStatus,
  formatFriendCode,
  isFocusActiveAt,
  isNewerVersion,
  isWinterMonth,
  normalizeFriendCode,
  playSoftBell,
  resolveFriendsByStatus,
  resolveKokinaMood,
  resolveSharedItems,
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
  const [activeTabIdx, setActiveTabIdx] = useState<number>(0); // 0: Görevler, 1: Rutinler, 2: Odak, 3: Arkadaşlar
  const [popoverVisible, setPopoverVisible] = useState<boolean>(() => !document.hidden);
  const [currentHour, setCurrentHour] = useState<number>(() => new Date().getHours());

  // GPU kompozitör tabanlı sıfır re-render sekme kaydırma referansları
  const pagerViewportRef = useRef<HTMLDivElement | null>(null);
  const pagerTrackRef = useRef<HTMLDivElement | null>(null);
  const pageRefs = useRef<(HTMLDivElement | null)[]>([null, null, null, null]);
  const tabPillRef = useRef<HTMLDivElement | null>(null);
  const tabBtnRefs = useRef<(HTMLButtonElement | null)[]>([null, null, null, null]);
  const fabRef = useRef<HTMLButtonElement | null>(null);
  const mascotSwipeRef = useRef<number>(0);
  const mascotWakeRef = useRef<(() => void) | null>(null);
  const pagerStateRef = useRef<{
    phase: "idle" | "dragging" | "snapping" | "cooldown";
    currentPos: number;
    targetTab: number;
    vel: number;
    wheelAccum: number;
    cooldownUntil: number;
    cooldownDir: number;
    wheelEndTimer: number | null;
    pointerStart: { x: number; y: number; locked: "h" | "v" | null } | null;
    rafId: number;
    lastFrameMs: number;
  }>({
    phase: "idle",
    currentPos: 0,
    targetTab: 0,
    vel: 0,
    wheelAccum: 0,
    cooldownUntil: 0,
    cooldownDir: 0,
    wheelEndTimer: null,
    pointerStart: null,
    rafId: 0,
    lastFrameMs: 0,
  });

  const [spinTrigger, setSpinTrigger] = useState(0);
  const [snowShedTrigger, setSnowShedTrigger] = useState(0);
  const [cheer, setCheer] = useState(false);

  const [island, setIsland] = useState<{ text: string; mood: KokinaMood; border: string; showOffDay?: boolean } | null>(null);
  const islandTimerRef = useRef<number | null>(null);

  const [blindEval, setBlindEval] = useState<BlindEvalState | null>(null);
  const [blindScore, setBlindScore] = useState(5);
  const [queueSessionTotal, setQueueSessionTotal] = useState(0);
  const [suppressQueue, setSuppressQueue] = useState(false);

  const [skipTaskTarget, setSkipTaskTarget] = useState<TaskDto | null>(null);
  const [deleteSharedTarget, setDeleteSharedTarget] = useState<ResolvedSharedItem | null>(null);
  const [editorTask, setEditorTask] = useState<TaskDto | "NEW" | null>(null);
  const [editorShared, setEditorShared] = useState<ResolvedSharedItem | null>(null);
  const [contextMenu, setContextMenu] = useState<
    | { x: number; y: number; kind: "personal"; task: TaskDto }
    | { x: number; y: number; kind: "shared"; shared: ResolvedSharedItem }
    | null
  >(null);

  // Focus tab state
  const [focusTaskLink, setFocusTaskLink] = useState<TaskDto | null>(null);
  const [focusMinInput, setFocusMinInput] = useState("25");
  const [breakMinInput, setBreakMinInput] = useState("5");
  const [cyclesInput, setCyclesInput] = useState("1");
  const [nowMs, setNowMs] = useState(() => Date.now());
  const audioRef = useRef<HTMLAudioElement | null>(null);

  // Performance & Settings local form states
  const [perfPeriod, setPerfPeriod] = useState<PerfPeriod>("WEEKLY");
  const [authTab, setAuthTab] = useState<"SIGN_IN" | "SIGN_UP">("SIGN_IN");
  const [sbDisplayName, setSbDisplayName] = useState("");
  const [sbEmailInput, setSbEmailInput] = useState("");
  const [sbPassInput, setSbPassInput] = useState("");
  const [otpPendingEmail, setOtpPendingEmail] = useState<string | null>(null);
  const [otpCodeInput, setOtpCodeInput] = useState("");
  const [otpCountdownSec, setOtpCountdownSec] = useState(0);
  const [recoveryPromptOpen, setRecoveryPromptOpen] = useState(false);
  const [recoveryPendingEmail, setRecoveryPendingEmail] = useState<string | null>(null);
  const [recoveryCodeInput, setRecoveryCodeInput] = useState("");
  const [recoveryNewPassInput, setRecoveryNewPassInput] = useState("");
  const [recoveryCountdownSec, setRecoveryCountdownSec] = useState(0);
  const [showRecoveryPass, setShowRecoveryPass] = useState(false);
  const [friendCodeInput, setFriendCodeInput] = useState("");
  const [showPass, setShowPass] = useState(false);
  const [syncBusy, setSyncBusy] = useState(false);
  const [autostartOn, setAutostartOn] = useState(false);

  useEffect(() => {
    if (otpCountdownSec <= 0) return;
    const t = window.setTimeout(() => setOtpCountdownSec((s) => Math.max(0, s - 1)), 1000);
    return () => window.clearTimeout(t);
  }, [otpCountdownSec]);

  useEffect(() => {
    if (recoveryCountdownSec <= 0) return;
    const t = window.setTimeout(() => setRecoveryCountdownSec((s) => Math.max(0, s - 1)), 1000);
    return () => window.clearTimeout(t);
  }, [recoveryCountdownSec]);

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
      isAutostartEnabled().then(setAutostartOn).catch(() => {});
    });
    const unlistenHide = listen("kokina-popover-hiding", () => {
      setSpinTrigger((n) => n + 1);
      setSuppressQueue(false);
      setContextMenu(null);
    });
    const unlistenVisibility = listen<boolean>("kokina-popover-visibility", (e) => {
      setPopoverVisible(Boolean(e.payload) && !document.hidden);
      if (e.payload) {
        setNowMs(Date.now());
        setCurrentHour(new Date().getHours());
      }
    });
    const onDocVis = () => {
      const visible = !document.hidden;
      setPopoverVisible(visible);
      if (visible) {
        setNowMs(Date.now());
        setCurrentHour(new Date().getHours());
      }
    };
    document.addEventListener("visibilitychange", onDocVis);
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
      document.removeEventListener("visibilitychange", onDocVis);
      unlistenState.then((f) => f());
      unlistenHide.then((f) => f());
      unlistenVisibility.then((f) => f());
      unlistenFocusDone.then((f) => f());
    };
  }, []);

  useEffect(() => {
    if (!popoverVisible) return;
    const syncClock = () => {
      const now = Date.now();
      setNowMs(now);
      setCurrentHour(new Date(now).getHours());
    };
    syncClock();
    const active = state?.activeFocusSession;
    const fastFocus = Boolean(active && !active.isPaused && !active.completedTriggered);
    const id = window.setInterval(syncClock, fastFocus ? 1000 : 60_000);
    return () => window.clearInterval(id);
  }, [popoverVisible, state?.activeFocusSession]);

  useEffect(() => {
    if (!contextMenu) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") setContextMenu(null);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [contextMenu]);

  // Uzaktan senkron/Realtime ile görev başka cihazda puanlandığında veya pas geçildiğinde açık modalı anında kapat
  useEffect(() => {
    if (!state || !blindEval) return;
    const task = state.payload.tasks.find((t) => t.id === blindEval.task.id && !t.isArchived);
    if (!task) {
      setBlindEval(null);
      return;
    }
    const targetDate = blindEval.pendingItem?.dateKey || todayDateKey();
    const matchingLog = [...state.payload.taskLogs]
      .reverse()
      .find((l) => l.taskId === blindEval.task.id && l.dateKey === targetDate);
    if (
      matchingLog &&
      (matchingLog.status === "SKIPPED" ||
        (matchingLog.status === "COMPLETED" && matchingLog.postDifficultyScore != null))
    ) {
      setBlindEval(null);
    }
  }, [state, blindEval]);

  // Widget FIFO değerlendirme kuyruğu
  useEffect(() => {
    if (!state || blindEval || suppressQueue) return;
    const queue = state.payload.pendingEvaluations;
    if (queue.length === 0) {
      setQueueSessionTotal(0);
      return;
    }
    const head = queue.find((item) => {
      const task = state.payload.tasks.find((t) => t.id === item.taskId && !t.isArchived);
      if (!task) return false;
      const targetDate = item.dateKey || todayDateKey();
      const matchingLog = [...state.payload.taskLogs]
        .reverse()
        .find((l) => l.taskId === item.taskId && l.dateKey === targetDate);
      if (
        matchingLog &&
        (matchingLog.status === "SKIPPED" ||
          (matchingLog.status === "COMPLETED" && matchingLog.postDifficultyScore != null))
      ) {
        return false;
      }
      return true;
    });
    if (!head) {
      setQueueSessionTotal(0);
      return;
    }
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

  const isSupabaseAuthed = Boolean(state?.supabaseConfig?.userId && (state?.supabaseConfig?.accessToken || state?.supabaseConfig?.refreshToken));
  const myUserId = state?.supabaseConfig?.userId ?? "";

  const todayScore = useMemo(() => {
    const personal = todayLogs.reduce((acc, l) => acc + scoreForLog(l, tasksById), 0);
    const shared = isSupabaseAuthed ? dailyScoreForSharedCompletions(state?.social, myUserId, today) : 0;
    return personal + shared;
  }, [todayLogs, tasksById, isSupabaseAuthed, state?.social, myUserId, today]);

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
  const isLocalFocusActive = Boolean(
    activeFocus &&
      activeFocus.phase === "FOCUS" &&
      !activeFocus.isPaused &&
      !activeFocus.completedTriggered &&
      activeFocus.endTimeMillis > nowMs
  );
  const focusRemainingSec = activeFocus
    ? activeFocus.isPaused
      ? activeFocus.pausedRemainingSeconds
      : Math.max(0, Math.floor((activeFocus.endTimeMillis - nowMs) / 1000))
    : 0;
  const fmtSec = (sec: number) => `${String(Math.floor(sec / 60)).padStart(2, "0")}:${String(sec % 60).padStart(2, "0")}`;

  const currentVersion = state?.appVersion ?? "";
  const updateTag = state?.updateCache?.latestReleaseTag ?? "";
  const updateUrl = state?.updateCache?.latestReleaseUrl ?? "";
  const hasUpdate = Boolean(currentVersion) && isNewerVersion(updateTag, currentVersion) && Boolean(updateUrl);
  const winterSnowEnabled = state?.winterSnowEnabled ?? isWinterMonth();

  const themePalette = useMemo(
    () => ({
      tasksFill: isDark ? "#2EA8F2" : "#1D8FE1",
      tasksEdge: isDark ? "#1A78B5" : "#1269A8",
      tasksOn: isDark ? "#041C2C" : "#FFFFFF",
      routFill: isDark ? "#2EB872" : "#1FA363",
      routEdge: isDark ? "#1D824E" : "#147546",
      routOn: isDark ? "#042112" : "#FFFFFF",
      amberFill: isDark ? "#F5A623" : "#D98A0F",
      amberEdge: isDark ? "#B8760B" : "#A36304",
      amberOn: isDark ? "#241600" : "#FFFFFF",
      friendsFill: isDark ? "#EC7B7B" : "#E57373",
      friendsEdge: isDark ? "#B85252" : "#BA4E4E",
      friendsOn: isDark ? "#2B0A0A" : "#FFFFFF",
    }),
    [isDark]
  );

  const applyPagerDom = useCallback(
    (pos: number) => {
      const clampedPos = Math.max(0, Math.min(3, pos));
      const {
        tasksFill,
        tasksEdge,
        tasksOn,
        routFill,
        routEdge,
        routOn,
        amberFill,
        amberEdge,
        amberOn,
        friendsFill,
        friendsEdge,
        friendsOn,
      } = themePalette;

      const pillFill =
        clampedPos <= 1
          ? lerpHex(tasksFill, routFill, clampedPos)
          : clampedPos <= 2
          ? lerpHex(routFill, amberFill, clampedPos - 1)
          : lerpHex(amberFill, friendsFill, clampedPos - 2);
      const pillEdge =
        clampedPos <= 1
          ? lerpHex(tasksEdge, routEdge, clampedPos)
          : clampedPos <= 2
          ? lerpHex(routEdge, amberEdge, clampedPos - 1)
          : lerpHex(amberEdge, friendsEdge, clampedPos - 2);
      const pillOn =
        clampedPos <= 1
          ? lerpHex(tasksOn, routOn, clampedPos)
          : clampedPos <= 2
          ? lerpHex(routOn, amberOn, clampedPos - 1)
          : lerpHex(amberOn, friendsOn, clampedPos - 2);

      if (pagerTrackRef.current) {
        const pct = -(clampedPos / 4) * 100;
        pagerTrackRef.current.style.transform = `translate3d(${pct.toFixed(4)}%, 0, 0)`;
      }

      for (let i = 0; i < 4; i++) {
        const pageEl = pageRefs.current[i];
        if (pageEl) {
          const dist = Math.min(1, Math.abs(clampedPos - i));
          const scale = 1 - dist * 0.04;
          const opacity = 1 - dist * 0.35;
          pageEl.style.transform = `scale(${scale.toFixed(4)}) translateZ(0)`;
          pageEl.style.opacity = opacity.toFixed(3);
        }

        const btnEl = tabBtnRefs.current[i];
        if (btnEl) {
          const isNear = Math.abs(clampedPos - i) < 0.5;
          btnEl.style.color = isNear ? pillOn : "var(--on-muted)";
          btnEl.style.fontWeight = isNear ? "800" : "600";
        }
      }

      if (tabPillRef.current) {
        tabPillRef.current.style.transform = `translate3d(${(clampedPos * 100).toFixed(3)}%, 0, 0)`;
        tabPillRef.current.style.backgroundColor = pillFill;
        tabPillRef.current.style.borderColor = pillEdge;
        tabPillRef.current.style.boxShadow = `0 3px 0 ${pillEdge}`;
      }

      if (fabRef.current) {
        const fabScale = Math.max(0, Math.min(1, 1 - Math.max(0, clampedPos - 1)));
        fabRef.current.style.transform = `scale(${fabScale.toFixed(3)}) translateZ(0)`;
        fabRef.current.style.opacity = fabScale.toFixed(3);
        fabRef.current.style.pointerEvents = fabScale > 0.04 ? "auto" : "none";
      }

      const relSwipe = clampedPos - pagerStateRef.current.targetTab;
      mascotSwipeRef.current = Math.max(-1, Math.min(1, relSwipe));
      mascotWakeRef.current?.();
    },
    [themePalette]
  );

  const startSnapSpring = useCallback(
    (targetIdx: number, dir: number, keepCooldown: boolean) => {
      const p = pagerStateRef.current;
      const clampedTarget = Math.max(0, Math.min(3, targetIdx));
      if (p.wheelEndTimer !== null) {
        window.clearTimeout(p.wheelEndTimer);
        p.wheelEndTimer = null;
      }
      p.wheelAccum = 0;
      p.targetTab = clampedTarget;
      p.phase = "snapping";
      if (keepCooldown && dir !== 0) {
        p.cooldownUntil = performance.now() + 350;
        p.cooldownDir = dir;
      }

      setActiveTabIdx((prev) => (prev === clampedTarget ? prev : clampedTarget));

      if (p.rafId !== 0) {
        cancelAnimationFrame(p.rafId);
        p.rafId = 0;
      }
      p.lastFrameMs = 0;

      const step = (now: number) => {
        const dt = p.lastFrameMs > 0 ? Math.min(0.033, Math.max(0.001, (now - p.lastFrameMs) / 1000)) : 0.016;
        p.lastFrameMs = now;

        const force = (p.targetTab - p.currentPos) * 280;
        p.vel = (p.vel + force * dt) * Math.exp(-26 * dt);
        p.currentPos += p.vel * dt;

        if (Math.abs(p.currentPos - p.targetTab) < 0.002 && Math.abs(p.vel) < 0.01) {
          p.currentPos = p.targetTab;
          p.vel = 0;
          p.rafId = 0;
          p.phase = now < p.cooldownUntil ? "cooldown" : "idle";
          applyPagerDom(p.targetTab);
          return;
        }

        applyPagerDom(p.currentPos);
        p.rafId = requestAnimationFrame(step);
      };

      p.rafId = requestAnimationFrame(step);
    },
    [applyPagerDom]
  );

  useLayoutEffect(() => {
    if (screen === "HOME") {
      applyPagerDom(pagerStateRef.current.currentPos);
    }
  }, [screen, applyPagerDom]);

  useEffect(() => {
    if (screen !== "HOME") return;
    const viewport = pagerViewportRef.current;
    if (!viewport) return;

    const onNativeWheel = (e: WheelEvent) => {
      const absX = Math.abs(e.deltaX);
      const absY = Math.abs(e.deltaY);
      // Yalnızca yatay hareket baskınsa sekmeyi devral; dikey liste kaydırmasına dokunma
      if (absX <= absY * 1.2 || absX < 2) return;

      e.preventDefault();

      const p = pagerStateRef.current;
      const now = performance.now();
      const dir = Math.sign(e.deltaX);

      // Snap commit sonrası 350ms aynı yöndeki touchpad atalet kuyruğunu (inertia tail) yut
      if (now < p.cooldownUntil && dir === p.cooldownDir) {
        return;
      }
      if (dir !== p.cooldownDir || now >= p.cooldownUntil) {
        p.cooldownUntil = 0;
        p.cooldownDir = 0;
      }

      if (p.rafId !== 0) {
        cancelAnimationFrame(p.rafId);
        p.rafId = 0;
      }

      p.phase = "dragging";
      p.vel = 0;
      p.wheelAccum += e.deltaX;

      const rawOffset = Math.max(-1, Math.min(1, p.wheelAccum / 240));
      const nextPos = Math.max(0, Math.min(3, p.targetTab + rawOffset));
      p.currentPos = nextPos;
      applyPagerDom(nextPos);

      if (p.wheelAccum >= 110 && p.targetTab < 3) {
        startSnapSpring(p.targetTab + 1, 1, true);
        return;
      }
      if (p.wheelAccum <= -110 && p.targetTab > 0) {
        startSnapSpring(p.targetTab - 1, -1, true);
        return;
      }

      if (p.wheelEndTimer !== null) window.clearTimeout(p.wheelEndTimer);
      p.wheelEndTimer = window.setTimeout(() => {
        p.wheelEndTimer = null;
        if (p.wheelAccum > 55 && p.targetTab < 3) {
          startSnapSpring(p.targetTab + 1, 1, true);
        } else if (p.wheelAccum < -55 && p.targetTab > 0) {
          startSnapSpring(p.targetTab - 1, -1, true);
        } else {
          startSnapSpring(p.targetTab, 0, false);
        }
      }, 75);
    };

    viewport.addEventListener("wheel", onNativeWheel, { passive: false });
    return () => {
      viewport.removeEventListener("wheel", onNativeWheel);
    };
  }, [screen, applyPagerDom, startSnapSpring]);

  useEffect(() => {
    const p = pagerStateRef.current;
    return () => {
      if (p.rafId !== 0) cancelAnimationFrame(p.rafId);
      if (p.wheelEndTimer !== null) window.clearTimeout(p.wheelEndTimer);
    };
  }, []);

  const onPagerPointerDown = useCallback((e: React.PointerEvent) => {
    if ((e.target as HTMLElement).closest("button, input, textarea, label")) return;
    const p = pagerStateRef.current;
    p.pointerStart = { x: e.clientX, y: e.clientY, locked: null };
  }, []);

  const onPagerPointerMove = useCallback(
    (e: React.PointerEvent) => {
      const p = pagerStateRef.current;
      const start = p.pointerStart;
      if (!start) return;
      const dx = e.clientX - start.x;
      const dy = e.clientY - start.y;
      if (!start.locked) {
        if (Math.abs(dx) > 10 && Math.abs(dx) > Math.abs(dy) * 1.2) {
          start.locked = "h";
          if (p.rafId !== 0) {
            cancelAnimationFrame(p.rafId);
            p.rafId = 0;
          }
          p.phase = "dragging";
          p.vel = 0;
        } else if (Math.abs(dy) > 10) {
          start.locked = "v";
        }
      }
      if (start.locked === "h") {
        const offset = Math.max(-1, Math.min(1, -dx / 280));
        const nextPos = Math.max(0, Math.min(3, p.targetTab + offset));
        p.currentPos = nextPos;
        applyPagerDom(nextPos);
      }
    },
    [applyPagerDom]
  );

  const finishPagerDrag = useCallback(() => {
    const p = pagerStateRef.current;
    const start = p.pointerStart;
    if (!start) return;
    p.pointerStart = null;
    if (start.locked === "h") {
      const diff = p.currentPos - p.targetTab;
      if (diff > 0.22 && p.targetTab < 3) {
        startSnapSpring(p.targetTab + 1, 1, false);
      } else if (diff < -0.22 && p.targetTab > 0) {
        startSnapSpring(p.targetTab - 1, -1, false);
      } else {
        startSnapSpring(p.targetTab, 0, false);
      }
    }
  }, [startSnapSpring]);

  const startTaskToOdak = useCallback(
    (task: TaskDto) => {
      setFocusTaskLink(task);
      setScreen("HOME");
      startSnapSpring(2, 0, false);
    },
    [startSnapSpring]
  );

  const handleSkipTarget = useCallback((task: TaskDto) => setSkipTaskTarget(task), []);
  const handleEditTarget = useCallback((task: TaskDto) => {
    setEditorShared(null);
    setEditorTask(task);
  }, []);
  const handleContextMenuTask = useCallback((e: React.MouseEvent, task: TaskDto) => {
    e.preventDefault();
    e.stopPropagation();
    setContextMenu({ x: e.clientX, y: e.clientY, kind: "personal", task });
  }, []);
  const handleContextMenuShared = useCallback((e: React.MouseEvent, shared: ResolvedSharedItem) => {
    e.preventDefault();
    e.stopPropagation();
    setContextMenu({ x: e.clientX, y: e.clientY, kind: "shared", shared });
  }, []);
  const handleTickTask = useCallback((task: TaskDto) => {
    void handleDirectTick(task);
  }, [state]);

  const friendsSplit = useMemo(
    () => (isSupabaseAuthed ? resolveFriendsByStatus(state?.social, myUserId) : { accepted: [], incoming: [], outgoing: [] }),
    [isSupabaseAuthed, state?.social, myUserId]
  );

  const sharedTasks = useMemo(
    () => (isSupabaseAuthed ? resolveSharedItems(state?.social, myUserId, "task", today) : []),
    [isSupabaseAuthed, state?.social, myUserId, today]
  );

  const sharedRoutines = useMemo(
    () => (isSupabaseAuthed ? resolveSharedItems(state?.social, myUserId, "routine", today) : []),
    [isSupabaseAuthed, state?.social, myUserId, today]
  );

  const handleSetSharedStatus = useCallback(async (shared: ResolvedSharedItem, status: "done" | "skipped" | null) => {
    try {
      const s = await invoke<DesktopLocalState>("set_shared_item_status", {
        itemId: shared.item.id,
        itemType: shared.item.itemType,
        status,
      });
      setState(s);
      if (status === "done") {
        showIsland(`Tamamlandı • +${DEFAULT_SHARED_ITEM_SCORE}p`, "PROUD", "var(--routines-edge)", 3000);
      } else if (status === "skipped") {
        showIsland("Pas kaydedildi", "EMPATHETIC", "var(--card-border)", 4500, !isOffDay);
      }
    } catch (err) {
      showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500);
    }
  }, [isOffDay]);

  const handleRequestDeleteShared = useCallback((shared: ResolvedSharedItem) => {
    setDeleteSharedTarget(shared);
  }, []);

  const handleConfirmDeleteShared = useCallback(async (itemId: string) => {
    try {
      const s = await invoke<DesktopLocalState>("delete_shared_item", { itemId });
      setState(s);
      setDeleteSharedTarget(null);
      showIsland("Ortak öğe silindi.", "CALM", "var(--card-border)", 2500);
    } catch (err) {
      showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500);
    }
  }, []);

  return (
    <div data-theme={theme} className="window-frame">
    <div className="popover-shell">
      {/* TEMİZ ÜST BAR: SOLDA 48px KokinaMascot, SAĞDA Off-Day · Pin · Ayarlar */}
      <div
        style={{
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          padding: "8px 12px",
          borderBottom: "1.5px solid var(--card-border)",
          background: "var(--bg)",
        }}
      >
        <KokinaMascot
          mood={
            cheer
              ? "PROUD"
              : resolveKokinaMood(
                  currentHour,
                  todayScore,
                  prefs?.dailyScoreTarget ?? 150,
                  isOffDay,
                  isLocalFocusActive,
                  state?.social?.myProfile?.lastActiveAt,
                  state?.social?.myProfile?.focusEndsAt,
                  nowMs
                )
          }
          size={48}
          spinTrigger={spinTrigger}
          swipeRef={mascotSwipeRef}
          swipeWakeRef={mascotWakeRef}
          activeTabIndex={screen === "HOME" ? activeTabIdx : 0}
          paused={!popoverVisible}
          snowEnabled={winterSnowEnabled}
          shedTrigger={snowShedTrigger}
          onClick={() => {
            setCheer(true);
            setSpinTrigger((n) => n + 1);
            setSnowShedTrigger((n) => n + 1);
            setTimeout(() => setCheer(false), 1200);
          }}
        />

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
            <IconSleepZz size={14} color={isOffDay ? "#FFFFFF" : "var(--offday-fill)"} />
            Off-Day
          </button>

          <button
            className={`icon-btn ${state?.popoverPinned ? "active" : ""}`}
            title={state?.popoverPinned ? "Sabitlemeyi Kaldır" : "Açık Kilitle"}
            onClick={() =>
              invoke<DesktopLocalState>("set_popover_pinned", { pinned: !(state?.popoverPinned ?? false) }).then(setState)
            }
          >
            <IconPin size={15} pinned={Boolean(state?.popoverPinned)} />
          </button>
          <button
            className={`icon-btn ${screen === "SETTINGS" ? "active" : ""}`}
            title="Ayarlar"
            onClick={() => setScreen(screen === "SETTINGS" ? "HOME" : "SETTINGS")}
          >
            <IconSettings size={15} />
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
                  startSnapSpring(2, 0, false);
                }
              }}
            >
              <KokinaMascot mood={island ? island.mood : "FOCUSED"} size={24} paused={!popoverVisible} />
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
                <IconSleepZz size={12} color="#FFFFFF" /> Off-Day
              </button>
            )}
          </div>
        </div>
      )}

      {/* ANA 3 SEKMELİ YATAY KAYDIRMALI EKRAN */}
      {screen === "HOME" && (
        <div style={{ flex: 1, display: "flex", flexDirection: "column", overflow: "hidden" }}>
          {/* YATAY GÜNLÜK ENERJİ BARI (SEKMELERİN HEMEN ÜSTÜNDE) */}
          <DailyEnergyBar
            todayScore={todayScore}
            dailyTarget={prefs?.dailyScoreTarget ?? 150}
            isDark={isDark}
            onClick={() => setScreen("PERFORMANCE")}
          />

          {/* Akıcı Renk Enterpolasyonlu 3'lü Dokunsal Sekme Çubuğu */}
          <div style={{ padding: "4px 12px 4px" }}>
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
              {/* Kayan 3D dokunsal kapsül (yalnızca GPU transform) */}
              <div ref={tabPillRef} className="tab-pill-3d" style={{ borderStyle: "solid", borderWidth: "1.5px" }} />
              {["Görevler", "Rutinler", "Odak", "Arkadaşlar"].map((label, idx) => (
                <button
                  key={label}
                  ref={(el) => {
                    tabBtnRefs.current[idx] = el;
                  }}
                  onClick={() => startSnapSpring(idx, 0, false)}
                  style={{
                    flex: 1,
                    position: "relative",
                    zIndex: 2,
                    background: "transparent",
                    border: "none",
                    fontSize: 11.5,
                    fontWeight: idx === 0 ? 800 : 600,
                    color: "var(--on-muted)",
                    cursor: "pointer",
                    paddingBottom: 2,
                    whiteSpace: "nowrap",
                    paddingLeft: 2,
                    paddingRight: 2,
                  }}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>

          {/* 3 Sayfalı GPU Kompozitör Yatay Kaydırma Alanı */}
          <div
            ref={pagerViewportRef}
            onPointerDown={onPagerPointerDown}
            onPointerMove={onPagerPointerMove}
            onPointerUp={finishPagerDrag}
            onPointerCancel={finishPagerDrag}
            style={{ flex: 1, overflow: "hidden", position: "relative" }}
          >
            <div ref={pagerTrackRef} className="pager-track">
              {/* SAYFA 0: GÖREVLER */}
              <div
                ref={(el) => {
                  pageRefs.current[0] = el;
                }}
                className="scroll-body pager-page"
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
                    <KokinaMascot mood="ROTTEN" size={28} paused={!popoverVisible} />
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
                  today={today}
                  weeklyFocusTask={weeklyFocusTask?.type === "ONE_TIME" ? weeklyFocusTask : null}
                  pendingTasks={oneTimeSplit.pending}
                  handledTasks={oneTimeSplit.handled}
                  sharedItems={sharedTasks}
                  sharedAccent="tasks"
                  latestTodayLogByTask={latestTodayLogByTask}
                  spinTrigger={spinTrigger}
                  paused={!popoverVisible}
                  onStart={startTaskToOdak}
                  onTick={handleTickTask}
                  onSkip={handleSkipTarget}
                  onEdit={handleEditTarget}
                  onSetSharedStatus={handleSetSharedStatus}
                  onDeleteShared={handleRequestDeleteShared}
                  onContextMenuTask={handleContextMenuTask}
                  onContextMenuShared={handleContextMenuShared}
                />
              </div>

              {/* SAYFA 1: RUTİNLER */}
              <div
                ref={(el) => {
                  pageRefs.current[1] = el;
                }}
                className="scroll-body pager-page"
              >
                <TaskListSection
                  isOffDay={isOffDay}
                  today={today}
                  weeklyFocusTask={weeklyFocusTask?.type === "DAILY_ROUTINE" ? weeklyFocusTask : null}
                  pendingTasks={routineSplit.pending}
                  handledTasks={routineSplit.handled}
                  sharedItems={sharedRoutines}
                  sharedAccent="routines"
                  latestTodayLogByTask={latestTodayLogByTask}
                  spinTrigger={spinTrigger}
                  paused={!popoverVisible}
                  onStart={startTaskToOdak}
                  onTick={handleTickTask}
                  onSkip={handleSkipTarget}
                  onEdit={handleEditTarget}
                  onSetSharedStatus={handleSetSharedStatus}
                  onDeleteShared={handleRequestDeleteShared}
                  onContextMenuTask={handleContextMenuTask}
                  onContextMenuShared={handleContextMenuShared}
                />
              </div>

              {/* SAYFA 2: ODAK */}
              <div
                ref={(el) => {
                  pageRefs.current[2] = el;
                }}
                className="scroll-body pager-page"
                style={{ paddingBottom: 24 }}
              >
                <OdakPanel
                  focusTaskLink={focusTaskLink}
                  activeFocus={activeFocus}
                  focusRemainingSec={focusRemainingSec}
                  fmtSec={fmtSec}
                  hasPlayingAudio={Boolean(audioRef.current)}
                  focusMinInput={focusMinInput}
                  breakMinInput={breakMinInput}
                  cyclesInput={cyclesInput}
                  customSoundLabel={prefs?.focusPreferences.customSoundLabel ?? null}
                  focusPreferences={prefs?.focusPreferences ?? null}
                  paused={!popoverVisible}
                  onClearLinkedTask={() => setFocusTaskLink(null)}
                  onChangeFocusMin={setFocusMinInput}
                  onChangeBreakMin={setBreakMinInput}
                  onChangeCycles={setCyclesInput}
                  onStopAudio={stopAlarmAudio}
                  onStateUpdate={setState}
                  onCompleteLinkedFocus={async (session) => {
                    stopAlarmAudio();
                    const linked = tasksById.get(session.taskId!);
                    const s = await invoke<DesktopLocalState>("stop_focus_session");
                    setState(s);
                    setFocusTaskLink(null);
                    if (linked) {
                      handleDirectTick(
                        linked,
                        session.preTensionScore ?? linked.resistanceScore,
                        session.focusMinutes
                      );
                    }
                  }}
                />
              </div>

              {/* SAYFA 3: ARKADAŞLAR */}
              <div
                ref={(el) => {
                  pageRefs.current[3] = el;
                }}
                className="scroll-body pager-page"
                style={{ paddingBottom: 24 }}
              >
                <FriendsPanel
                  isSignedIn={isSupabaseAuthed}
                  myCode={state?.social?.myProfile?.friendCode ?? ""}
                  acceptedFriends={friendsSplit.accepted}
                  incomingRequests={friendsSplit.incoming}
                  outgoingRequests={friendsSplit.outgoing}
                  currentDateKey={today}
                  currentHour={currentHour}
                  nowMs={nowMs}
                  syncBusy={syncBusy}
                  friendCodeInput={friendCodeInput}
                  onChangeFriendCode={setFriendCodeInput}
                  onAddFriend={async () => {
                    setSyncBusy(true);
                    try {
                      const msg = await invoke<string>("add_friend_by_code", { code: friendCodeInput });
                      setFriendCodeInput("");
                      showIsland(msg, "PROUD", "var(--routines-edge)", 3500);
                    } catch (err) {
                      showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                    } finally {
                      setSyncBusy(false);
                    }
                  }}
                  onRespondRequest={async (friendshipId, accept) => {
                    setSyncBusy(true);
                    try {
                      const s = await invoke<DesktopLocalState>("respond_friend_request", {
                        friendshipId,
                        accept,
                      });
                      setState(s);
                      showIsland(
                        accept ? "Arkadaşlık isteği kabul edildi." : "İstek reddedildi.",
                        accept ? "PROUD" : "CALM",
                        accept ? "var(--routines-edge)" : "var(--card-border)",
                        2500
                      );
                    } catch (err) {
                      showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500);
                    } finally {
                      setSyncBusy(false);
                    }
                  }}
                  onRemoveFriend={async (friendshipId) => {
                    setSyncBusy(true);
                    try {
                      const s = await invoke<DesktopLocalState>("remove_friend", { friendshipId });
                      setState(s);
                      showIsland("Arkadaş listesinden çıkarıldı.", "CALM", "var(--card-border)", 2500);
                    } catch (err) {
                      showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500);
                    } finally {
                      setSyncBusy(false);
                    }
                  }}
                  onCopyMyCode={(code) => {
                    navigator.clipboard?.writeText(code).catch(() => {});
                    showIsland(`Kokina Kodu kopyalandı: ${code}`, "PROUD", "var(--routines-edge)", 2500);
                  }}
                  onOpenSettings={() => setScreen("SETTINGS")}
                  paused={!popoverVisible}
                />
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
            <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", paddingTop: 4 }}>
              <div>
                <div style={{ fontWeight: 700, fontSize: 12.5 }}>Kış Efekti (Bere & Kar)</div>
                <div style={{ fontSize: 11, color: "var(--on-muted)" }}>Aralık–Şubat arası varsayılan açık</div>
              </div>
              <button
                className={`tactile-btn ${winterSnowEnabled ? "amber" : ""}`}
                onClick={() =>
                  invoke<DesktopLocalState>("set_winter_snow_enabled", { enabled: !winterSnowEnabled }).then(setState)
                }
              >
                {winterSnowEnabled ? "Açık" : "Kapalı"}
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
                const next = await invoke<DesktopLocalState>("set_autostart_enabled", {
                  enabled: !autostartOn,
                });
                setState(next);
                const actual = await isAutostartEnabled().catch(() => !autostartOn);
                setAutostartOn(actual);
              }}
            >
              Windows ile Başlat: {autostartOn ? "Açık" : "Kapalı"}
            </button>
          </div>

          {/* HESAP VE ARKADAŞLAR KARTI (OTP AUTH + KOKİNA KODU + ARKADAŞLAR) */}
          <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 8 }}>
            <div>
              <div style={{ fontWeight: 700, fontSize: 13 }}>Hesap ve Arkadaşlar</div>
              <div style={{ fontSize: 11, color: "var(--on-muted)", marginTop: 2 }}>
                Verilerin cihazlar arasında anlık eşitlenir; Kokina Kodu ile ortak görev paylaşabilirsin.
              </div>
            </div>

            {!isSupabaseAuthed ? (
              otpPendingEmail ? (
                <>
                  <div style={{ fontSize: 11.5, color: "var(--on-surface)" }}>
                    {otpPendingEmail} adresine gelen 6 haneli doğrulama kodunu gir.
                  </div>
                  <input
                    className="field"
                    placeholder="6 haneli kod"
                    value={otpCodeInput}
                    onChange={(e) => setOtpCodeInput(e.target.value.replace(/\D/g, "").slice(0, 6))}
                  />
                  <button
                    className="tactile-btn amber"
                    disabled={syncBusy || otpCodeInput.length !== 6}
                    onClick={async () => {
                      setSyncBusy(true);
                      try {
                        const msg = await invoke<string>("auth_verify_otp", {
                          email: otpPendingEmail,
                          token: otpCodeInput,
                        });
                        setOtpPendingEmail(null);
                        setOtpCodeInput("");
                        setOtpCountdownSec(0);
                        setSbPassInput("");
                        showIsland(msg, "PROUD", "var(--routines-edge)", 3500);
                      } catch (err) {
                        showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                      } finally {
                        setSyncBusy(false);
                      }
                    }}
                  >
                    {syncBusy ? "Doğrulanıyor..." : "Doğrula ve Giriş Yap"}
                  </button>
                  <div style={{ display: "flex", gap: 6 }}>
                    <button
                      className="tactile-btn"
                      style={{ flex: 1, fontSize: 11.5 }}
                      disabled={syncBusy || otpCountdownSec > 0}
                      onClick={async () => {
                        setSyncBusy(true);
                        try {
                          const msg = await invoke<string>("auth_resend_otp", { email: otpPendingEmail });
                          setOtpCountdownSec(60);
                          showIsland(msg, "CALM", "var(--card-border)", 3000);
                        } catch (err) {
                          showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                        } finally {
                          setSyncBusy(false);
                        }
                      }}
                    >
                      {otpCountdownSec > 0 ? `Tekrar Gönder (${otpCountdownSec} sn)` : "Kodu Tekrar Gönder"}
                    </button>
                    <button
                      className="tactile-btn"
                      style={{ fontSize: 11.5 }}
                      disabled={syncBusy}
                      onClick={() => {
                        setOtpPendingEmail(null);
                        setOtpCodeInput("");
                        setOtpCountdownSec(0);
                      }}
                    >
                      Geri
                    </button>
                  </div>
                </>
              ) : recoveryPromptOpen ? (
                recoveryPendingEmail ? (
                  <>
                    <div style={{ fontSize: 11.5, color: "var(--on-surface)" }}>
                      {recoveryPendingEmail} adresine gelen 6 haneli kodu ve yeni şifreni gir.
                    </div>
                    <input
                      className="field"
                      placeholder="6 haneli kurtarma kodu"
                      value={recoveryCodeInput}
                      onChange={(e) => setRecoveryCodeInput(e.target.value.replace(/\D/g, "").slice(0, 6))}
                    />
                    <div style={{ position: "relative" }}>
                      <input
                        className="field"
                        style={{ paddingRight: 34 }}
                        type={showRecoveryPass ? "text" : "password"}
                        placeholder="Yeni şifre (en az 6 karakter)"
                        value={recoveryNewPassInput}
                        onChange={(e) => setRecoveryNewPassInput(e.target.value)}
                      />
                      <button
                        type="button"
                        onClick={() => setShowRecoveryPass((v) => !v)}
                        style={{
                          position: "absolute",
                          right: 6,
                          top: "50%",
                          transform: "translateY(-50%)",
                          background: "none",
                          border: "none",
                          color: "var(--on-muted)",
                          cursor: "pointer",
                          display: "inline-flex",
                          alignItems: "center",
                          justifyContent: "center",
                        }}
                        title={showRecoveryPass ? "Şifreyi gizle" : "Şifreyi göster"}
                      >
                        {showRecoveryPass ? <IconEyeOff size={15} /> : <IconEye size={15} />}
                      </button>
                    </div>
                    <button
                      className="tactile-btn amber"
                      disabled={syncBusy || recoveryCodeInput.length !== 6 || recoveryNewPassInput.length < 6}
                      onClick={async () => {
                        setSyncBusy(true);
                        try {
                          const msg = await invoke<string>("auth_confirm_password_reset", {
                            email: recoveryPendingEmail,
                            token: recoveryCodeInput,
                            newPassword: recoveryNewPassInput,
                          });
                          setRecoveryPromptOpen(false);
                          setRecoveryPendingEmail(null);
                          setRecoveryCodeInput("");
                          setRecoveryNewPassInput("");
                          setRecoveryCountdownSec(0);
                          setSbPassInput("");
                          showIsland(msg, "PROUD", "var(--routines-edge)", 3500);
                        } catch (err) {
                          showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                        } finally {
                          setSyncBusy(false);
                        }
                      }}
                    >
                      {syncBusy ? "Güncelleniyor..." : "Şifreyi Güncelle ve Giriş Yap"}
                    </button>
                    <div style={{ display: "flex", gap: 6 }}>
                      <button
                        className="tactile-btn"
                        style={{ flex: 1, fontSize: 11.5 }}
                        disabled={syncBusy || recoveryCountdownSec > 0}
                        onClick={async () => {
                          setSyncBusy(true);
                          try {
                            const msg = await invoke<string>("auth_send_password_reset", {
                              email: recoveryPendingEmail,
                            });
                            setRecoveryCountdownSec(60);
                            showIsland(msg, "CALM", "var(--card-border)", 3000);
                          } catch (err) {
                            showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                          } finally {
                            setSyncBusy(false);
                          }
                        }}
                      >
                        {recoveryCountdownSec > 0
                          ? `Tekrar Gönder (${recoveryCountdownSec} sn)`
                          : "Kodu Tekrar Gönder"}
                      </button>
                      <button
                        className="tactile-btn"
                        style={{ fontSize: 11.5 }}
                        disabled={syncBusy}
                        onClick={() => {
                          setRecoveryPendingEmail(null);
                          setRecoveryCodeInput("");
                          setRecoveryNewPassInput("");
                          setRecoveryCountdownSec(0);
                        }}
                      >
                        Geri
                      </button>
                    </div>
                  </>
                ) : (
                  <>
                    <div style={{ fontSize: 11.5, color: "var(--on-surface)" }}>
                      Şifre sıfırlama için hesabının e-posta adresini gir. E-postana 6 haneli kod gelecek.
                    </div>
                    <input
                      className="field"
                      placeholder="E-posta"
                      value={sbEmailInput}
                      onChange={(e) => setSbEmailInput(e.target.value)}
                    />
                    <div style={{ display: "flex", gap: 6 }}>
                      <button
                        className="tactile-btn"
                        style={{ fontSize: 11.5 }}
                        disabled={syncBusy}
                        onClick={() => {
                          setRecoveryPromptOpen(false);
                          setRecoveryPendingEmail(null);
                          setRecoveryCodeInput("");
                          setRecoveryNewPassInput("");
                          setRecoveryCountdownSec(0);
                        }}
                      >
                        Geri
                      </button>
                      <button
                        className="tactile-btn amber"
                        style={{ flex: 1 }}
                        disabled={syncBusy || !sbEmailInput.trim()}
                        onClick={async () => {
                          setSyncBusy(true);
                          try {
                            const msg = await invoke<string>("auth_send_password_reset", {
                              email: sbEmailInput,
                            });
                            setRecoveryPendingEmail(sbEmailInput.trim());
                            setRecoveryCodeInput("");
                            setRecoveryNewPassInput("");
                            setRecoveryCountdownSec(60);
                            showIsland(msg, "CALM", "var(--amber-edge)", 3500);
                          } catch (err) {
                            showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                          } finally {
                            setSyncBusy(false);
                          }
                        }}
                      >
                        {syncBusy ? "Gönderiliyor..." : "Kurtarma Kodu Gönder"}
                      </button>
                    </div>
                  </>
                )
              ) : (
                <>
                  <div style={{ display: "flex", gap: 6 }}>
                    <button
                      className={`tactile-btn ${authTab === "SIGN_IN" ? "amber" : ""}`}
                      style={{ flex: 1 }}
                      onClick={() => setAuthTab("SIGN_IN")}
                    >
                      Giriş Yap
                    </button>
                    <button
                      className={`tactile-btn ${authTab === "SIGN_UP" ? "amber" : ""}`}
                      style={{ flex: 1 }}
                      onClick={() => setAuthTab("SIGN_UP")}
                    >
                      Kayıt Ol
                    </button>
                  </div>

                  {authTab === "SIGN_UP" && (
                    <input
                      className="field"
                      placeholder="Görünen Ad"
                      value={sbDisplayName}
                      onChange={(e) => setSbDisplayName(e.target.value)}
                    />
                  )}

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
                      placeholder={authTab === "SIGN_UP" ? "Şifre (en az 6 karakter)" : "Şifre"}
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
                        display: "inline-flex",
                        alignItems: "center",
                        justifyContent: "center",
                      }}
                      title={showPass ? "Şifreyi gizle" : "Şifreyi göster"}
                    >
                      {showPass ? <IconEyeOff size={15} /> : <IconEye size={15} />}
                    </button>
                  </div>

                  {authTab === "SIGN_IN" ? (
                    <>
                      <button
                        className="tactile-btn amber"
                        disabled={syncBusy || !sbEmailInput.trim() || !sbPassInput}
                        onClick={async () => {
                          setSyncBusy(true);
                          try {
                            const msg = await invoke<string>("auth_sign_in", {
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
                      <button
                        type="button"
                        disabled={syncBusy}
                        onClick={() => {
                          setRecoveryPromptOpen(true);
                          setRecoveryPendingEmail(null);
                          setRecoveryCodeInput("");
                          setRecoveryNewPassInput("");
                          setRecoveryCountdownSec(0);
                        }}
                        style={{
                          alignSelf: "center",
                          background: "none",
                          border: "none",
                          color: "var(--on-muted)",
                          fontSize: 11.5,
                          fontWeight: 700,
                          cursor: "pointer",
                          padding: "2px 6px",
                        }}
                      >
                        Şifremi Unuttum
                      </button>
                    </>
                  ) : (
                    <>
                      <button
                        className="tactile-btn amber"
                        disabled={syncBusy || !sbDisplayName.trim() || !sbEmailInput.trim() || sbPassInput.length < 6}
                        onClick={async () => {
                          setSyncBusy(true);
                          try {
                            const res = await invoke<AuthSignUpResponse>("auth_sign_up", {
                              displayName: sbDisplayName,
                              email: sbEmailInput,
                              password: sbPassInput,
                            });
                            if (res.status === "otp_pending") {
                              setOtpPendingEmail(res.email);
                              setOtpCodeInput("");
                              setOtpCountdownSec(60);
                              showIsland(res.message, "CALM", "var(--amber-edge)", 4000);
                            } else {
                              setSbPassInput("");
                              showIsland(res.message, "PROUD", "var(--routines-edge)", 3500);
                            }
                          } catch (err) {
                            showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                          } finally {
                            setSyncBusy(false);
                          }
                        }}
                      >
                        {syncBusy ? "Kayıt yapılıyor..." : "Kayıt Ol"}
                      </button>
                      <div style={{ fontSize: 10.5, color: "var(--on-muted)" }}>
                        Yerel görev ve rutinlerin silinmez, yeni hesabınla korunur.
                      </div>
                    </>
                  )}
                </>
              )
            ) : (
              <>
                <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
                  <div>
                    <div style={{ fontSize: 12.5, fontWeight: 700 }}>
                      {state?.social?.myProfile?.displayName || state?.supabaseConfig.email || "Bağlı hesap"}
                    </div>
                    {state?.social?.myProfile?.displayName && state?.supabaseConfig.email && (
                      <div style={{ fontSize: 10.5, color: "var(--on-muted)" }}>
                        {state.supabaseConfig.email}
                      </div>
                    )}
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

                {state?.social?.myProfile?.friendCode && (
                  <button
                    type="button"
                    onClick={() => {
                      const code = formatFriendCode(state.social!.myProfile!.friendCode);
                      navigator.clipboard?.writeText(code).catch(() => {});
                      showIsland(`Kokina Kodu kopyalandı: ${code}`, "PROUD", "var(--routines-edge)", 2500);
                    }}
                    style={{
                      display: "flex",
                      justifyContent: "space-between",
                      alignItems: "center",
                      width: "100%",
                      padding: "7px 10px",
                      borderRadius: 10,
                      background: "var(--surface-var)",
                      border: "1.5px solid var(--card-border)",
                      color: "var(--on-surface)",
                      cursor: "pointer",
                      textAlign: "left",
                    }}
                  >
                    <div>
                      <div style={{ fontSize: 10, color: "var(--on-muted)" }}>Kokina Kodun (kopyalamak için tıkla)</div>
                      <div style={{ fontSize: 14, fontWeight: 800, letterSpacing: 1 }}>
                        {formatFriendCode(state.social.myProfile.friendCode)}
                      </div>
                    </div>
                    <span style={{ fontSize: 11, fontWeight: 700, color: "var(--on-muted)" }}>Kopyala</span>
                  </button>
                )}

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
                    <IconSync size={14} />
                    Şimdi Eşitle
                  </button>
                  <button
                    className="tactile-btn"
                    style={{ flex: 1 }}
                    disabled={syncBusy}
                    onClick={async () => {
                      const s = await invoke<DesktopLocalState>("auth_sign_out");
                      setState(s);
                      showIsland("Hesaptan çıkış yapıldı.", "CALM", "var(--card-border)", 2500);
                    }}
                  >
                    Çıkış Yap
                  </button>
                </div>

                <div style={{ borderTop: "1px solid var(--card-border)", paddingTop: 8, display: "flex", flexDirection: "column", gap: 8 }}>
                  <div style={{ display: "flex", gap: 6 }}>
                    <input
                      className="field"
                      style={{ flex: 1 }}
                      placeholder="Arkadaş Kodu Gir (XXX-XXX)"
                      value={friendCodeInput}
                      onChange={(e) => setFriendCodeInput(formatFriendCode(e.target.value))}
                    />
                    <button
                      className="tactile-btn routines"
                      disabled={syncBusy || normalizeFriendCode(friendCodeInput).length !== 6}
                      onClick={async () => {
                        setSyncBusy(true);
                        try {
                          const msg = await invoke<string>("add_friend_by_code", { code: friendCodeInput });
                          setFriendCodeInput("");
                          showIsland(msg, "PROUD", "var(--routines-edge)", 3500);
                        } catch (err) {
                          showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 4000);
                        } finally {
                          setSyncBusy(false);
                        }
                      }}
                    >
                      Ekle
                    </button>
                  </div>

                  {friendsSplit.incoming.length > 0 && (
                    <div style={{ display: "flex", flexDirection: "column", gap: 5 }}>
                      <div style={{ fontSize: 11.5, fontWeight: 700 }}>Gelen İstekler</div>
                      {friendsSplit.incoming.map((req) => (
                        <div
                          key={req.friendshipId}
                          style={{
                            display: "flex",
                            justifyContent: "space-between",
                            alignItems: "center",
                            padding: "6px 8px",
                            borderRadius: 9,
                            background: "var(--surface-var)",
                            border: "1px solid var(--card-border)",
                            gap: 6,
                          }}
                        >
                          <div style={{ minWidth: 0 }}>
                            <div style={{ fontSize: 12, fontWeight: 700 }}>{req.displayName}</div>
                            {req.friendCode && (
                              <div style={{ fontSize: 10, color: "var(--on-muted)" }}>{req.friendCode}</div>
                            )}
                          </div>
                          <div style={{ display: "flex", gap: 5 }}>
                            <button
                              type="button"
                              title="Kabul Et"
                              disabled={syncBusy}
                              onClick={async () => {
                                setSyncBusy(true);
                                try {
                                  const s = await invoke<DesktopLocalState>("respond_friend_request", {
                                    friendshipId: req.friendshipId,
                                    accept: true,
                                  });
                                  setState(s);
                                  showIsland("Arkadaşlık isteği kabul edildi.", "PROUD", "var(--routines-edge)", 2500);
                                } catch (err) {
                                  showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500);
                                } finally {
                                  setSyncBusy(false);
                                }
                              }}
                              style={{
                                width: 28,
                                height: 28,
                                borderRadius: 7,
                                border: "1.5px solid var(--routines-edge)",
                                background: "var(--routines-fill)",
                                color: "var(--on-routines)",
                                display: "inline-flex",
                                alignItems: "center",
                                justifyContent: "center",
                                cursor: "pointer",
                              }}
                            >
                              <IconCheck size={14} color="var(--on-routines)" />
                            </button>
                            <button
                              type="button"
                              title="Reddet"
                              disabled={syncBusy}
                              onClick={async () => {
                                setSyncBusy(true);
                                try {
                                  const s = await invoke<DesktopLocalState>("respond_friend_request", {
                                    friendshipId: req.friendshipId,
                                    accept: false,
                                  });
                                  setState(s);
                                  showIsland("İstek reddedildi.", "CALM", "var(--card-border)", 2500);
                                } catch (err) {
                                  showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500);
                                } finally {
                                  setSyncBusy(false);
                                }
                              }}
                              style={{
                                width: 28,
                                height: 28,
                                borderRadius: 7,
                                border: "1.5px solid var(--card-border)",
                                background: "var(--card)",
                                color: "var(--on-muted)",
                                display: "inline-flex",
                                alignItems: "center",
                                justifyContent: "center",
                                cursor: "pointer",
                              }}
                            >
                              <IconClose size={13} color="var(--on-muted)" />
                            </button>
                          </div>
                        </div>
                      ))}
                    </div>
                  )}

                  {friendsSplit.outgoing.length > 0 && (
                    <div style={{ display: "flex", flexDirection: "column", gap: 4 }}>
                      <div style={{ fontSize: 11, fontWeight: 700, color: "var(--on-muted)" }}>Gönderilen İstekler</div>
                      {friendsSplit.outgoing.map((req) => (
                        <div
                          key={req.friendshipId}
                          style={{
                            display: "flex",
                            justifyContent: "space-between",
                            alignItems: "center",
                            padding: "5px 8px",
                            borderRadius: 8,
                            background: "var(--surface-var)",
                            fontSize: 11,
                            color: "var(--on-muted)",
                          }}
                        >
                          <span>{req.displayName} • Onay bekliyor</span>
                          <button
                            type="button"
                            title="İsteği İptal Et"
                            onClick={async () => {
                              const s = await invoke<DesktopLocalState>("remove_friend", {
                                friendshipId: req.friendshipId,
                              });
                              setState(s);
                            }}
                            style={{ background: "none", border: "none", cursor: "pointer", color: "var(--on-muted)" }}
                          >
                            <IconClose size={12} />
                          </button>
                        </div>
                      ))}
                    </div>
                  )}

                  <div style={{ display: "flex", flexDirection: "column", gap: 5 }}>
                    <div style={{ fontSize: 11.5, fontWeight: 700 }}>
                      Arkadaşlarım ({friendsSplit.accepted.length})
                    </div>
                    {friendsSplit.accepted.length === 0 ? (
                      <div style={{ fontSize: 11, color: "var(--on-muted)" }}>
                        Henüz arkadaşın yok. Kodunu paylaş veya arkadaş kodu gir.
                      </div>
                    ) : (
                      friendsSplit.accepted.map((fr) => (
                        <div
                          key={fr.friendshipId}
                          style={{
                            display: "flex",
                            justifyContent: "space-between",
                            alignItems: "center",
                            padding: "6px 8px",
                            borderRadius: 9,
                            background: "var(--surface-var)",
                            border: "1px solid var(--card-border)",
                          }}
                        >
                          <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                            <span
                              style={{
                                width: 22,
                                height: 22,
                                borderRadius: "50%",
                                background: "var(--routines-fill)",
                                color: "var(--on-routines)",
                                fontSize: 11,
                                fontWeight: 800,
                                display: "inline-flex",
                                alignItems: "center",
                                justifyContent: "center",
                              }}
                            >
                              {fr.initial}
                            </span>
                            <div>
                              <div style={{ fontSize: 12, fontWeight: 700 }}>{fr.displayName}</div>
                              {fr.friendCode && (
                                <div style={{ fontSize: 10, color: "var(--on-muted)" }}>{fr.friendCode}</div>
                              )}
                            </div>
                          </div>
                          <button
                            type="button"
                            title="Arkadaşlıktan Çıkar"
                            disabled={syncBusy}
                            onClick={async () => {
                              setSyncBusy(true);
                              try {
                                const s = await invoke<DesktopLocalState>("remove_friend", {
                                  friendshipId: fr.friendshipId,
                                });
                                setState(s);
                                showIsland("Arkadaş listesinden çıkarıldı.", "CALM", "var(--card-border)", 2500);
                              } catch (err) {
                                showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500);
                              } finally {
                                setSyncBusy(false);
                              }
                            }}
                            style={{
                              width: 26,
                              height: 26,
                              borderRadius: 7,
                              border: "1px solid var(--card-border)",
                              background: "var(--card)",
                              color: "var(--on-muted)",
                              display: "inline-flex",
                              alignItems: "center",
                              justifyContent: "center",
                              cursor: "pointer",
                            }}
                          >
                            <IconClose size={12} color="var(--on-muted)" />
                          </button>
                        </div>
                      ))
                    )}
                  </div>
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
            Kokina Windows{currentVersion ? ` v${currentVersion}` : ""} • Offline-first
          </div>
        </div>
      )}

      {/* AMBER FAB (ODAK SEKMESİNDE AKICI ÖLÇEKLE GİZLENİR) */}
      {screen === "HOME" && (
        <button
          ref={fabRef}
          className="tactile-btn amber"
          style={{
            position: "fixed",
            right: 16,
            bottom: 16,
            width: 46,
            height: 46,
            borderRadius: 14,
            padding: 0,
            willChange: "transform, opacity",
          }}
          title="Yeni Ekle"
          onClick={() => setEditorTask("NEW")}
        >
          <IconPlus size={20} color="var(--on-amber)" />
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

      {/* DELETE SHARED ITEM MODAL */}
      {deleteSharedTarget && (
        <div className="modal-backdrop">
          <div className="tactile-card" style={{ width: "100%", display: "flex", flexDirection: "column", gap: 10 }}>
            <div style={{ fontWeight: 800, fontSize: 14 }}>Ortak öğeyi sil?</div>
            <div style={{ fontSize: 12.5, color: "var(--on-muted)" }}>
              "{deleteSharedTarget.item.title}" ortak listesinden kaldırılacak.
            </div>
            <div style={{ display: "flex", gap: 8 }}>
              <button className="tactile-btn" style={{ flex: 1 }} onClick={() => setDeleteSharedTarget(null)}>
                Vazgeç
              </button>
              <button
                className="tactile-btn friends"
                style={{ flex: 1 }}
                onClick={() => void handleConfirmDeleteShared(deleteSharedTarget.item.id)}
              >
                Sil
              </button>
            </div>
          </div>
        </div>
      )}

      {/* RIGHT-CLICK CONTEXT MENU */}
      {contextMenu && (
        <div
          onClick={() => setContextMenu(null)}
          onContextMenu={(e) => {
            e.preventDefault();
            setContextMenu(null);
          }}
          style={{
            position: "fixed",
            inset: 0,
            zIndex: 45,
          }}
        >
          <div
            className="tactile-card"
            onClick={(e) => e.stopPropagation()}
            style={{
              position: "fixed",
              left: Math.max(8, Math.min(contextMenu.x, (typeof window !== "undefined" ? window.innerWidth : 380) - 146)),
              top: Math.max(8, Math.min(contextMenu.y, (typeof window !== "undefined" ? window.innerHeight : 640) - 96)),
              width: 138,
              padding: 5,
              display: "flex",
              flexDirection: "column",
              gap: 4,
              zIndex: 46,
            }}
          >
            <button
              type="button"
              className="tactile-btn"
              style={{ justifyContent: "flex-start", padding: "6px 10px", fontSize: 12 }}
              onClick={() => {
                if (contextMenu.kind === "personal") {
                  setEditorShared(null);
                  setEditorTask(contextMenu.task);
                } else {
                  setEditorTask(null);
                  setEditorShared(contextMenu.shared);
                }
                setContextMenu(null);
              }}
            >
              Düzenle
            </button>
            <button
              type="button"
              className="tactile-btn friends"
              style={{ justifyContent: "flex-start", padding: "6px 10px", fontSize: 12 }}
              onClick={() => {
                if (contextMenu.kind === "personal") {
                  const id = contextMenu.task.id;
                  setContextMenu(null);
                  invoke<DesktopLocalState>("archive_task", { taskId: id })
                    .then((s) => {
                      setState(s);
                      showIsland("Görev arşivlendi.", "CALM", "var(--card-border)", 2200);
                    })
                    .catch((err) => showIsland(String(err), "EMPATHETIC", "var(--amber-edge)", 3500));
                } else {
                  setDeleteSharedTarget(contextMenu.shared);
                  setContextMenu(null);
                }
              }}
            >
              Sil
            </button>
          </div>
        </div>
      )}

      {/* TASK / SHARED EDITOR MODAL */}
      {(editorTask || editorShared) && state && (
        <TaskEditorModal
          key={
            editorShared
              ? `shared-${editorShared.item.id}`
              : editorTask === "NEW"
              ? "new"
              : `task-${editorTask?.id}`
          }
          editingTask={editorTask && editorTask !== "NEW" ? editorTask : null}
          editingShared={editorShared}
          defaultType={activeTabIdx === 1 ? "DAILY_ROUTINE" : "ONE_TIME"}
          state={state}
          isSignedIn={isSupabaseAuthed}
          acceptedFriends={friendsSplit.accepted}
          onClose={() => {
            setEditorTask(null);
            setEditorShared(null);
          }}
          onRequestDeleteShared={(shared) => {
            setEditorShared(null);
            setDeleteSharedTarget(shared);
          }}
          onError={(msg) => showIsland(msg, "EMPATHETIC", "var(--amber-edge)", 3500)}
          onSaved={(s) => {
            setState(s);
            setEditorTask(null);
            setEditorShared(null);
          }}
        />
      )}
    </div>
    </div>
  );
};

const DailyEnergyBar: React.FC<{
  todayScore: number;
  dailyTarget: number;
  isDark: boolean;
  onClick: () => void;
}> = React.memo(({ todayScore, dailyTarget, isDark, onClick }) => {
  const safeTarget = Math.max(1, dailyTarget);
  const rawFraction = todayScore / safeTarget;
  const progress = Math.max(0, Math.min(1, rawFraction));
  const percent = Math.round(rawFraction * 100);
  const isCompleted = todayScore >= safeTarget;
  const remaining = Math.max(0, safeTarget - todayScore);

  const barFill = isCompleted ? "var(--routines-fill)" : "var(--amber-fill)";
  const barEdge = isCompleted ? "var(--routines-edge)" : "var(--card-edge)";
  const borderColor = isCompleted ? "var(--routines-edge)" : "var(--card-border)";

  return (
    <div style={{ padding: "8px 12px 2px" }}>
      <div
        className="energy-bar-btn"
        onClick={onClick}
        title="Performans detaylarını aç"
        style={{
          border: `1.5px solid ${borderColor}`,
          boxShadow: `0 3.5px 0 0 ${barEdge}`,
        }}
      >
        <div
          className="energy-bar-fill"
          style={{
            transform: `scaleX(${progress}) translateZ(0)`,
            backgroundColor: barFill,
            opacity: isDark ? 0.24 : 0.2,
            pointerEvents: "none",
          }}
        />
        <div
          className="energy-bar-fill"
          style={{
            top: "auto",
            height: 3,
            transform: `scaleX(${progress}) translateZ(0)`,
            backgroundColor: barFill,
            pointerEvents: "none",
          }}
        />
        <div
          style={{
            position: "relative",
            zIndex: 1,
            display: "flex",
            alignItems: "center",
            justifyContent: "space-between",
            padding: "7px 10px",
          }}
        >
          <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
            <IconBolt size={15} color={barFill} />
            <span style={{ fontSize: 12.5, fontWeight: 800, color: "var(--on-surface)" }}>
              {todayScore} / {dailyTarget}
            </span>
          </div>
          <div style={{ display: "flex", alignItems: "center", gap: 4 }}>
            {isCompleted ? (
              <>
                <IconCheck size={13} color="var(--routines-fill)" />
                <span style={{ fontSize: 11.5, fontWeight: 800, color: "var(--routines-fill)" }}>
                  %{percent}
                </span>
              </>
            ) : (
              <span style={{ fontSize: 11, fontWeight: 700, color: "var(--on-muted)" }}>
                %{percent} • {remaining} kaldı
              </span>
            )}
            <IconChevronRight
              size={14}
              color={isCompleted ? "var(--routines-fill)" : "var(--on-muted)"}
            />
          </div>
        </div>
      </div>
    </div>
  );
});

const OdakPanel: React.FC<{
  focusTaskLink: TaskDto | null;
  activeFocus: ActiveFocusSession | null;
  focusRemainingSec: number;
  fmtSec: (s: number) => string;
  hasPlayingAudio: boolean;
  focusMinInput: string;
  breakMinInput: string;
  cyclesInput: string;
  customSoundLabel: string | null;
  focusPreferences: DesktopLocalState["payload"]["preferences"]["focusPreferences"] | null;
  paused: boolean;
  onClearLinkedTask: () => void;
  onChangeFocusMin: (v: string) => void;
  onChangeBreakMin: (v: string) => void;
  onChangeCycles: (v: string) => void;
  onStopAudio: () => void;
  onStateUpdate: (s: DesktopLocalState) => void;
  onCompleteLinkedFocus: (session: ActiveFocusSession) => void;
}> = React.memo(
  ({
    focusTaskLink,
    activeFocus,
    focusRemainingSec,
    fmtSec,
    hasPlayingAudio,
    focusMinInput,
    breakMinInput,
    cyclesInput,
    customSoundLabel,
    focusPreferences,
    paused,
    onClearLinkedTask,
    onChangeFocusMin,
    onChangeBreakMin,
    onChangeCycles,
    onStopAudio,
    onStateUpdate,
    onCompleteLinkedFocus,
  }) => {
    const startPreset = async (minutes: number) => {
      const s = await invoke<DesktopLocalState>("start_focus_session", {
        focusMinutes: minutes,
        breakMinutes: 0,
        totalCycles: 1,
        taskId: focusTaskLink?.id ?? null,
        taskTitle: focusTaskLink?.title ?? null,
        preTensionScore: focusTaskLink?.resistanceScore ?? null,
      });
      onStateUpdate(s);
    };

    return (
      <>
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
              {focusTaskLink
                ? focusTaskLink.title
                : "Görevler veya Rutinler'den Başla ile bağlayabilirsin."}
            </div>
          </div>
          {focusTaskLink && !activeFocus && (
            <button
              className="tactile-btn"
              style={{ padding: "4px 8px", fontSize: 11 }}
              onClick={onClearLinkedTask}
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
            <KokinaMascot
              mood={focusRemainingSec === 0 ? "PROUD" : "FOCUSED"}
              size={60}
              paused={paused}
            />
            <div style={{ fontSize: 32, fontWeight: 900, color: "var(--amber-fill)" }}>
              {focusRemainingSec === 0 ? "Süre Doldu" : fmtSec(focusRemainingSec)}
            </div>

            {hasPlayingAudio && (
              <button className="tactile-btn" style={{ width: "100%" }} onClick={onStopAudio}>
                Sesi Sustur
              </button>
            )}

            <div style={{ display: "flex", gap: 8, width: "100%" }}>
              {focusRemainingSec > 0 && (
                <button
                  className="tactile-btn"
                  style={{ flex: 1 }}
                  onClick={() => invoke<DesktopLocalState>("toggle_focus_pause").then(onStateUpdate)}
                >
                  {activeFocus.isPaused ? "Devam Et" : "Duraklat"}
                </button>
              )}
              {focusRemainingSec === 0 &&
                ((activeFocus.phase === "FOCUS" && activeFocus.breakMinutes > 0) ||
                  (activeFocus.phase === "BREAK" &&
                    activeFocus.currentCycle < activeFocus.totalCycles)) && (
                  <button
                    className="tactile-btn routines"
                    style={{ flex: 1 }}
                    onClick={() => {
                      onStopAudio();
                      invoke<DesktopLocalState>("advance_focus_phase").then(onStateUpdate);
                    }}
                  >
                    {activeFocus.phase === "FOCUS" ? "Molaya Geç" : "Sonraki Döngü"}
                  </button>
                )}
              <button
                className="tactile-btn"
                style={{ flex: 1 }}
                onClick={() => {
                  onStopAudio();
                  invoke<DesktopLocalState>("stop_focus_session").then(onStateUpdate);
                }}
              >
                Durdur
              </button>
            </div>

            {activeFocus.taskId && (
              <button
                className="tactile-btn amber"
                style={{ width: "100%" }}
                onClick={() => onCompleteLinkedFocus(activeFocus)}
              >
                Görevi Tamamla (Kör Değerlendirme)
              </button>
            )}
          </div>
        ) : (
          <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 10 }}>
            <div style={{ fontSize: 12, fontWeight: 800, color: "var(--on-surface)" }}>
              Hazır Başlangıç
            </div>
            <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
              {[
                [5, 25],
                [45, 60],
              ].map((row, rowIdx) => (
                <div key={rowIdx} style={{ display: "flex", gap: 8 }}>
                  {row.map((presetMin) => (
                    <button
                      key={presetMin}
                      className="tactile-btn amber"
                      style={{ flex: 1 }}
                      onClick={() => void startPreset(presetMin)}
                    >
                      <IconPlay size={13} color="var(--on-amber)" />
                      {presetMin} dk Başla
                    </button>
                  ))}
                </div>
              ))}
              <button
                className="tactile-btn amber"
                style={{ width: "100%" }}
                onClick={() => void startPreset(90)}
              >
                <IconPlay size={13} color="var(--on-amber)" />
                90 dk Başla
              </button>
            </div>

            <div style={{ fontSize: 12, fontWeight: 800, color: "var(--on-surface)", marginTop: 4 }}>
              Özel Odak Ayarı
            </div>
            <div style={{ display: "flex", gap: 6 }}>
              <div style={{ flex: 1 }}>
                <div style={{ fontSize: 11, color: "var(--on-muted)", marginBottom: 3 }}>Odak (dk)</div>
                <input
                  className="field"
                  type="number"
                  min={1}
                  max={240}
                  value={focusMinInput}
                  onChange={(e) => onChangeFocusMin(e.target.value)}
                />
              </div>
              <div style={{ flex: 1 }}>
                <div style={{ fontSize: 11, color: "var(--on-muted)", marginBottom: 3 }}>Mola (dk)</div>
                <input
                  className="field"
                  type="number"
                  min={0}
                  max={60}
                  value={breakMinInput}
                  onChange={(e) => onChangeBreakMin(e.target.value)}
                />
              </div>
              <div style={{ flex: 1 }}>
                <div style={{ fontSize: 11, color: "var(--on-muted)", marginBottom: 3 }}>Döngü</div>
                <input
                  className="field"
                  type="number"
                  min={1}
                  max={12}
                  value={cyclesInput}
                  onChange={(e) => onChangeCycles(e.target.value)}
                />
              </div>
            </div>

            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
              <div
                style={{
                  display: "flex",
                  alignItems: "center",
                  gap: 6,
                  flex: 1,
                  minWidth: 0,
                  fontSize: 11.5,
                  color: "var(--on-muted)",
                }}
              >
                <IconBell size={14} color="var(--amber-fill)" />
                <span style={{ overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                  {customSoundLabel || "Yerleşik yumuşak çan"}
                </span>
              </div>
              <button
                className="tactile-btn"
                style={{ padding: "5px 8px" }}
                onClick={async () => {
                  const selected = await openDialog({
                    multiple: false,
                    filters: [{ name: "Ses", extensions: ["mp3", "wav", "ogg", "m4a"] }],
                  });
                  if (typeof selected === "string" && focusPreferences) {
                    const label = selected.split(/[\\/]/).pop() ?? "Özel ses";
                    const updated = await invoke<DesktopLocalState>("update_focus_preferences", {
                      prefs: { ...focusPreferences, customSoundUri: selected, customSoundLabel: label },
                    });
                    onStateUpdate(updated);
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
                if (focusPreferences) {
                  await invoke("update_focus_preferences", {
                    prefs: {
                      ...focusPreferences,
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
                onStateUpdate(s);
              }}
            >
              <IconPlay size={14} color="var(--on-amber)" />
              Odağı Başlat ({focusMinInput} dk)
            </button>
          </div>
        )}
      </>
    );
  }
);

const TaskListSection: React.FC<{
  isOffDay: boolean;
  today: string;
  weeklyFocusTask: TaskDto | null;
  pendingTasks: TaskDto[];
  handledTasks: TaskDto[];
  sharedItems: ResolvedSharedItem[];
  sharedAccent: "tasks" | "routines";
  latestTodayLogByTask: Map<number, any>;
  spinTrigger: number;
  paused: boolean;
  onStart: (t: TaskDto) => void;
  onTick: (t: TaskDto) => void;
  onSkip: (t: TaskDto) => void;
  onEdit: (t: TaskDto) => void;
  onSetSharedStatus: (s: ResolvedSharedItem, status: "done" | "skipped" | null) => void;
  onDeleteShared: (s: ResolvedSharedItem) => void;
  onContextMenuTask: (e: React.MouseEvent, t: TaskDto) => void;
  onContextMenuShared: (e: React.MouseEvent, s: ResolvedSharedItem) => void;
}> = React.memo(({
  isOffDay,
  today,
  weeklyFocusTask,
  pendingTasks,
  handledTasks,
  sharedItems,
  sharedAccent,
  latestTodayLogByTask,
  spinTrigger,
  paused,
  onStart,
  onTick,
  onSkip,
  onEdit,
  onSetSharedStatus,
  onDeleteShared,
  onContextMenuTask,
  onContextMenuShared,
}) => {
  const pendingShared = sharedItems.filter((s) => !s.myHandled);
  const handledShared = sharedItems.filter(
    (s) =>
      s.myHandled &&
      (s.item.itemType === "routine" || !s.myLoggedDateKey || s.myLoggedDateKey === today)
  );
  const accentBtnClass = sharedAccent === "routines" ? "routines" : "tasks";
  const onAccentColor = sharedAccent === "routines" ? "var(--on-routines)" : "var(--on-tasks)";

  return (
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
        <IconSleepZz size={16} color="#FFFFFF" />
        <span>Düşük enerji modu açık • Yalnızca hafif Off-Day adımları gösteriliyor.</span>
      </div>
    )}

    {weeklyFocusTask && (
      <div
        className="tactile-card"
        onContextMenu={(e) => onContextMenuTask(e, weeklyFocusTask)}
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
              <IconPlay size={13} color="var(--on-amber)" />
              Başla
            </button>
            <button className="tactile-btn" style={{ flex: 1 }} onClick={() => onTick(weeklyFocusTask)}>
              <IconCheck size={13} />
              Tik
            </button>
            <button className="tactile-btn" onClick={() => onSkip(weeklyFocusTask)}>
              Pas
            </button>
          </div>
        )}
      </div>
    )}

    {pendingShared.map((shared) => (
      <div
        key={`shared-${shared.item.id}`}
        className="tactile-card"
        onContextMenu={(e) => onContextMenuShared(e, shared)}
      >
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8, marginBottom: 8 }}>
          <span
            onClick={() => onDeleteShared(shared)}
            title="Sağ tık: düzenle / sil"
            style={{ fontWeight: 700, fontSize: 13.5, flex: 1, cursor: "pointer" }}
          >
            {shared.item.title}
          </span>
          <MiniPartnerKokina
            isLit={shared.partnerCompleted}
            size={24}
            title={
              shared.partnerCompleted
                ? `${shared.partnerDisplayName} tamamladı`
                : `${shared.partnerDisplayName} henüz tamamlamadı`
            }
          />
        </div>
        <div style={{ display: "flex", gap: 8 }}>
          <button
            type="button"
            className={`tactile-btn ${accentBtnClass}`}
            style={{ flex: 1 }}
            onClick={() => onSetSharedStatus(shared, "done")}
          >
            <IconCheck size={13} color={onAccentColor} />
            Tik
          </button>
          <button
            type="button"
            className="tactile-btn"
            style={{ flex: 1 }}
            onClick={() => onSetSharedStatus(shared, "skipped")}
          >
            Pas
          </button>
        </div>
      </div>
    ))}

    {pendingTasks.length === 0 && !weeklyFocusTask && pendingShared.length === 0 ? (
      <div className="tactile-card" style={{ textAlign: "center", padding: "20px 14px" }}>
        <KokinaMascot
          mood={handledTasks.length > 0 || handledShared.length > 0 ? "PROUD" : isOffDay ? "SLEEPY" : "CALM"}
          size={58}
          spinTrigger={spinTrigger}
          paused={paused}
        />
        <div style={{ fontSize: 12.5, color: "var(--on-muted)", marginTop: 8 }}>
          {handledTasks.length > 0 || handledShared.length > 0
            ? "Bugünkü liste tamam, zihnin rahat."
            : isOffDay
            ? "Off-Day için işaretli adım yok."
            : "Bugün için sakin bir alan; + ile yeni adım ekle."}
        </div>
      </div>
    ) : (
      pendingTasks.map((task) => (
        <div key={task.id} className="tactile-card" onContextMenu={(e) => onContextMenuTask(e, task)}>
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
                    <IconSleepZz size={11} color="#FFFFFF" />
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
              <IconPlay
                size={13}
                color={task.type === "ONE_TIME" ? "var(--on-tasks)" : "var(--on-routines)"}
              />
              Başla
            </button>
            <button className="tactile-btn" style={{ flex: 1 }} onClick={() => onTick(task)}>
              <IconCheck size={13} />
              Tik
            </button>
          </div>
        </div>
      ))
    )}

    {(handledTasks.length > 0 || handledShared.length > 0) && (
      <>
        <div style={{ fontSize: 11.5, fontWeight: 700, color: "var(--on-muted)", marginTop: 4 }}>
          Bugün Kaydedilenler
        </div>
        {handledShared.map((shared) => (
          <div
            key={`hs-${shared.item.id}`}
            onClick={() => onSetSharedStatus(shared, null)}
            onContextMenu={(e) => onContextMenuShared(e, shared)}
            title="Tıkla: geri al • Sağ tık: düzenle / sil"
            style={{
              padding: "8px 10px",
              borderRadius: 10,
              background: "var(--surface-var)",
              opacity: 0.72,
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              gap: 10,
              cursor: "pointer",
            }}
          >
            <div style={{ minWidth: 0, flex: 1 }}>
              <div style={{ fontSize: 12.5, fontWeight: 600 }}>{shared.item.title}</div>
              <div style={{ fontSize: 11, color: "var(--on-muted)" }}>
                {shared.mySkipped ? "Bugün pas" : "Tamamlandı"}
              </div>
            </div>
            <MiniPartnerKokina isLit={shared.partnerCompleted} size={22} />
          </div>
        ))}
        {handledTasks.map((task) => {
          const log = latestTodayLogByTask.get(task.id);
          return (
            <div
              key={`h-${task.id}`}
              onContextMenu={(e) => onContextMenuTask(e, task)}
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
});

const FriendsPanel: React.FC<{
  isSignedIn: boolean;
  myCode: string;
  acceptedFriends: ResolvedFriend[];
  incomingRequests: ResolvedFriend[];
  outgoingRequests: ResolvedFriend[];
  currentDateKey: string;
  currentHour: number;
  nowMs: number;
  syncBusy: boolean;
  friendCodeInput: string;
  onChangeFriendCode: (val: string) => void;
  onAddFriend: () => void;
  onRespondRequest: (friendshipId: string, accept: boolean) => void;
  onRemoveFriend: (friendshipId: string) => void;
  onCopyMyCode: (code: string) => void;
  onOpenSettings: () => void;
  paused: boolean;
}> = React.memo(({
  isSignedIn,
  myCode,
  acceptedFriends,
  incomingRequests,
  outgoingRequests,
  currentDateKey,
  currentHour,
  nowMs,
  syncBusy,
  friendCodeInput,
  onChangeFriendCode,
  onAddFriend,
  onRespondRequest,
  onRemoveFriend,
  onCopyMyCode,
  onOpenSettings,
  paused,
}) => {
  if (!isSignedIn) {
    return (
      <div className="tactile-card" style={{ textAlign: "center", padding: "18px 14px", display: "flex", flexDirection: "column", alignItems: "center", gap: 10 }}>
        <KokinaMascot mood="CALM" size={56} paused={paused} />
        <div style={{ fontSize: 12.5, color: "var(--on-muted)", lineHeight: 1.4 }}>
          Arkadaşlarınla günlük enerjini ve ortak adımlarını paylaşmak için hesabına giriş yap.
        </div>
        <button className="tactile-btn friends" style={{ width: "100%" }} onClick={onOpenSettings}>
          Hesaba Giriş Yap
        </button>
      </div>
    );
  }

  const formattedMyCode = myCode ? formatFriendCode(myCode) : "";

  return (
    <>
      <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 8 }}>
        {formattedMyCode && (
          <button
            type="button"
            onClick={() => onCopyMyCode(formattedMyCode)}
            style={{
              display: "flex",
              justifyContent: "space-between",
              alignItems: "center",
              width: "100%",
              padding: "7px 10px",
              borderRadius: 10,
              background: "var(--surface-var)",
              border: "1.5px solid var(--card-border)",
              color: "var(--on-surface)",
              cursor: "pointer",
              textAlign: "left",
            }}
          >
            <div>
              <div style={{ fontSize: 10, color: "var(--on-muted)" }}>Kokina Kodun (kopyalamak için tıkla)</div>
              <div style={{ fontSize: 14, fontWeight: 800, letterSpacing: 1 }}>{formattedMyCode}</div>
            </div>
            <span style={{ fontSize: 11, fontWeight: 700, color: "var(--friends-fill)" }}>Kopyala</span>
          </button>
        )}

        <div style={{ display: "flex", gap: 6 }}>
          <input
            className="field"
            style={{ flex: 1 }}
            placeholder="Arkadaş Kodu Gir (XXX-XXX)"
            value={friendCodeInput}
            onChange={(e) => onChangeFriendCode(formatFriendCode(e.target.value))}
          />
          <button
            className="tactile-btn friends"
            disabled={syncBusy || normalizeFriendCode(friendCodeInput).length !== 6}
            onClick={onAddFriend}
          >
            Ekle
          </button>
        </div>
      </div>

      {(incomingRequests.length > 0 || outgoingRequests.length > 0) && (
        <div className="tactile-card" style={{ display: "flex", flexDirection: "column", gap: 6 }}>
          {incomingRequests.length > 0 && (
            <>
              <div style={{ fontSize: 11.5, fontWeight: 700 }}>Gelen İstekler</div>
              {incomingRequests.map((req) => (
                <div
                  key={req.friendshipId}
                  style={{
                    display: "flex",
                    justifyContent: "space-between",
                    alignItems: "center",
                    padding: "6px 8px",
                    borderRadius: 9,
                    background: "var(--surface-var)",
                    border: "1px solid var(--card-border)",
                    gap: 6,
                  }}
                >
                  <div style={{ minWidth: 0 }}>
                    <div style={{ fontSize: 12, fontWeight: 700 }}>{req.displayName}</div>
                    {req.friendCode && (
                      <div style={{ fontSize: 10, color: "var(--on-muted)" }}>{req.friendCode}</div>
                    )}
                  </div>
                  <div style={{ display: "flex", gap: 5 }}>
                    <button
                      type="button"
                      title="Kabul Et"
                      disabled={syncBusy}
                      onClick={() => onRespondRequest(req.friendshipId, true)}
                      style={{
                        width: 28,
                        height: 28,
                        borderRadius: 7,
                        border: "1.5px solid var(--routines-edge)",
                        background: "var(--routines-fill)",
                        color: "var(--on-routines)",
                        display: "inline-flex",
                        alignItems: "center",
                        justifyContent: "center",
                        cursor: "pointer",
                      }}
                    >
                      <IconCheck size={14} color="var(--on-routines)" />
                    </button>
                    <button
                      type="button"
                      title="Reddet"
                      disabled={syncBusy}
                      onClick={() => onRespondRequest(req.friendshipId, false)}
                      style={{
                        width: 28,
                        height: 28,
                        borderRadius: 7,
                        border: "1.5px solid var(--card-border)",
                        background: "var(--card)",
                        color: "var(--on-muted)",
                        display: "inline-flex",
                        alignItems: "center",
                        justifyContent: "center",
                        cursor: "pointer",
                      }}
                    >
                      <IconClose size={13} color="var(--on-muted)" />
                    </button>
                  </div>
                </div>
              ))}
            </>
          )}

          {outgoingRequests.length > 0 && (
            <>
              <div style={{ fontSize: 11, fontWeight: 700, color: "var(--on-muted)" }}>Gönderilen İstekler</div>
              {outgoingRequests.map((req) => (
                <div
                  key={req.friendshipId}
                  style={{
                    display: "flex",
                    justifyContent: "space-between",
                    alignItems: "center",
                    padding: "5px 8px",
                    borderRadius: 8,
                    background: "var(--surface-var)",
                    fontSize: 11,
                    color: "var(--on-muted)",
                  }}
                >
                  <span>{req.displayName} • Onay bekliyor</span>
                  <button
                    type="button"
                    title="İsteği İptal Et"
                    onClick={() => onRespondRequest(req.friendshipId, false)}
                    style={{ background: "none", border: "none", cursor: "pointer", color: "var(--on-muted)" }}
                  >
                    <IconClose size={12} />
                  </button>
                </div>
              ))}
            </>
          )}
        </div>
      )}

      {acceptedFriends.length === 0 ? (
        <div className="tactile-card" style={{ textAlign: "center", padding: "18px 14px" }}>
          <KokinaMascot mood="CALM" size={52} paused={paused} />
          <div style={{ fontSize: 12, color: "var(--on-muted)", marginTop: 8 }}>
            Henüz arkadaşın yok. Kokina Kodunu paylaş veya arkadaş kodu gir.
          </div>
        </div>
      ) : (
        acceptedFriends.map((fr) => {
          const stats = effectiveProfileStatsForDate(fr.profile, currentDateKey);
          const isFriendFocusing = !stats.isOffDay && isFocusActiveAt(fr.profile?.focusEndsAt, nowMs);
          const friendMood = resolveKokinaMood(
            currentHour,
            stats.dailyPoints,
            stats.dailyTarget,
            stats.isOffDay,
            isFriendFocusing,
            fr.profile?.lastActiveAt,
            fr.profile?.focusEndsAt,
            nowMs
          );
          const rawFraction = stats.dailyPoints / Math.max(1, stats.dailyTarget);
          const barPct = Math.max(0, Math.min(1, rawFraction));
          const pctLabel = Math.round(rawFraction * 100);
          const done = stats.dailyPoints >= stats.dailyTarget;

          return (
            <div
              key={fr.friendshipId}
              className="tactile-card"
              style={{
                display: "flex",
                alignItems: "center",
                gap: 10,
                ...(isFriendFocusing
                  ? {
                      borderColor: "var(--amber-edge)",
                      boxShadow: "0 3.5px 0 var(--amber-edge)",
                    }
                  : {}),
              }}
            >
              <KokinaMascot mood={friendMood} size={44} paused={paused} />
              <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column", gap: 6 }}>
                <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 6 }}>
                  <div style={{ display: "flex", alignItems: "center", gap: 6, minWidth: 0 }}>
                    <span style={{ fontSize: 13, fontWeight: 700, overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>
                      {fr.displayName}
                    </span>
                    {isFriendFocusing && (
                      <span
                        style={{
                          fontSize: 9.5,
                          fontWeight: 800,
                          padding: "1px 6px",
                          borderRadius: 6,
                          background: "var(--amber-fill)",
                          color: "var(--on-amber)",
                          border: "1.5px solid var(--amber-edge)",
                          whiteSpace: "nowrap",
                        }}
                      >
                        Odakta
                      </span>
                    )}
                  </div>
                  <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                    {!stats.isOffDay && (
                      <span
                        style={{
                          fontSize: 11,
                          fontWeight: 800,
                          color: done ? "var(--routines-fill)" : "var(--on-muted)",
                        }}
                      >
                        {stats.dailyPoints} / {stats.dailyTarget}
                      </span>
                    )}
                    <button
                      type="button"
                      title="Arkadaşlıktan Çıkar"
                      disabled={syncBusy}
                      onClick={() => onRemoveFriend(fr.friendshipId)}
                      style={{
                        background: "none",
                        border: "none",
                        color: "var(--on-muted)",
                        cursor: "pointer",
                        padding: 2,
                        opacity: 0.65,
                        display: "inline-flex",
                      }}
                    >
                      <IconClose size={12} />
                    </button>
                  </div>
                </div>

                {stats.isOffDay ? (
                  <div
                    style={{
                      display: "inline-flex",
                      alignItems: "center",
                      gap: 5,
                      alignSelf: "flex-start",
                      padding: "3px 8px",
                      borderRadius: 7,
                      background: "var(--offday-fill)",
                      border: "1px solid var(--offday-edge)",
                      color: "var(--on-offday)",
                      fontSize: 11,
                      fontWeight: 700,
                    }}
                  >
                    <IconSleepZz size={12} color="#FFFFFF" />
                    Off-Day'de
                  </div>
                ) : (
                  <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                    <div
                      style={{
                        flex: 1,
                        height: 8,
                        borderRadius: 5,
                        background: "var(--surface-var)",
                        border: "1px solid var(--card-border)",
                        overflow: "hidden",
                      }}
                    >
                      <div
                        style={{
                          width: "100%",
                          height: "100%",
                          transformOrigin: "left center",
                          transform: `scaleX(${barPct}) translateZ(0)`,
                          background: done ? "var(--routines-fill)" : "var(--amber-fill)",
                          transition: "transform 360ms cubic-bezier(0.22, 1, 0.36, 1)",
                        }}
                      />
                    </div>
                    <span
                      style={{
                        fontSize: 10.5,
                        fontWeight: 800,
                        color: done ? "var(--routines-fill)" : "var(--on-muted)",
                      }}
                    >
                      %{pctLabel}
                    </span>
                  </div>
                )}
              </div>
            </div>
          );
        })
      )}
    </>
  );
});

const TaskEditorModal: React.FC<{
  editingTask: TaskDto | null;
  editingShared?: ResolvedSharedItem | null;
  defaultType: TaskType;
  state: DesktopLocalState;
  isSignedIn: boolean;
  acceptedFriends: ResolvedFriend[];
  onClose: () => void;
  onRequestDeleteShared?: (shared: ResolvedSharedItem) => void;
  onError?: (msg: string) => void;
  onSaved: (s: DesktopLocalState) => void;
}> = ({
  editingTask,
  editingShared = null,
  defaultType,
  state,
  isSignedIn,
  acceptedFriends,
  onClose,
  onRequestDeleteShared,
  onError,
  onSaved,
}) => {
  const isSharedEdit = Boolean(editingShared);
  const [title, setTitle] = useState(editingShared?.item.title ?? editingTask?.title ?? "");
  const [taskType, setTaskType] = useState<TaskType>(
    editingShared
      ? editingShared.item.itemType === "routine"
        ? "DAILY_ROUTINE"
        : "ONE_TIME"
      : editingTask?.type ?? defaultType
  );
  const [saving, setSaving] = useState(false);
  const [selectedFriend, setSelectedFriend] = useState<ResolvedFriend | null>(null);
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
          {isSharedEdit
            ? `Ortak Öğeyi Düzenle (${editingShared?.partnerDisplayName ?? ""})`
            : editingTask
            ? "Görevi Düzenle"
            : "Yeni Görev / Rutin"}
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

        {!editingTask && !isSharedEdit && isSignedIn && (
          <div>
            <div style={{ fontSize: 11.5, color: "var(--on-muted)", marginBottom: 4 }}>Paylaşım</div>
            <div style={{ display: "flex", gap: 5, overflowX: "auto", paddingBottom: 2 }}>
              <button
                className={`tactile-btn ${selectedFriend === null ? "amber" : ""}`}
                style={{ fontSize: 11, padding: "5px 9px", whiteSpace: "nowrap" }}
                onClick={() => setSelectedFriend(null)}
              >
                Sadece Ben
              </button>
              {acceptedFriends.map((fr) => (
                <button
                  key={fr.partnerId}
                  className={`tactile-btn ${selectedFriend?.partnerId === fr.partnerId ? "routines" : ""}`}
                  style={{ fontSize: 11, padding: "5px 9px", whiteSpace: "nowrap" }}
                  onClick={() => setSelectedFriend(fr)}
                >
                  {fr.displayName}
                </button>
              ))}
            </div>
          </div>
        )}

        {!isSharedEdit && (
          <>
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
        </>
        )}

        <div style={{ display: "flex", gap: 6, marginTop: 4 }}>
          {isSharedEdit && editingShared && onRequestDeleteShared && (
            <button
              className="tactile-btn friends"
              disabled={saving}
              onClick={() => onRequestDeleteShared(editingShared)}
            >
              Sil
            </button>
          )}
          {editingTask && (
            <button
              className="tactile-btn"
              disabled={saving}
              onClick={async () => {
                const s = await invoke<DesktopLocalState>("archive_task", { taskId: editingTask.id });
                onSaved(s);
              }}
            >
              Arşivle
            </button>
          )}
          <button className="tactile-btn" style={{ flex: 1 }} disabled={saving} onClick={onClose}>
            Vazgeç
          </button>
          <button
            className="tactile-btn amber"
            style={{ flex: 1 }}
            disabled={saving || !title.trim()}
            onClick={async () => {
              setSaving(true);
              try {
                if (editingShared) {
                  const s = await invoke<DesktopLocalState>("update_shared_item", {
                    itemId: editingShared.item.id,
                    title,
                    itemType: taskType === "DAILY_ROUTINE" ? "routine" : "task",
                  });
                  onSaved(s);
                  return;
                }
                if (!editingTask && selectedFriend) {
                  const s = await invoke<DesktopLocalState>("create_shared_item", {
                    title,
                    itemType: taskType === "DAILY_ROUTINE" ? "routine" : "task",
                    partnerId: selectedFriend.partnerId,
                    friendshipId: selectedFriend.friendshipId,
                  });
                  onSaved(s);
                  return;
                }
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
              } catch (err) {
                onError?.(String(err));
              } finally {
                setSaving(false);
              }
            }}
          >
            {saving ? "Kaydediliyor..." : "Kaydet"}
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
