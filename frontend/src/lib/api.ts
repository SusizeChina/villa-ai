/**
 * 严格对齐 specs/03-openapi.yaml 的类型化请求层。
 * 所有后端 ID 均为 64 位雪花 ID 字符串（避免 JS 53 位精度丢失）。
 */

export interface ApiEnvelope<T> {
  code: number;
  message: string;
  data: T;
  timestamp: number;
}

export interface UserProfile {
  id: string;
  username: string;
  displayName: string;
  phone?: string;
  regionTag?: string;
  status: number;
  roles: string[];
  permissions: string[];
  dailyQuota: number;
  todayUsed: number;
  balanceCny: number;
  frozenCny: number;
  totalRechargedCny: number;
  totalConsumedCny: number;
  allowOverdraft?: boolean;
  lastLoginAt?: string;
  createdAt?: string;
}

export interface LoginResult {
  accessToken: string;
  refreshToken: string;
  expiresInSec: number;
  user: UserProfile;
}

export interface MediaAssetItem {
  id: string;
  ownerUserId: string;
  scope: "SHARED" | "PRIVATE";
  categoryTag?: string;
  originalName: string;
  mediaType: "VIDEO" | "IMAGE" | "AUDIO_BGM";
  mimeType: string;
  fileSizeBytes: number;
  durationSec?: number;
  createdAt: string;
}

export interface PromptVariableDef {
  key: string;
  label: string;
  placeholder?: string;
  defaultValue?: string;
  required?: boolean;
}

export interface PublicTemplateItem {
  id: string;
  templateCode: string;
  name: string;
  description: string;
  engineType: "FFMPEG_MASHUP" | "AI_VIDEO_API";
  modelLabel: string;
  llmModelId?: string | null;
  videoModelId?: string | null;
  estimatedCostCny: number;
  usageCount: number;
  variablesSchema: PromptVariableDef[];
}

export type Complexity = "BASIC" | "STANDARD" | "PREMIUM";
export interface RenderProfile {
  code: Complexity;
  label: string;
  width: number;
  fps: number;
  shots: number;
  sheets: string[];
  feeCny: number;
}

export interface VideoTaskItem {
  complexity?: Complexity;
  illustrated?: boolean;
  renderFeeCny?: number;
  id: string;
  taskNo: string;
  batchId: string;
  batchIndex: number;
  engineType: "FFMPEG_MASHUP" | "AI_VIDEO_API";
  status: "PENDING" | "SCRIPT_GEN" | "VOICE_GEN" | "RENDERING" | "COMPLETED" | "FAILED";
  progressPct: number;
  statusMessage?: string;
  generatedTitle?: string;
  generatedCaption?: string;
  generatedHashtags?: string[];
  outputFileSize?: number;
  outputDurationSec?: number;
  outputMd5?: string;
  fileStatus: "NONE" | "AVAILABLE" | "EXPIRED" | "DELETED";
  expiresAt?: string;
  promptTokens: number;
  completionTokens: number;
  totalTokens: number;
  costCny: number;
  billedCny: number;
  downloadUrl?: string;
  coverUrl?: string;
  previewUrl?: string;
  mobileQrUrl?: string;
  createdAt: string;
}

export interface StudioModelItem {
  id: string;
  modelCode: string;
  displayName: string;
  capability: "TEXT_LLM" | "VIDEO_GEN" | "TTS_VOICE";
  billingUnit: string;
  providerName: string;
  providerCode: string;
  clipBilledCny?: number;
}

export interface AiModelItem {
  id?: string;
  providerId?: string;
  modelCode: string;
  displayName: string;
  capability: "TEXT_LLM" | "VIDEO_GEN" | "TTS_VOICE";
  billingUnit: "PER_1M_TOKENS" | "PER_VIDEO" | "PER_SECOND" | "PER_10K_CHARS";
  inputPriceCny: number;
  outputPriceCny: number;
  unitPriceCny: number;
  displayMultiplier: number;
  enabled: number | boolean;
}

