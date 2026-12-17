export type TaskType = "ONE_TIME" | "DAILY_ROUTINE";
export type LogStatus = "COMPLETED" | "SKIPPED";
export type SkipReason = "FATIGUE" | "ANXIETY_TENSION" | "OVERWHELMED" | "NO_TIME";
export type ThemeMode = "DARK" | "LIGHT";
export type HabitTrackingMode = "AUTO" | "ALWAYS_ASK" | "OFF";
export type FocusPhase = "FOCUS" | "BREAK";
export type WidgetLayerMode = "DESKTOP_PINNED" | "ALWAYS_ON_TOP";
export type KokinaMood =
  | "CALM"
  | "PROUD"
  | "FOCUSED"
  | "SLEEPY"
  | "SLEEPING"
  | "NIGHT_TIRED"
  | "MORNING_FRESH"
  | "EMPATHETIC"
  | "ROTTEN";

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

export interface UserProfile {
  id: string;
  displayName: string;
  friendCode: string;
  dailyPoints?: number;
  dailyTarget?: number;
  isOffDay?: boolean;
  statsDate?: string;
  updatedAt?: string;
  lastActiveAt?: string | null;
  focusEndsAt?: string | null;
  mascotConfig?: Record<string, unknown> | null;
}

export interface EffectiveDailyStats {
  dailyPoints: number;
  dailyTarget: number;
  isOffDay: boolean;
  isCurrentDay: boolean;
}

export function effectiveProfileStatsForDate(
  profile: UserProfile | undefined | null,
  localTodayKey: string
): EffectiveDailyStats {
  const target = Math.max(1, profile?.dailyTarget ?? 150);
  const today = localTodayKey.trim();
  if (profile && today && (profile.statsDate ?? "").trim() === today) {
    return {
      dailyPoints: Math.max(0, profile.dailyPoints ?? 0),
      dailyTarget: target,
      isOffDay: Boolean(profile.isOffDay),
      isCurrentDay: true,
    };
  }
  return {
    dailyPoints: 0,
    dailyTarget: target,
    isOffDay: false,
    isCurrentDay: false,
  };
}

export const NIGHT_SLEEP_INACTIVITY_MS = 2 * 60 * 60 * 1000;

export function parseIsoTimestampMillis(raw: string | null | undefined): number | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  const ms = Date.parse(trimmed);
  return Number.isFinite(ms) ? ms : null;
}

export function isFocusActiveAt(
  focusEndsAt: string | null | undefined,
  nowMs: number = Date.now()
): boolean {
  const endsMs = parseIsoTimestampMillis(focusEndsAt);
  return endsMs !== null && endsMs > nowMs;
}

export function isInactiveForAtLeast(
  lastActiveAt: string | null | undefined,
  nowMs: number,
  thresholdMs: number
): boolean {
  const lastMs = parseIsoTimestampMillis(lastActiveAt);
  if (lastMs === null) return false;
  return nowMs - lastMs >= thresholdMs;
}

export function resolveKokinaMood(
  hourOfDay: number,
  dailyPoints: number,
  dailyTarget: number,
  isOffDay: boolean,
  isFocusActive: boolean = false,
  lastActiveAt: string | null | undefined = null,
  focusEndsAt: string | null | undefined = null,
  nowMs: number = Date.now()
): KokinaMood {
  if (isOffDay) return "SLEEPY";
  if (isFocusActive || isFocusActiveAt(focusEndsAt, nowMs)) return "FOCUSED";
  const hour = ((hourOfDay % 24) + 24) % 24;
  if (hour >= 23 || hour <= 4) {
    if (isInactiveForAtLeast(lastActiveAt, nowMs, NIGHT_SLEEP_INACTIVITY_MS)) {
      return "SLEEPING";
    }
    return "NIGHT_TIRED";
  }
  const pct = dailyTarget > 0 ? Math.floor((Math.max(0, dailyPoints) * 100) / dailyTarget) : 0;
  if (pct >= 80) return "PROUD";
  if (pct >= 30) return "FOCUSED";
  if (hour >= 5 && hour <= 11) return "MORNING_FRESH";
  return "CALM";
}

export interface FriendshipRecord {
  id: string;
  requesterId: string;
  addresseeId: string;
  status: string;
  createdAt: string;
}

