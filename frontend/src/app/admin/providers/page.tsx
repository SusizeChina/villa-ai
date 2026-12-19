"use client";

import React, { useEffect, useState } from "react";
import { Check, ExternalLink, Plus, RefreshCw, Search, Trash2, Zap, AlertCircle } from "lucide-react";
import { AdminShell } from "@/components/admin-shell";
import { api, type AiModelItem, type AiProviderItem } from "@/lib/api";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Card, Input } from "@/components/ui/card";

const PROVIDER_MODE = process.env.NEXT_PUBLIC_PROVIDER_MODE;
const IS_LOCKED_MODE = PROVIDER_MODE === "locked";
const IS_LOCAL_MODE = PROVIDER_MODE === "local";
const LOCKED_BASE_URL = process.env.NEXT_PUBLIC_LOCKED_PROVIDER_BASE_URL || "https://ai.lihq.chat/v1";
const LOCKED_APPLY_URL = process.env.NEXT_PUBLIC_LOCKED_PROVIDER_APPLY_URL || "https://ai.lihq.chat";
const LOCKED_DISPLAY_NAME = process.env.NEXT_PUBLIC_LOCKED_PROVIDER_NAME || "Sub2API 通用聚合接口";

const CATEGORY_TABS = [
  { key: "ALL", label: "全部厂商" },
  { key: "DOMESTIC", label: "国内大模型" },
  { key: "OVERSEAS", label: "海外旗舰" },
  { key: "AGGREGATOR", label: "通用聚合 Sub2API" },
  { key: "CUSTOM", label: "自定义接口" },
];

const DOT_COLORS: Record<string, string> = {
  doubao: "bg-blue-600",
  deepseek: "bg-indigo-600",
  qwen: "bg-violet-600",
  sub2api: "bg-sky-500",
  openai: "bg-emerald-500",
  claude: "bg-amber-600",
  gemini: "bg-cyan-600",
};