export interface AiProviderItem {
  id: string;
  providerCode: string;
  displayName: string;
  category: string;
  protocol: string;
  baseUrl: string;
  hasApiKey: boolean;
  apiKeyMasked: string;
  applyKeyUrl: string;
  enabled: boolean;
  lastTestStatus?: string;
  lastTestLatency?: number;
  lastTestMessage?: string;
  lastTestedAt?: string;
  models: AiModelItem[];
}

export interface AdminPromptItem {
  id: string;
  templateCode: string;
  name: string;
  description: string;
  engineType: "FFMPEG_MASHUP" | "AI_VIDEO_API";
  llmModelId: string;
  videoModelId?: string | null;
  ttsVoiceCode?: string | null;
  systemPrompt: string;
  variablesSchema: string;
  renderConfigJson: string;
  estimatedCostCny: number;
  status: "PUBLISHED" | "DRAFT" | "ARCHIVED";
  usageCount: number;
  updatedAt: string;
}

const API_BASE = process.env.NEXT_PUBLIC_API_BASE || "/api/v1";

export function getAccessToken(): string | null {
  if (typeof window === "undefined") return null;
  return localStorage.getItem("villa_access_token");
}

export function saveAuthSession(result: LoginResult) {
  if (typeof window === "undefined") return;
  localStorage.setItem("villa_access_token", result.accessToken);
  localStorage.setItem("villa_refresh_token", result.refreshToken);
  localStorage.setItem("villa_user", JSON.stringify(result.user));
}

export function clearAuthSession() {
  if (typeof window === "undefined") return;
  localStorage.removeItem("villa_access_token");
  localStorage.removeItem("villa_refresh_token");
  localStorage.removeItem("villa_user");
}

export function getStoredUser(): UserProfile | null {
  if (typeof window === "undefined") return null;
  const raw = localStorage.getItem("villa_user");
  if (!raw) return null;
  try {
    return JSON.parse(raw) as UserProfile;
  } catch {
    return null;
  }
}

async function request<T>(path: string, init: RequestInit = {}, retryAuth = true): Promise<T> {
  const token = getAccessToken();
  const headers = new Headers(init.headers);
  if (!(init.body instanceof FormData) && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }
  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }

  const res = await fetch(`${API_BASE}${path}`, { ...init, headers });

  if (res.status === 401 && retryAuth && typeof window !== "undefined") {
    const refreshToken = localStorage.getItem("villa_refresh_token");
    if (refreshToken && !path.startsWith("/auth/")) {
      const r = await fetch(`${API_BASE}/auth/refresh`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ refreshToken }),
      });
      if (r.ok) {
        const env: ApiEnvelope<LoginResult> = await r.json();
        if (env.code === 0 && env.data) {
          saveAuthSession(env.data);
          return request<T>(path, init, false);
        }
      }
    }
    clearAuthSession();
    window.location.href = "/login/";
    throw new Error("登录已过期，请重新登录");
  }

  const envelope: ApiEnvelope<T> = await res.json();
  if (!res.ok || envelope.code !== 0) {
    throw new Error(envelope.message || `请求失败 (${res.status})`);
  }
  return envelope.data;
}