export interface SharedItemRecord {
  id: string;
  ownerId: string;
  partnerId: string;
  friendshipId: string;
  title: string;
  itemType: "task" | "routine" | string;
  isArchived: boolean;
  createdAt: string;
}

export interface SharedCompletionRecord {
  id: string;
  itemId: string;
  userId: string;
  completionDate: string;
  status?: "done" | "skipped" | string;
  loggedDateKey?: string;
}

export interface SocialCacheState {
  myProfile?: UserProfile | null;
  profilesById: Record<string, UserProfile>;
  friendships: FriendshipRecord[];
  sharedItems: SharedItemRecord[];
  sharedCompletions: SharedCompletionRecord[];
  lastSyncedAtMillis: number;
}

export interface AuthSignUpResponse {
  status: "authenticated" | "otp_pending" | string;
  email: string;
  message: string;
}

export interface ResolvedFriend {
  friendshipId: string;
  partnerId: string;
  displayName: string;
  friendCode: string;
  initial: string;
  isIncoming: boolean;
  status: string;
  profile?: UserProfile;
}

export type SharedCompletionStatus = "PENDING" | "DONE" | "SKIPPED";

export interface ResolvedSharedItem {
  item: SharedItemRecord;
  partnerId: string;
  partnerDisplayName: string;
  partnerInitial: string;
  completionDateKey: string;
  myStatus: SharedCompletionStatus;
  partnerStatus: SharedCompletionStatus;
  myCompleted: boolean;
  mySkipped: boolean;
  myHandled: boolean;
  partnerCompleted: boolean;
  myLoggedDateKey: string;
}

