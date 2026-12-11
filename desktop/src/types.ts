export type TaskType = "ONE_TIME" | "DAILY_ROUTINE";
export type LogStatus = "COMPLETED" | "SKIPPED";
export type SkipReason = "FATIGUE" | "ANXIETY_TENSION" | "OVERWHELMED" | "NO_TIME";
export type ThemeMode = "DARK" | "LIGHT";
export type HabitTrackingMode = "AUTO" | "ALWAYS_ASK" | "OFF";
export type FocusPhase = "FOCUS" | "BREAK";
export type WidgetLayerMode = "DESKTOP_PINNED" | "ALWAYS_ON_TOP";
export type KokinaMood = "CALM" | "PROUD" | "FOCUSED" | "SLEEPY" | "EMPATHETIC" | "ROTTEN";

export interface TaskDto {
  id: number;
  title: string;
  type: TaskType;
  resistanceScore: number;
  smallestFirstStep?: string | null;
  isOffDayTask: boolean;
  isWeeklyFocus: boolean;
  isArchived: boolean;
  createdAt: number;
  updatedAt: number;
}

export interface TaskLogDto {
  id: number;
  taskId: number;
  taskTitleSnapshot: string;
  taskTypeSnapshot: TaskType;
  dateKey: string;
  status: LogStatus;
  preTensionScore?: number | null;
  postDifficultyScore?: number | null;
  usedTimerMinutes?: number | null;
  skipReason?: SkipReason | null;
  loggedAt: number;
}

export interface PendingEvaluationItem {
  taskId: number;
  completedAtMillis: number;
  preResistanceSnapshot: number;
  dateKey: string;
}

export interface RoutineReminderConfig {
  enabled: boolean;
  hour: number;
  minute: number;
  followUpOffsetHours: number;
}

export interface FocusPreferences {
  defaultFocusMinutes: number;
  defaultBreakMinutes: number;
  defaultCycles: number;
  vibrationEnabled: boolean;
  customSoundUri?: string | null;
  customSoundLabel?: string | null;
}

export interface ActiveFocusSession {
  taskId?: number | null;
  taskTitle?: string | null;
  preTensionScore?: number | null;
  focusMinutes: number;
  breakMinutes: number;
  totalCycles: number;
  currentCycle: number;
  phase: FocusPhase;
  endTimeMillis: number;
  isPaused: boolean;
  pausedRemainingSeconds: number;
  completedTriggered: boolean;
}

export interface KokinaSyncPreferencesDto {
  themeMode: ThemeMode;
  isOffDayMode: boolean;
  dailyScoreTarget: number;
  weeklyScoreTarget: number;
  monthlyScoreTarget: number;
  yearlyScoreTarget: number;
  routineReminders: Record<string, RoutineReminderConfig>;
  routineTrackingModes: Record<string, HabitTrackingMode>;
  graduatedNotifiedTaskIds: number[];
  focusPreferences: FocusPreferences;
  updatedAtMillis: number;
}

export interface KokinaSyncPayload {
  schemaVersion: number;
  exportedAtEpochMs: number;
  appVersionName: string;
  tasks: TaskDto[];
  taskLogs: TaskLogDto[];
  preferences: KokinaSyncPreferencesDto;
  pendingEvaluations: PendingEvaluationItem[];
  itemUpdatedAtMillis: Record<string, number>;
  deletedTaskIds: Record<string, number>;
}

export interface SyncConfig {
  token: string;
  gistId: string;
  lastSyncedAtMillis: number;
  lastSyncStatus: string;
  lastEtag?: string | null;
}

export interface WidgetWindowConfig {
  visible: boolean;
  x?: number | null;
  y?: number | null;
  locked: boolean;
  layerMode: WidgetLayerMode;
}

export interface SupabaseConfig {
  projectUrl: string;
  publishableKey: string;
  email: string;
  accessToken: string;
  refreshToken: string;
  accessTokenExpiresAtMillis: number;
  userId: string;
  deviceId: string;
  lastSyncedAtMillis: number;
  lastSyncStatus: string;
}

export interface UpdateCacheState {
  lastUpdateCheckMillis: number;
  latestReleaseTag: string;
  latestReleaseUrl: string;
  lastNotifiedReleaseTag: string;
  releaseEtag: string;
}

export interface DesktopLocalState {
  payload: KokinaSyncPayload;
  lastActiveDateKey?: string | null;
  syncConfig: SyncConfig;
  supabaseConfig: SupabaseConfig;
  realtimeConnected: boolean;
  updateCache: UpdateCacheState;
  activeFocusSession?: ActiveFocusSession | null;
  popoverPinned: boolean;
  winterSnowEnabled?: boolean | null;
  widgetTasks: WidgetWindowConfig;
  widgetRoutines: WidgetWindowConfig;
  appVersion?: string;
}