export const api = {
  // Auth + Graphic Captcha + SMS
  loginPassword: (payload: { username: string; password: string; expectedRole: string; rememberMe: boolean }) =>
    request<LoginResult>("/auth/login", { method: "POST", body: JSON.stringify(payload) }),
  getCaptchaImage: () =>
    request<{ captchaId: string; imageBase64: string; expiresInSec: number }>("/auth/captcha/image"),
  sendSmsCode: (payload: { phone: string; captchaId: string; captchaCode: string }) =>
    request<{ captchaResult: boolean; bizResult: boolean; cooldownSec?: number; debugCode?: string; message?: string }>(
      "/auth/sms/send",
      { method: "POST", body: JSON.stringify(payload) }
    ),
  loginSms: (payload: { phone: string; code: string; expectedRole: string; rememberMe: boolean }) =>
    request<LoginResult>("/auth/login-sms", { method: "POST", body: JSON.stringify(payload) }),
  logout: () => request<void>("/auth/logout", { method: "POST" }),
  me: () => request<UserProfile>("/auth/me"),

  // Studio (User)
  listAssets: (scope = "ALL") => request<MediaAssetItem[]>(`/studio/assets?scope=${scope}`),
  uploadAssets: (files: FileList | File[], scope = "PRIVATE", categoryTag = "实拍素材") => {
    const fd = new FormData();
    Array.from(files).forEach((f) => fd.append("files", f));
    fd.append("scope", scope);
    fd.append("categoryTag", categoryTag);
    return request<MediaAssetItem[]>("/studio/assets/upload", { method: "POST", body: fd });
  },
  deleteAsset: (id: string) => request<void>(`/studio/assets/${id}`, { method: "DELETE" }),
  listPublicTemplates: () => request<PublicTemplateItem[]>("/studio/templates"),
  listRenderProfiles: () => request<RenderProfile[]>("/studio/render-profiles"),
  listStudioModels: () => request<StudioModelItem[]>("/studio/models"),
  submitTasks: (payload: {
    templateId: string;
    llmModelId?: string;
    videoModelId?: string;
    assetIds?: string[];
    complexity?: Complexity;
    quotedFeeCny?: number;
    useLocal?: boolean;
    variables: Record<string, string>;
    count: number;
    dedupEnabled: boolean;
  }) => request<{ batchId: string; count: number; tasks: VideoTaskItem[] }>("/studio/tasks", {
    method: "POST",
    body: JSON.stringify(payload),
  }),
  listTasks: (page = 1, size = 10) =>
    request<{ total: number; records: VideoTaskItem[] }>(`/studio/tasks?page=${page}&size=${size}`),
  retryTask: (taskId: string) => request<void>(`/studio/tasks/${taskId}/retry`, { method: "POST" }),
  downloadBatchZip: async (taskIds: string[]) => {
    const token = getAccessToken();
    const res = await fetch(`${API_BASE}/studio/tasks/batch-zip`, {
      method: "POST",
      headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
      body: JSON.stringify({ taskIds }),
    });
    if (!res.ok) throw new Error("打包下载失败");
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `villa-ai-videos-${Date.now()}.zip`;
    a.click();
    URL.revokeObjectURL(url);
  },

  // Public Mobile Download
  getMobileDownloadMeta: (taskId: string, exp: string, sig: string) =>
    request<{
      taskId: string;
      taskNo: string;
      title: string;
      caption: string;
      hashtags: string[];
      durationSec?: number;
      fileSize?: number;
      expiresAt: string;
      streamUrl: string;
      downloadUrl: string;
    }>(`/public/download/meta?taskId=${encodeURIComponent(taskId)}&exp=${encodeURIComponent(exp)}&sig=${encodeURIComponent(sig)}`),

  // Admin Providers
  listProviders: () => request<AiProviderItem[]>("/admin/providers"),
  createProvider: (payload: Record<string, unknown>) =>
    request<AiProviderItem>("/admin/providers", { method: "POST", body: JSON.stringify(payload) }),
  updateProvider: (id: string, payload: Record<string, unknown>) =>
    request<AiProviderItem>(`/admin/providers/${id}`, { method: "PUT", body: JSON.stringify(payload) }),
  testProvider: (
    id: string,
    payload?: { modelCode?: string; baseUrl?: string; protocol?: string; apiKey?: string }
  ) =>
    request<{
      ok: boolean;
      httpStatus?: number;
      latencyMs?: number;
      modelCode?: string;
      targetUrl?: string;
      availableModels?: string[];
      message: string;
    }>(`/admin/providers/${id}/test`, {
      method: "POST",
      body: JSON.stringify(payload || {}),
    }),
  fetchRemoteModels: (id: string) => request<string[]>(`/admin/providers/${id}/remote-models`),
  probeRemoteModels: (payload: {
    providerId?: string;
    baseUrl: string;
    protocol: string;
    apiKey?: string;
  }) =>
    request<string[]>("/admin/providers/remote-models", {
      method: "POST",
      body: JSON.stringify(payload),
    }),

  // Admin Prompts
  listAdminPrompts: () => request<AdminPromptItem[]>("/admin/prompts"),
  createAdminPrompt: (payload: Record<string, unknown>) =>
    request<AdminPromptItem>("/admin/prompts", { method: "POST", body: JSON.stringify(payload) }),
  updateAdminPrompt: (id: string, payload: Record<string, unknown>) =>
    request<AdminPromptItem>(`/admin/prompts/${id}`, { method: "PUT", body: JSON.stringify(payload) }),
  dryRunPrompt: (id: string, variables: Record<string, string>, llmModelId: string) =>
    request<{
      output: string;
      promptTokens: number;
      completionTokens: number;
      totalTokens: number;
      latencyMs: number;
      costCny: number;
      billedCny: number;
    }>(`/admin/prompts/${id}/dry-run`, { method: "POST", body: JSON.stringify({ variables, llmModelId }) }),

  // Admin Analytics
  getAnalyticsOverview: (days = 7) =>
    request<{
      kpi: {
        totalVideos: number;
        totalPromptTokens: number;
        totalCompletionTokens: number;
        totalTokens: number;
        totalCostCny: number;
        totalBilledCny: number;
        avgCostPerVideoCny: number;
      };
      dailyTrend: Array<{ date: string; label: string; videoCount: number; costCny: number }>;
      providerShare: Array<{ providerCode: string; costCny: number; percent: number }>;
    }>(`/admin/analytics/overview?days=${days}`),
  getAnalyticsLedger: (page = 1, size = 15, days = 30) =>
    request<{
      total: number;
      records: Array<{
        id: string;
        taskNo: string;
        userName: string;
        templateName: string;
        engineType: string;
        status: string;
        promptTokens: number;
        completionTokens: number;
        totalTokens: number;
        costCny: number;
        billedCny: number;
        fileStatus: string;
        expiresAt?: string;
        createdAt: string;
      }>;
    }>(`/admin/analytics/ledger?page=${page}&size=${size}&days=${days}`),
  exportCsvUrl: (days = 30) => `${API_BASE}/admin/analytics/export-csv?days=${days}`,

  // Admin Users, Wallet, RBAC, SMS, Storage, Audit
  listUsers: () => request<UserProfile[]>("/admin/users"),
  createUser: (payload: Record<string, unknown>) =>
    request<UserProfile>("/admin/users", { method: "POST", body: JSON.stringify(payload) }),
  updateUser: (id: string, payload: Record<string, unknown>) =>
    request<void>(`/admin/users/${id}`, { method: "PUT", body: JSON.stringify(payload) }),
  rechargeWallet: (userId: string, payload: { txType: string; amountCny: number; remark: string }) =>
    request<Record<string, unknown>>(`/admin/users/${userId}/wallet/recharge`, {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  listWalletTx: (page = 1, size = 20) =>
    request<{ total: number; records: Array<Record<string, unknown>> }>(`/admin/wallet/transactions?page=${page}&size=${size}`),
  listRoles: () => request<Array<Record<string, unknown>>>("/admin/rbac/roles"),
  getStorageStats: () =>
    request<{
      storageType: string;
      tempUsedMb: number;
      assetsUsedMb: number;
      availableTempVideos: number;
      expiredPendingCleanup: number;
    }>("/admin/files/storage-stats"),
  cleanupExpiredFiles: () => request<{ cleanedCount: number; freedMb: number }>("/admin/files/cleanup-expired", { method: "POST" }),
  getCaptchaAdminConfig: () => request<Record<string, unknown>>("/admin/captcha/config"),
  saveCaptchaAdminConfig: (payload: Record<string, unknown>) =>
    request<void>("/admin/captcha/config", { method: "PUT", body: JSON.stringify(payload) }),
  getSmsConfig: () => request<Record<string, unknown>>("/admin/sms/config"),
  saveSmsConfig: (payload: Record<string, unknown>) =>
    request<void>("/admin/sms/config", { method: "PUT", body: JSON.stringify(payload) }),
  sendTestSms: (phone: string) =>
    request<{ success: boolean; bizId?: string; error?: string }>("/admin/sms/test", {
      method: "POST",
      body: JSON.stringify({ phone }),
    }),
  listAuditLogs: (page = 1, size = 20) =>
    request<{ total: number; records: Array<Record<string, unknown>> }>(`/admin/audit-logs?page=${page}&size=${size}`),
};