export interface DesktopLocalState {
  payload: KokinaSyncPayload;
  lastActiveDateKey?: string | null;
  syncConfig: SyncConfig;
  supabaseConfig: SupabaseConfig;
  social?: SocialCacheState;
  realtimeConnected: boolean;
  updateCache: UpdateCacheState;
  activeFocusSession?: ActiveFocusSession | null;
  popoverPinned: boolean;
  winterSnowEnabled?: boolean | null;
  widgetTasks: WidgetWindowConfig;
  widgetRoutines: WidgetWindowConfig;
  appVersion?: string;
  launchOnStartup?: boolean;
  autostartInitialized?: boolean;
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

export const DEFAULT_SHARED_ITEM_SCORE = 45;

export function normalizeSharedItemType(raw: string): "task" | "routine" {
  const lower = raw.trim().toLowerCase();
  if (lower === "routine" || lower === "daily_routine" || lower === "dailyroutine" || lower === "rutin") {
    return "routine";
  }
  return "task";
}

export function parseSharedStatus(raw?: string | null): SharedCompletionStatus {
  if (raw == null) return "PENDING";
  return raw.trim().toLowerCase() === "skipped" ? "SKIPPED" : "DONE";
}

export const SHARED_TASK_SENTINEL_DATE = "1970-01-01";

export function normalizeFriendCode(raw: string): string {
  return raw
    .trim()
    .toUpperCase()
    .replace(/[^A-Z0-9]/g, "")
    .slice(0, 6);
}

export function formatFriendCode(raw: string): string {
  const norm = normalizeFriendCode(raw);
  if (norm.length <= 3) return norm;
  return `${norm.slice(0, 3)}-${norm.slice(3)}`;
}

export function extractInitial(name: string): string {
  const t = name.trim();
  if (!t) return "?";
  const first = t[0];
  if (first === "i") return "İ";
  if (first === "ı") return "I";
  return first.toLocaleUpperCase("tr-TR");
}

export function resolveFriendsByStatus(
  social: SocialCacheState | undefined,
  myUserId: string
): {
  accepted: ResolvedFriend[];
  incoming: ResolvedFriend[];
  outgoing: ResolvedFriend[];
} {
  if (!social || !myUserId) return { accepted: [], incoming: [], outgoing: [] };
  const accepted: ResolvedFriend[] = [];
  const incoming: ResolvedFriend[] = [];
  const outgoing: ResolvedFriend[] = [];
  const seenAccepted = new Set<string>();

  for (const f of social.friendships ?? []) {
    const isIncoming = f.addresseeId === myUserId;
    const partnerId = f.requesterId === myUserId ? f.addresseeId : f.requesterId;
    if (!partnerId || partnerId === myUserId) continue;
    const prof = social.profilesById?.[partnerId];
    const displayName = prof?.displayName?.trim() || "Kokina Kullanıcısı";
    const resolved: ResolvedFriend = {
      friendshipId: f.id,
      partnerId,
      displayName,
      friendCode: prof?.friendCode ? formatFriendCode(prof.friendCode) : "",
      initial: extractInitial(displayName),
      isIncoming,
      status: f.status,
      profile: prof,
    };
    if (f.status === "accepted") {
      if (!seenAccepted.has(partnerId)) {
        seenAccepted.add(partnerId);
        accepted.push(resolved);
      }
    } else if (f.status === "pending") {
      if (isIncoming) incoming.push(resolved);
      else outgoing.push(resolved);
    }
  }
  accepted.sort((a, b) => a.displayName.localeCompare(b.displayName, "tr"));
  return { accepted, incoming, outgoing };
}

export function resolveSharedItems(
  social: SocialCacheState | undefined,
  myUserId: string,
  itemType: "task" | "routine",
  localToday: string
): ResolvedSharedItem[] {
  if (!social || !myUserId) return [];
  const dateKey = itemType === "routine" ? localToday : SHARED_TASK_SENTINEL_DATE;
  const out: ResolvedSharedItem[] = [];
  for (const item of social.sharedItems ?? []) {
    if (item.isArchived || normalizeSharedItemType(item.itemType) !== itemType) continue;
    let partnerId = "";
    if (item.ownerId === myUserId && item.partnerId && item.partnerId !== myUserId) {
      partnerId = item.partnerId;
    } else if (item.partnerId === myUserId && item.ownerId && item.ownerId !== myUserId) {
      partnerId = item.ownerId;
    } else if (item.friendshipId) {
      const fr = (social.friendships ?? []).find((f) => f.id === item.friendshipId);
      if (fr) partnerId = fr.requesterId === myUserId ? fr.addresseeId : fr.requesterId;
    }
    if (!partnerId) {
      partnerId = item.ownerId !== myUserId ? item.ownerId : item.partnerId;
    }
    if (!partnerId) continue;

    let myRow: SharedCompletionRecord | undefined;
    let partnerRow: SharedCompletionRecord | undefined;
    for (const c of social.sharedCompletions ?? []) {
      if (c.itemId !== item.id || c.completionDate !== dateKey) continue;
      if (c.userId === myUserId) myRow = c;
      else if (c.userId === partnerId) partnerRow = c;
    }
    const myStatus = myRow ? parseSharedStatus(myRow.status ?? "done") : "PENDING";
    const partnerStatus = partnerRow ? parseSharedStatus(partnerRow.status ?? "done") : "PENDING";
    const partnerDisplayName = social.profilesById?.[partnerId]?.displayName?.trim() || "Arkadaş";
    out.push({
      item,
      partnerId,
      partnerDisplayName,
      partnerInitial: extractInitial(partnerDisplayName),
      completionDateKey: dateKey,
      myStatus,
      partnerStatus,
      myCompleted: myStatus === "DONE",
      mySkipped: myStatus === "SKIPPED",
      myHandled: myStatus !== "PENDING",
      partnerCompleted: partnerStatus === "DONE",
      myLoggedDateKey: myRow?.loggedDateKey ?? "",
    });
  }
  return out;
}

export function dailyScoreForSharedCompletions(
  social: SocialCacheState | undefined,
  myUserId: string,
  localToday: string
): number {
  if (!social || !myUserId || !localToday) return 0;
  let score = 0;
  for (const item of social.sharedItems ?? []) {
    if (item.isArchived) continue;
    const normType = normalizeSharedItemType(item.itemType);
    const dateKey = normType === "routine" ? localToday : SHARED_TASK_SENTINEL_DATE;
    let myRow: SharedCompletionRecord | undefined;
    for (const c of social.sharedCompletions ?? []) {
      if (c.itemId === item.id && c.userId === myUserId && c.completionDate === dateKey) {
        myRow = c;
      }
    }
    if (!myRow) continue;
    if (parseSharedStatus(myRow.status ?? "done") !== "DONE") continue;
    if (normType === "routine" || (myRow.loggedDateKey ?? "").trim() === localToday.trim()) {
      score += DEFAULT_SHARED_ITEM_SCORE;
    }
  }
  return score;
}