export function isWinterMonth(month1Based = new Date().getMonth() + 1): boolean {
  return month1Based === 12 || month1Based === 1 || month1Based === 2;
}

export function isNewerVersion(candidateTag: string, currentVersion: string): boolean {
  if (!candidateTag.trim() || !currentVersion.trim()) return false;
  const parse = (v: string) =>
    v
      .trim()
      .replace(/^v/i, "")
      .split("-")[0]
      .split("+")[0]
      .split(".")
      .map((p) => parseInt(p.replace(/\D/g, ""), 10) || 0);
  const a = parse(candidateTag);
  const b = parse(currentVersion);
  const len = Math.max(a.length, b.length);
  for (let i = 0; i < len; i++) {
    const va = a[i] ?? 0;
    const vb = b[i] ?? 0;
    if (va !== vb) return va > vb;
  }
  return false;
}

export interface ActionFeedbackResponse {
  state: DesktopLocalState;
  islandMessage?: string | null;
  graduatedNow: boolean;
}

export function todayDateKey(): string {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

export function scoreForLog(log: TaskLogDto, tasksById: Map<number, TaskDto>): number {
  if (log.status !== "COMPLETED") return 0;
  const fallback = Math.max(1, Math.min(10, tasksById.get(log.taskId)?.resistanceScore ?? 5));
  const pre = Math.max(1, Math.min(10, log.preTensionScore ?? fallback));
  const post = Math.max(1, Math.min(10, log.postDifficultyScore ?? pre));
  return 10 + 4 * pre + 3 * post + 2 * Math.max(0, pre - post);
}

export function evaluateHabitStatus(
  logs: TaskLogDto[],
  taskId: number,
  fallbackResistance: number
): {
  completedDays: number;
  daysSinceFirst: number;
  recent7Avg: number | null;
  hasSpike: boolean;
  isAutoGraduated: boolean;
} {
  const byDate = new Map<string, TaskLogDto>();
  for (const l of logs) {
    if (l.taskId !== taskId || l.status !== "COMPLETED") continue;
    const prev = byDate.get(l.dateKey);
    if (!prev || l.loggedAt >= prev.loggedAt) byDate.set(l.dateKey, l);
  }
  const daily = Array.from(byDate.entries()).sort((a, b) => a[0].localeCompare(b[0]));
  if (daily.length === 0) {
    return { completedDays: 0, daysSinceFirst: 0, recent7Avg: null, hasSpike: false, isAutoGraduated: false };
  }
  const firstMs = new Date(`${daily[0][0]}T00:00:00`).getTime();
  const todayMs = new Date(`${todayDateKey()}T00:00:00`).getTime();
  const daysSinceFirst = Math.max(0, Math.floor((todayMs - firstMs) / 86_400_000));
  const last7 = daily.slice(-7).map(([, l]) => Math.max(1, Math.min(10, l.postDifficultyScore ?? l.preTensionScore ?? fallbackResistance)));
  const avg = last7.reduce((a, b) => a + b, 0) / last7.length;
  const hasSpike = last7.some((s) => s >= 6);
  const isAutoGraduated = daily.length >= 14 && daysSinceFirst >= 21 && last7.length >= 7 && avg <= 4.0 && !hasSpike;
  return { completedDays: daily.length, daysSinceFirst, recent7Avg: avg, hasSpike, isAutoGraduated };
}

export function playSoftBell(): void {
  try {
    const ctx = new AudioContext();
    const now = ctx.currentTime;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = "sine";
    osc.frequency.setValueAtTime(587.33, now);
    osc.frequency.exponentialRampToValueAtTime(880, now + 0.25);
    gain.gain.setValueAtTime(0.001, now);
    gain.gain.exponentialRampToValueAtTime(0.25, now + 0.04);
    gain.gain.exponentialRampToValueAtTime(0.001, now + 1.1);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(now);
    osc.stop(now + 1.15);
  } catch {
    // Ses aygıtı yoksa sessiz geç
  }
}

export const SKIP_REASON_LABELS: Record<SkipReason, string> = {
  FATIGUE: "Yorgunluk",
  ANXIETY_TENSION: "Kaygı/Gerginlik",
  OVERWHELMED: "Gözümde Büyüdü",
  NO_TIME: "Vakit Kalmadı",
};