export default function AdminProvidersPage() {
  const [providers, setProviders] = useState<AiProviderItem[]>([]);
  const [catFilter, setCatFilter] = useState("ALL");
  const [selected, setSelected] = useState<AiProviderItem | null>(null);
  const [creatingNew, setCreatingNew] = useState(false);

  // Editable form state
  const [displayName, setDisplayName] = useState("");
  const [protocol, setProtocol] = useState("OPENAI_COMPAT");
  const [baseUrl, setBaseUrl] = useState("");
  const [apiKey, setApiKey] = useState("");
  const [applyKeyUrl, setApplyKeyUrl] = useState("");
  const [enabled, setEnabled] = useState(true);
  const [models, setModels] = useState<AiModelItem[]>([]);
  const [newModelCode, setNewModelCode] = useState("");

  const [saving, setSaving] = useState(false);
  const [modelsDirty, setModelsDirty] = useState(false);
  const [testing, setTesting] = useState(false);
  const [fetchingModels, setFetchingModels] = useState(false);
  const [remoteModels, setRemoteModels] = useState<string[]>([]);
  const [modelSearch, setModelSearch] = useState("");
  const [showManualAdd, setShowManualAdd] = useState(false);
  const [testModelCode, setTestModelCode] = useState("");
  const [testResult, setTestResult] = useState<{
    ok: boolean;
    httpStatus?: number;
    modelCode?: string;
    targetUrl?: string;
    availableModels?: string[];
    message: string;
  } | null>(null);
  const [toast, setToast] = useState("");

  async function loadProviders(keepSelectedId?: string, preserveTestResult = false) {
    const rawList = await api.listProviders();
    const list = IS_LOCKED_MODE
      ? rawList.filter((p) => p.providerCode === "sub2api").slice(0, 1)
      : rawList;
    setProviders(list);
    const target =
      list.find((p) => p.id === (keepSelectedId || selected?.id)) ||
      (IS_LOCAL_MODE && list.find((p) => p.providerCode === "sub2api" && p.enabled && p.hasApiKey)) ||
      (IS_LOCAL_MODE && list.find((p) => p.enabled && p.hasApiKey)) ||
      list.find((p) => p.providerCode === "sub2api") ||
      list[0];
    if (target && !creatingNew) {
      pickProvider(target, preserveTestResult);
    }
  }

  useEffect(() => {
    loadProviders();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function pickProvider(p: AiProviderItem, preserveTestResult = false) {
    setCreatingNew(false);
    setSelected(p);
    setDisplayName(IS_LOCKED_MODE ? LOCKED_DISPLAY_NAME : p.displayName);
    setProtocol(IS_LOCKED_MODE ? "OPENAI_COMPAT" : p.protocol);
    setBaseUrl(IS_LOCKED_MODE ? LOCKED_BASE_URL : p.baseUrl);
    setApiKey("");
    setApplyKeyUrl(IS_LOCKED_MODE ? LOCKED_APPLY_URL : p.applyKeyUrl);
    setEnabled(IS_LOCKED_MODE ? true : p.enabled);
    const list = (p.models || []).filter((m) => Boolean(m.enabled));
    setModels(list);
    setModelsDirty(false);
    const firstTextModel = list.find((m) => m.capability === "TEXT_LLM") || list[0];
    if (!preserveTestResult) {
      setTestModelCode(firstTextModel?.modelCode || "");
      setRemoteModels([]);
      setModelSearch("");
      setShowManualAdd(false);
      setTestResult(
        p.lastTestStatus
          ? {
              ok: p.lastTestStatus === "SUCCESS",
              message:
                p.lastTestMessage ||
                (p.lastTestStatus === "SUCCESS"
                  ? `最近测通成功 · 延迟 ${p.lastTestLatency || 0}ms`
                  : "最近测通失败，请点击「测试连接」查看详细报错"),
            }
          : null
      );
    }
  }

  function startNewCustom() {
    setCreatingNew(true);
    setSelected(null);
    setDisplayName("Sub2API 自定义线路");
    setProtocol("OPENAI_COMPAT");
    setBaseUrl("https://api.sub2api.com/v1");
    setApiKey("");
    setApplyKeyUrl("https://sub2api.com");
    setEnabled(true);
    setModels([]);
    setRemoteModels([]);
    setModelSearch("");
    setTestModelCode("");
    setShowManualAdd(false);
    setTestResult(null);
  }

  function addModelCode(code: string) {
    const trimmed = code.trim();
    if (!trimmed) return;
    if (!models.some((m) => m.modelCode === trimmed)) {
      setModels((prev) => [
        ...prev,
        {
          modelCode: trimmed,
          displayName: trimmed,
          capability: "TEXT_LLM",
          billingUnit: "PER_1M_TOKENS",
          inputPriceCny: 2,
          outputPriceCny: 8,
          unitPriceCny: 0,
          displayMultiplier: 1.5,
          enabled: 1,
        },
      ]);
      setModelsDirty(true);
    }
    setTestModelCode(trimmed);
  }

  function addModelChip() {
    if (!newModelCode.trim()) return;
    addModelCode(newModelCode);
    setNewModelCode("");
  }

  function removeModelCode(code: string) {
    setModels((prev) => {
      const next = prev.filter((m) => m.modelCode !== code);
      if (testModelCode === code) {
        setTestModelCode(next[0]?.modelCode || "");
      }
      return next;
    });
    setModelsDirty(true);
  }

  function clearAllModels() {
    setModels([]);
    setTestModelCode("");
    setModelsDirty(true);
  }

  function toggleRemoteModel(code: string) {
    if (models.some((m) => m.modelCode === code)) {
      removeModelCode(code);
    } else {
      addModelCode(code);
    }
  }

  async function handleFetchRemoteModels() {
    if (!baseUrl.trim()) {
      setToast("请先填写接口 Base URL");
      setTimeout(() => setToast(""), 2600);
      return;
    }
    setFetchingModels(true);
    try {
      const list = await api.probeRemoteModels({
        providerId: !creatingNew && selected ? selected.id : undefined,
        baseUrl: baseUrl.trim(),
        protocol,
        apiKey: apiKey.trim() || undefined,
      });
      setRemoteModels(list);
      if (list.length > 0 && !testModelCode) {
        setTestModelCode(list[0]);
      }
      setToast(list.length > 0 ? `已从接口查询到 ${list.length} 个可用模型，勾选即可启用` : "远程接口未返回可用模型列表");
      setTimeout(() => setToast(""), 3200);
    } catch (e: unknown) {
      setToast(e instanceof Error ? e.message : "查询远程可用模型失败");
      setTimeout(() => setToast(""), 3600);
    } finally {
      setFetchingModels(false);
    }
  }

  function updateModelField(idx: number, field: keyof AiModelItem, val: string | number) {
    setModels((prev) => prev.map((m, i) => (i === idx ? { ...m, [field]: val } : m)));
    setModelsDirty(true);
  }

  async function handleSave() {
    if (models.some(m => m.capability === "VIDEO_GEN" && (m.unitPriceCny <= 0 || m.displayMultiplier <= 0))) {
      setToast("请填写视频模型的实际单价和对外倍率，均须大于 0");
      return;
    }
    setSaving(true);
    try {
      const payload = {
        displayName: IS_LOCKED_MODE ? LOCKED_DISPLAY_NAME : displayName,
        category: creatingNew ? "CUSTOM" : selected?.category,
        protocol: IS_LOCKED_MODE ? "OPENAI_COMPAT" : protocol,
        baseUrl: IS_LOCKED_MODE ? LOCKED_BASE_URL : baseUrl,
        apiKey: apiKey.trim() || undefined,
        applyKeyUrl: IS_LOCKED_MODE ? LOCKED_APPLY_URL : applyKeyUrl,
        enabled: IS_LOCKED_MODE ? true : enabled,
        models: models.map((m) => ({
          ...m,
          enabled: Boolean(m.enabled),
        })),
      };
      if (creatingNew) {
        const created = await api.createProvider(payload);
        setModelsDirty(false);
        setToast(`已新增自定义 API 厂商（含 ${models.length} 个启用模型）`);
        await loadProviders(created.id);
      } else if (selected) {
        await api.updateProvider(selected.id, payload);
        setModelsDirty(false);
        setToast(`已保存厂商配置与 ${models.length} 个启用模型，工作台下拉框已同步`);
        await loadProviders(selected.id);
      }
      setTimeout(() => setToast(""), 2600);
    } catch (e: unknown) {
      setToast(e instanceof Error ? e.message : "保存失败");
    } finally {
      setSaving(false);
    }
  }

  async function handleTest() {
    if (!selected) return;
    setTesting(true);
    setTestResult(null);
    try {
      const res = await api.testProvider(selected.id, {
        modelCode: testModelCode || undefined,
        baseUrl: baseUrl.trim() || undefined,
        protocol,
        apiKey: apiKey.trim() || undefined,
      });
      setTestResult(res);
      if (res.availableModels && res.availableModels.length > 0) {
        setRemoteModels(res.availableModels);
      }
      await loadProviders(selected.id, true);
    } catch (e: unknown) {
      setTestResult({ ok: false, message: e instanceof Error ? e.message : "测通失败" });
    } finally {
      setTesting(false);
    }
  }

  const filtered = providers.filter((p) => catFilter === "ALL" || p.category === catFilter);

  return (
    <AdminShell>
      <div className="space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl font-bold text-slate-900">模型与 API 厂商配置</h1>
            <p className="mt-1 text-xs text-slate-500">
              {IS_LOCKED_MODE
                ? `已绑定官方通用聚合算力通道（${LOCKED_APPLY_URL}），点击申请 API Key 后即可一键拉取全部可用模型`
                : IS_LOCAL_MODE
                  ? "本地模式优先选择已配置的 Sub2API。密钥由后端加密保存，留空即可沿用。"
                  : "统一接入国内外大模型及 Sub2API 通用聚合接口，点击厂商即可快速跳转官方 API Key 申请页"}
            </p>
          </div>
          {!IS_LOCKED_MODE && (
            <Button onClick={startNewCustom}>
              <Plus className="h-4 w-4" />
              新增自定义 / Sub2API 接口
            </Button>
          )}
        </div>

        {toast && (
          <div className="rounded-xl bg-slate-900 px-4 py-2.5 text-xs font-medium text-white">
            {toast}
          </div>
        )}

        {/* Category Filter Tabs */}
        {!IS_LOCKED_MODE && (
          <div className="flex flex-wrap gap-2">
            {CATEGORY_TABS.map((t) => (
              <button
                key={t.key}
                onClick={() => setCatFilter(t.key)}
                className={`rounded-full px-3.5 py-1.5 text-xs font-medium transition-colors ${
                  catFilter === t.key
                    ? "bg-[#0F172A] text-white"
                    : "border border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
                }`}
              >
                {t.label}
              </button>
            ))}
          </div>
        )}

        {/* Left 2-col Cards + Right Edit Drawer matching Figma Screen 03 */}
        <div className="grid grid-cols-1 gap-5 xl:grid-cols-12">
          <div className="grid grid-cols-1 gap-3.5 md:grid-cols-2 xl:col-span-7">
            {filtered.map((p) => {
              const isSel = !creatingNew && selected?.id === p.id;
              return (
                <div
                  key={p.id}
                  onClick={() => pickProvider(p)}
                  className={`flex cursor-pointer flex-col justify-between rounded-[14px] border p-4 transition-all ${
                    isSel
                      ? "border-2 border-[#4F46E5] bg-[#EEF2FF]"
                      : "border-slate-200 bg-white shadow-sm hover:border-slate-300"
                  }`}
                >
                  <div className="space-y-2">
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <span
                          className={`h-2.5 w-2.5 rounded-full ${DOT_COLORS[p.providerCode] || "bg-slate-500"}`}
                        />
                        <span className="text-sm font-bold text-slate-900">{p.displayName}</span>
                      </div>
                      <Badge variant={p.hasApiKey && p.enabled ? "success" : isSel ? "info" : "neutral"}>
                        {isSel ? "正在编辑" : p.hasApiKey && p.enabled ? "已启用" : "待填密钥"}
                      </Badge>
                    </div>
                    <p className="truncate font-mono text-[11px] text-slate-600">
                      {(p.models || []).map((m) => m.modelCode).join(" · ") || "暂无模型"}
                    </p>
                    <p className="truncate font-mono text-[11px] text-slate-400">
                      {p.hasApiKey ? `Key: ${p.apiKeyMasked}` : p.baseUrl}
                    </p>
                  </div>

                  <div className="mt-4 flex items-center justify-between gap-2">
                    <a
                      href={p.applyKeyUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      onClick={(e) => e.stopPropagation()}
                      className="inline-flex items-center gap-1 rounded-md bg-[#EEF2FF] px-2.5 py-1.5 text-xs font-medium text-[#4F46E5] hover:bg-indigo-100"
                    >
                      申请 API Key
                      <ExternalLink className="h-3 w-3" />
                    </a>
                    <Button variant="secondary" size="sm">
                      {isSel ? "配置中..." : "配置密钥"}
                    </Button>
                  </div>
                </div>
              );
            })}

            {!IS_LOCKED_MODE && (
              <button
                type="button"
                onClick={startNewCustom}
                className="flex min-h-[156px] flex-col items-center justify-center gap-1.5 rounded-[14px] border-2 border-dashed border-slate-300 bg-slate-50/70 p-4 text-center transition-colors hover:border-[#4F46E5]"
              >
                <span className="text-sm font-bold text-[#4F46E5]">+ 接入自定义 OpenAI 兼容 API</span>
                <span className="text-xs text-slate-400">支持 Sub2API / OneAPI / NewAPI / 硅基流动 / 自建中转</span>
              </button>
            )}
          </div>

          {/* Right Configuration Drawer */}
          <Card className="space-y-4 p-5 xl:col-span-5">
            <div className="flex items-start justify-between gap-2">
              <div>
                <h2 className="text-base font-bold text-slate-900">
                  {creatingNew ? "新增自定义 API 厂商" : `配置 · ${selected?.displayName || ""}`}
                </h2>
                <p className="font-mono text-[11px] text-[#4F46E5]">{protocol} 协议</p>
              </div>
              {applyKeyUrl && (
                <a
                  href={applyKeyUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex items-center gap-1 rounded-md bg-[#EEF2FF] px-2.5 py-1.5 text-xs font-medium text-[#4F46E5] hover:bg-indigo-100"
                >
                  前往申请 Key
                  <ExternalLink className="h-3 w-3" />
                </a>
              )}
            </div>

            <div className="space-y-3">
              <div className="space-y-1">
                <label className="text-xs font-medium text-slate-600">厂商展示名称</label>
                <Input
                  value={displayName}
                  disabled={IS_LOCKED_MODE}
                  onChange={(e) => setDisplayName(e.target.value)}
                />
              </div>

              <div className="grid grid-cols-2 gap-2.5">
                <div className="space-y-1">
                  <label className="text-xs font-medium text-slate-600">接口协议类型</label>
                  <select
                    value={protocol}
                    disabled={IS_LOCKED_MODE}
                    onChange={(e) => setProtocol(e.target.value)}
                    className="h-10 w-full rounded-[10px] border border-slate-200 bg-slate-50 px-3 text-xs font-medium text-slate-800 disabled:opacity-60"
                  >
                    <option value="OPENAI_COMPAT">OPENAI_COMPAT (豆包/DeepSeek/千问/GPT/Sub2API)</option>
                    <option value="ANTHROPIC">ANTHROPIC (Claude 直连)</option>
                    <option value="GEMINI">GEMINI (Google AI Studio)</option>
                    <option value="VOLC_SEEDANCE">VOLC_SEEDANCE (火山视频)</option>
                    <option value="ALI_WANX">ALI_WANX (通义万相视频)</option>
                  </select>
                </div>
                <div className="flex items-end pb-2">
                  <label className="flex cursor-pointer items-center gap-2 text-xs font-medium text-slate-700">
                    <input
                      type="checkbox"
                      checked={enabled}
                      disabled={IS_LOCKED_MODE}
                      onChange={(e) => setEnabled(e.target.checked)}
                      className="h-4 w-4 accent-[#4F46E5]"
                    />
                    启用该厂商供模板调用
                  </label>
                </div>
              </div>

              <div className="space-y-1">
                <label className="text-xs font-medium text-slate-600">
                  接口 Base URL{IS_LOCKED_MODE ? "（已锁定官方通道）" : ""}
                </label>
                <Input
                  value={baseUrl}
                  disabled={IS_LOCKED_MODE}
                  onChange={(e) => setBaseUrl(e.target.value)}
                  className="font-mono text-xs"
                  placeholder="https://api.sub2api.com/v1"
                />
              </div>

              <div className="space-y-1">
                <label className="text-xs font-medium text-slate-600">
                  API Key（后端 AES-256-GCM 加密存储，编辑时留空保持原密钥）
                </label>
                <Input
                  type="password"
                  value={apiKey}
                  onChange={(e) => setApiKey(e.target.value)}
                  className="font-mono text-xs"
                  placeholder={selected?.apiKeyMasked || "粘贴 sk-... 密钥"}
                />
              </div>

              <div className="space-y-1">
                <label className="text-xs font-medium text-slate-600">
                  快捷申请 API Key 官方链接{IS_LOCKED_MODE ? "（已锁定）" : ""}
                </label>
                <Input
                  value={applyKeyUrl}
                  disabled={IS_LOCKED_MODE}
                  onChange={(e) => setApplyKeyUrl(e.target.value)}
                  className="font-mono text-xs"
                />
              </div>

              {/* Models & Pricing Editor */}
              <div className="space-y-2 rounded-xl border border-slate-200 bg-slate-50 p-3.5">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs font-bold text-slate-800">
                    已启用模型与计费单价（{models.length} 个）
                  </span>
                  <div className="flex items-center gap-1.5">
                    {models.length > 0 && (
                      <button
                        type="button"
                        onClick={clearAllModels}
                        className="rounded-md border border-slate-200 bg-white px-2 py-1 text-[11px] font-medium text-slate-500 hover:border-red-200 hover:bg-red-50 hover:text-red-600"
                      >
                        清空已选
                      </button>
                    )}
                    <button
                      type="button"
                      disabled={fetchingModels}
                      onClick={handleFetchRemoteModels}
                      className="inline-flex items-center gap-1 rounded-md bg-[#4F46E5] px-2.5 py-1 text-[11px] font-medium text-white hover:bg-indigo-700 disabled:opacity-50"
                    >
                      <RefreshCw className={`h-3 w-3 ${fetchingModels ? "animate-spin" : ""}`} />
                      {fetchingModels ? "查询中..." : "从接口获取可用模型"}
                    </button>
                  </div>
                </div>

                {remoteModels.length > 0 && (() => {
                  const filteredRemote = remoteModels.filter((c) =>
                    !modelSearch.trim() || c.toLowerCase().includes(modelSearch.trim().toLowerCase())
                  );
                  return (
                    <div className="space-y-2 rounded-lg border border-indigo-200 bg-indigo-50/70 p-2.5">
                      <div className="flex items-center justify-between gap-2">
                        <div className="relative flex-1">
                          <Search className="pointer-events-none absolute left-2 top-2 h-3.5 w-3.5 text-slate-400" />
                          <Input
                            value={modelSearch}
                            onChange={(e) => setModelSearch(e.target.value)}
                            placeholder={`搜索 ${remoteModels.length} 个远程可用模型...`}
                            className="h-7 bg-white pl-7 font-mono text-[11px]"
                          />
                        </div>
                        <button
                          type="button"
                          onClick={() => filteredRemote.slice(0, 10).forEach((c) => addModelCode(c))}
                          className="shrink-0 rounded bg-white px-2 py-1 text-[11px] font-medium text-indigo-700 ring-1 ring-indigo-200 hover:bg-indigo-100"
                        >
                          一键勾选前 {Math.min(10, filteredRemote.length)} 个
                        </button>
                      </div>
                      <div className="flex max-h-32 flex-wrap gap-1.5 overflow-y-auto">
                        {filteredRemote.slice(0, 60).map((code) => {
                          const picked = models.some((m) => m.modelCode === code);
                          return (
                            <button
                              key={code}
                              type="button"
                              onClick={() => toggleRemoteModel(code)}
                              className={`inline-flex items-center gap-1 rounded px-2 py-0.5 font-mono text-[11px] transition-colors ${
                                picked
                                  ? "bg-[#4F46E5] text-white"
                                  : "bg-white text-slate-700 ring-1 ring-slate-200 hover:bg-indigo-100"
                              }`}
                            >
                              {picked ? <Check className="h-3 w-3" /> : "+"} {code}
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  );
                })()}

                <div className="max-h-48 space-y-2 overflow-y-auto pr-1">
                  {models.length === 0 && (
                    <div className="rounded-lg border border-dashed border-slate-200 bg-white px-3 py-4 text-center text-[11px] text-slate-400">
                      暂未勾选模型，请先点击上方「从接口获取可用模型」自动拉取当前 API Key 支持的模型
                    </div>
                  )}
                  {models.map((m, idx) => (
                    <div key={`${m.modelCode}-${idx}`} className="rounded-lg border border-slate-200 bg-white p-2.5 text-xs">
                      <div className="flex items-center justify-between gap-2">
                        <span className="truncate font-mono font-bold text-slate-800">{m.modelCode}</span>
                        <div className="flex items-center gap-1.5">
                          <select aria-label="模型用途" className="rounded border px-1 py-1 text-xs" value={m.capability === "VIDEO_GEN" ? m.billingUnit : m.capability}
                            onChange={e => {
                              const kind = e.target.value;
                              const video = kind === "PER_SECOND" || kind === "PER_VIDEO";
                              setModels(prev => prev.map((item,i) => i !== idx ? item : {
                                ...item, capability: video ? "VIDEO_GEN" : kind === "TTS_VOICE" ? "TTS_VOICE" : "TEXT_LLM",
                                billingUnit: video ? kind : kind === "TTS_VOICE" ? "PER_10K_CHARS" : "PER_1M_TOKENS",
                              }));
                              setModelsDirty(true);
                            }}>
                            <option value="TEXT_LLM">文案</option>
                            <option value="PER_VIDEO">视频 · 按次</option>
                            <option value="PER_SECOND">视频 · 按秒</option>
                            <option value="TTS_VOICE">语音</option>
                          </select>
                          <button
                            type="button"
                            title="移除该模型"
                            onClick={() => removeModelCode(m.modelCode)}
                            className="rounded p-1 text-slate-400 hover:bg-red-50 hover:text-red-500"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                          </button>
                        </div>
                      </div>
                      <div className="mt-2 grid grid-cols-3 gap-2">
                        {m.billingUnit === "PER_1M_TOKENS" ? (
                          <>
                            <div>
                              <span className="text-[10px] text-slate-400">输入 ¥/1M</span>
                              <Input
                                type="number"
                                step="0.01"
                                value={m.inputPriceCny}
                                onChange={(e) => updateModelField(idx, "inputPriceCny", Number(e.target.value))}
                                className="h-7 font-mono text-xs"
                              />
                            </div>
                            <div>
                              <span className="text-[10px] text-slate-400">输出 ¥/1M</span>
                              <Input
                                type="number"
                                step="0.01"
                                value={m.outputPriceCny}
                                onChange={(e) => updateModelField(idx, "outputPriceCny", Number(e.target.value))}
                                className="h-7 font-mono text-xs"
                              />
                            </div>
                          </>
                        ) : (
                          <div className="col-span-2">
                            <span className="text-[10px] text-slate-400">{m.billingUnit === "PER_SECOND" ? "每秒 ¥" : m.billingUnit === "PER_VIDEO" ? "每次 ¥" : "每万字 ¥"}</span>
                            <Input
                              type="number"
                              step="0.01"
                              value={m.unitPriceCny}
                              onChange={(e) => updateModelField(idx, "unitPriceCny", Number(e.target.value))}
                              className="h-7 font-mono text-xs"
                            />
                          </div>
                        )}
                        <div>
                          <span className="text-[10px] text-slate-400">对外倍率</span>
                          <Input
                            type="number"
                            step="0.1"
                            value={m.displayMultiplier}
                            onChange={(e) => updateModelField(idx, "displayMultiplier", Number(e.target.value))}
                            className="h-7 font-mono text-xs"
                          />
                        </div>
                      </div>
                    </div>
                  ))}
                </div>

                <div className="pt-1">
                  {!showManualAdd ? (
                    <button
                      type="button"
                      onClick={() => setShowManualAdd(true)}
                      className="text-[11px] text-slate-400 underline-offset-2 hover:text-slate-600 hover:underline"
                    >
                      接口不支持 /models？手动补充模型 ID
                    </button>
                  ) : (
                    <div className="flex gap-2">
                      <Input
                        value={newModelCode}
                        onChange={(e) => setNewModelCode(e.target.value)}
                        placeholder="手动输入模型 ID，如 gpt-4.1 / gemini-2.5-flash"
                        className="h-8 font-mono text-xs"
                      />
                      <Button type="button" size="sm" variant="secondary" onClick={addModelChip}>
                        + 添加
                      </Button>
                    </div>
                  )}
                </div>
              </div>

              {!creatingNew && models.length > 0 && (
                <div className="flex items-center gap-2">
                  <span className="shrink-0 text-xs font-medium text-slate-600">测通模型</span>
                  <select
                    value={testModelCode}
                    onChange={(e) => setTestModelCode(e.target.value)}
                    className="h-9 flex-1 rounded-[10px] border border-slate-200 bg-slate-50 px-2.5 font-mono text-xs text-slate-800"
                  >
                    {models.map((m, idx) => (
                      <option key={`${m.modelCode}-${idx}`} value={m.modelCode}>
                        {m.modelCode} ({m.capability})
                      </option>
                    ))}
                  </select>
                </div>
              )}

              {testResult && (
                <div
                  className={`space-y-1 rounded-lg px-3 py-2.5 text-xs font-medium ${
                    testResult.ok ? "bg-emerald-50 text-emerald-700" : "bg-red-50 text-red-600"
                  }`}
                >
                  <div className="flex items-start gap-2">
                    {testResult.ok ? (
                      <Check className="mt-0.5 h-4 w-4 shrink-0" />
                    ) : (
                      <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                    )}
                    <span className="break-all whitespace-pre-wrap">{testResult.message}</span>
                  </div>
                  {testResult.targetUrl && (
                    <div className="pl-6 font-mono text-[10px] opacity-75 break-all">
                      请求地址：{testResult.targetUrl}
                      {testResult.httpStatus ? ` · HTTP ${testResult.httpStatus}` : ""}
                    </div>
                  )}
                </div>
              )}

              {modelsDirty && (
                <div className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs font-medium text-amber-800">
                  模型列表有未保存的改动，请点击下方「保存厂商配置」后才会同步到工作台下拉框。
                </div>
              )}

              <div className="flex gap-2.5 pt-1">
                {!creatingNew && (
                  <Button type="button" variant="secondary" disabled={testing} onClick={handleTest}>
                    <Zap className="h-3.5 w-3.5 text-amber-500" />
                    {testing ? "测通中..." : "测试连接"}
                  </Button>
                )}
                <Button type="button" disabled={saving} onClick={handleSave} className="flex-1">
                  {saving ? "保存中..." : "保存厂商配置"}
                </Button>
              </div>
            </div>
          </Card>
        </div>
      </div>
    </AdminShell>
  );
}
