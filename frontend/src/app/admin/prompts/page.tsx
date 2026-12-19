"use client";

import React, { useEffect, useState } from "react";
import { Play, Plus, Save, X } from "lucide-react";
import { AdminShell } from "@/components/admin-shell";
import { api, type AdminPromptItem, type StudioModelItem, type PromptVariableDef } from "@/lib/api";
import { formatCny } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Card, Input } from "@/components/ui/card";

const PRESET_VARS = ["地区", "尺寸", "户型", "造价", "别墅风格", "引流钩子"];

export default function AdminPromptsPage() {
  const [prompts, setPrompts] = useState<AdminPromptItem[]>([]);
  const [allModels, setModels] = useState<StudioModelItem[]>([]);
  const [selected, setSelected] = useState<AdminPromptItem | null>(null);
  const [creating, setCreating] = useState(false);

  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [engineType, setEngineType] = useState<"FFMPEG_MASHUP" | "AI_VIDEO_API">("AI_VIDEO_API");
  const [textChoice, setLlmModelId] = useState("");
  const [videoChoice, setVideoModelId] = useState("");
  const [ttsVoiceCode, setTtsVoiceCode] = useState("zh-CN-YunxiNeural");
  const [systemPrompt, setSystemPrompt] = useState("");
  const [estimatedCostCny, setEstimatedCostCny] = useState(0.11);
  const [status, setStatus] = useState<"PUBLISHED" | "DRAFT">("PUBLISHED");

  const [saving, setSaving] = useState(false);
  const [dryRunning, setDryRunning] = useState(false);
  const [dryRunResult, setDryRunResult] = useState<Awaited<ReturnType<typeof api.dryRunPrompt>> | null>(null);
  const [toast, setToast] = useState("");

  const llmModels = allModels.filter((m) => m.capability === "TEXT_LLM");
  const videoModels = allModels.filter((m) => m.capability === "VIDEO_GEN");

  const llmModelId = (llmModels.find(m => m.id === textChoice) ?? llmModels[0])?.id || "";
  const videoModelId = (videoModels.find(m => m.id === videoChoice) ?? videoModels[0])?.id || "";
  const missingModel = !llmModelId;

  async function loadAll(keepId?: string) {
    const [pList, provList] = await Promise.all([api.listAdminPrompts(), api.listStudioModels()]);
    setPrompts(pList);
    setModels(provList);
    const pick = pList.find((x) => x.id === (keepId || selected?.id)) || pList[0];
    if (pick) selectItem(pick);
  }

  useEffect(() => {
    loadAll();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function schema(item: AdminPromptItem | null): PromptVariableDef[] {
    return item?.variablesSchema ? JSON.parse(item.variablesSchema) : [];
  }

  function defaults(item: AdminPromptItem | null): Record<string, string> {
    const values: Record<string, string> = {};
    if (item?.variablesSchema) {
      for (const v of schema(item)) values[v.key] = v.defaultValue ?? "";
    }
    return values;
  }

  function selectItem(item: AdminPromptItem) {
    setCreating(false);
    setSelected(item);
    setName(item.name);
    setDescription(item.description);
    setEngineType(item.engineType);
    setLlmModelId(item.llmModelId || "");
    setVideoModelId(item.videoModelId || "");
    setTtsVoiceCode(item.ttsVoiceCode || "zh-CN-YunxiNeural");
    setSystemPrompt(item.systemPrompt);
    setEstimatedCostCny(Number(item.estimatedCostCny || 0.11));
    setStatus(item.status === "PUBLISHED" ? "PUBLISHED" : "DRAFT");
  }

  function startCreate() {
    setCreating(true);
    setSelected(null);
    setName("新建乡村别墅爆款模板");
    setDescription("输入地区与造价，一键生成高转化抖音竖屏视频");
    setEngineType("AI_VIDEO_API");
    setLlmModelId(llmModels[0]?.id || "");
    setVideoModelId("");
    setSystemPrompt(
      "# 角色设定\n你是乡村别墅抖音爆款编导。\n# 变量\n地区：{{地区}} | 户型：{{户型}} | 造价：{{造价}}\n# 输出\n严格返回 JSON：{\"douyin_title\":\"...\",\"hashtags\":[\"#农村自建房\"],\"segments\":[{\"text\":\"...\",\"durationSec\":5}]}"
    );
    setEstimatedCostCny(0.11);
    setStatus("DRAFT");
  }

  function insertVar(key: string) {
    setSystemPrompt((prev) => `${prev} {{${key}}}`);
  }

  async function handleSave() {
    setSaving(true);
    try {
      const fields = schema(selected);
      const varsUsed = PRESET_VARS.filter((v) => systemPrompt.includes(`{{${v}}}`)).map((v) => ({
        key: v,
        label: v,
        placeholder: `请输入${v}`,
        defaultValue: "",
        required: false,
        ...fields.find(field => field.key === v),
      }));
      const payload = {
        name,
        description,
        engineType,
        llmModelId,
        videoModelId: engineType === "AI_VIDEO_API" && videoModelId ? videoModelId : null,
        ttsVoiceCode,
        systemPrompt,
        variablesSchema: varsUsed,
        estimatedCostCny,
        status,
      };
      if (creating) {
        const res = await api.createAdminPrompt(payload);
        setToast("提示词模板创建成功");
        await loadAll(res.id);
      } else if (selected) {
        await api.updateAdminPrompt(selected.id, payload);
        setToast("提示词模板已保存并同步至普通用户端");
        await loadAll(selected.id);
      }
      setTimeout(() => setToast(""), 2500);
    } catch (e: unknown) {
      setToast(e instanceof Error ? e.message : "保存失败");
    } finally {
      setSaving(false);
    }
  }

  async function handleDryRun() {
    if (!selected) return;
    setDryRunning(true);
    try {
      const res = await api.dryRunPrompt(selected.id, defaults(selected), llmModelId);
      setDryRunResult(res);
    } catch (e: unknown) {
      setToast(e instanceof Error ? e.message : "试跑失败（请确认已为绑定厂商填写有效 API Key）");
      setTimeout(() => setToast(""), 3500);
    } finally {
      setDryRunning(false);
    }
  }

  return (
    <AdminShell>
      <div className="space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl font-bold text-slate-900">预置生成视频提示词管理</h1>
            <p className="mt-1 text-xs text-slate-500">
              管理员在此沉淀行业爆款提示词与双引擎渲染策略，普通用户端仅点选卡片，完全屏蔽底层提示词
            </p>
          </div>
          <Button onClick={startCreate}>
            <Plus className="h-4 w-4" />
            新建提示词模板
          </Button>
        </div>

        {toast && (
          <div className="rounded-xl bg-slate-900 px-4 py-2.5 text-xs font-medium text-white">
            {toast}
          </div>
        )}

        <div className="grid grid-cols-1 gap-5 xl:grid-cols-12">
          {/* Left Template List */}
          <Card className="space-y-2.5 p-4 xl:col-span-4">
            {prompts.map((item) => {
              const active = !creating && selected?.id === item.id;
              return (
                <button
                  key={item.id}
                  onClick={() => selectItem(item)}
                  className={`w-full rounded-xl border p-3.5 text-left transition-all ${
                    active ? "border-[#4F46E5] bg-[#EEF2FF]" : "border-slate-200 bg-white hover:border-slate-300"
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className={`text-sm font-bold ${active ? "text-[#4F46E5]" : "text-slate-900"}`}>
                      {item.name}
                    </span>
                    <Badge variant={item.status === "PUBLISHED" ? "success" : "neutral"}>
                      {item.status === "PUBLISHED" ? "已上架" : "草稿"}
                    </Badge>
                  </div>
                  <div className="mt-1.5 text-xs text-slate-500">
                    {item.engineType === "AI_VIDEO_API" ? "AI 优先 · 合成备用" : "服务端智能混剪+去重"}
                  </div>
                  <div className="mt-2 flex items-center justify-between text-[11px]">
                    <span className="text-slate-400">累计调用 {item.usageCount} 次</span>
                    <span className="font-mono font-bold text-slate-700">
                      预估 {formatCny(item.estimatedCostCny, 2)}/条
                    </span>
                  </div>
                </button>
              );
            })}
          </Card>

          {/* Right Prompt Editor */}
          <Card className="space-y-5 p-6 xl:col-span-8">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 className="text-base font-bold text-slate-900">
                  {creating ? "新建预置模板" : `编辑模板：${name}`}
                </h2>
                {selected && (
                  <p className="font-mono text-[11px] text-slate-400">
                    模板编码: {selected.templateCode} · ID: {selected.id}
                  </p>
                )}
              </div>
              <div className="flex items-center gap-2">
                <select
                  value={status}
                  onChange={(e) => setStatus(e.target.value as "PUBLISHED" | "DRAFT")}
                  className="h-8 rounded-lg border border-slate-200 bg-emerald-50 px-2.5 text-xs font-medium text-emerald-700"
                >
                  <option value="PUBLISHED">已上架（普通用户可见）</option>
                  <option value="DRAFT">草稿（仅管理员可见）</option>
                </select>
                {!creating && (
                  <Button variant="secondary" size="sm" disabled={dryRunning || !llmModelId} onClick={handleDryRun}>
                    <Play className="h-3.5 w-3.5" />
                    {dryRunning ? "试跑中..." : "试跑测 Token"}
                  </Button>
                )}
                <Button size="sm" disabled={saving || missingModel} onClick={handleSave}>
                  <Save className="h-3.5 w-3.5" />
                  {saving ? "保存中..." : "保存并发布"}
                </Button>
              </div>
            </div>

            <div className="grid grid-cols-1 gap-3 md:grid-cols-2">
              <div className="space-y-1">
                <label className="text-xs font-medium text-slate-600">模板名称（普通用户端卡片标题）</label>
                <Input value={name} onChange={(e) => setName(e.target.value)} />
              </div>
              <div className="space-y-1">
                <label className="text-xs font-medium text-slate-600">预估单条成本（¥，用于前端展示与预冻结）</label>
                <Input
                  type="number"
                  step="0.01"
                  value={estimatedCostCny}
                  onChange={(e) => setEstimatedCostCny(Number(e.target.value))}
                  className="font-mono"
                />
              </div>
            </div>

            <div className="space-y-1">
              <label className="text-xs font-medium text-slate-600">简短卖点描述（普通用户可见）</label>
              <Input value={description} onChange={(e) => setDescription(e.target.value)} />
            </div>

            {/* Model & Engine Binding Cards */}
            <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
              <div className="space-y-1.5 rounded-xl border border-slate-200 bg-slate-50 p-3">
                <label className="text-[11px] font-medium text-slate-500">绑定文案 / 脚本大模型</label>
                <select
                  value={llmModelId}
                  onChange={(e) => setLlmModelId(e.target.value)}
                  className="h-9 w-full rounded-lg border border-slate-200 bg-white px-2 text-xs font-semibold text-slate-800"
                >
                  {!llmModels.length && <option value="">暂无可用文案模型</option>}
                  {llmModels.map((m) => (
                    <option key={m.id} value={m.id}>
                      {m.displayName} ({m.modelCode})
                    </option>
                  ))}
                </select>
              </div>

              <div className="space-y-1.5 rounded-xl border border-slate-200 bg-slate-50 p-3">
                <label className="text-[11px] font-medium text-slate-500">视频生成执行引擎</label>
                <select
                  value={engineType}
                  onChange={(e) => setEngineType(e.target.value as "FFMPEG_MASHUP" | "AI_VIDEO_API")}
                  className="h-9 w-full rounded-lg border border-slate-200 bg-white px-2 text-xs font-semibold text-slate-800"
                >
                  <option value="FFMPEG_MASHUP">引擎 A · 服务端智能混剪 + 去重</option>
                  <option value="AI_VIDEO_API">引擎 B · AI 优先，合成备用</option>
                </select>
              </div>

              <div className="space-y-1.5 rounded-xl border border-slate-200 bg-slate-50 p-3">
                <label className="text-[11px] font-medium text-slate-500">
                  {engineType === "AI_VIDEO_API" ? "绑定视频模型" : "备用中文配音语速"}
                </label>
                {engineType === "AI_VIDEO_API" ? (
                  <select
                    value={videoModelId}
                    onChange={(e) => setVideoModelId(e.target.value)}
                    className="h-9 w-full rounded-lg border border-slate-200 bg-white px-2 text-xs font-semibold text-slate-800"
                  >
                    {!videoModels.length && <option value="">暂无可用模型，使用合成</option>}
                    {videoModels.map((m) => (
                      <option key={m.id} value={m.id}>
                        {m.displayName} ({m.modelCode})
                      </option>
                    ))}
                  </select>
                ) : (
                  <select value={ttsVoiceCode === "zh-CN-slow" ? "zh-CN-slow" : "zh-CN-default"}
                    onChange={e => setTtsVoiceCode(e.target.value)} className="h-9 w-full rounded-lg border bg-white px-2 text-xs">
                    <option value="zh-CN-default">普通话 · 标准</option>
                    <option value="zh-CN-slow">普通话 · 舒缓</option>
                  </select>
                )}
              </div>
            </div>

            {/* Clickable Variable Chips */}
            <div className="space-y-2">
              <div className="text-xs font-medium text-slate-600">
                普通用户快捷填空变量（点击插入提示词，用户端自动渲染为简单输入框）：
              </div>
              <div className="flex flex-wrap gap-2">
                {PRESET_VARS.map((v) => (
                  <button
                    key={v}
                    type="button"
                    onClick={() => insertVar(v)}
                    className="rounded-md border border-[#4F46E5]/40 bg-[#EEF2FF] px-2.5 py-1 font-mono text-xs font-medium text-[#4F46E5] hover:bg-indigo-100"
                  >
                    {`{{${v}}}`}
                  </button>
                ))}
              </div>
            </div>

            {/* Dark System Prompt Editor */}
            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <label className="text-xs font-bold text-slate-800">
                  预置系统提示词（System Prompt · 仅管理员可见）
                </label>
                <span className="font-mono text-[11px] text-[#4F46E5]">
                  字数：{systemPrompt.length} 字符
                </span>
              </div>
              <p className="rounded-lg bg-slate-50 px-3 py-2 text-xs leading-5 text-slate-600">全局规则 · 建筑设计图纸，静态切换，无动画或运镜。成片必须有普通话旁白与中文字幕。AI 优先生成配音，音轨缺失或静音时补录。</p>
              <textarea
                rows={11}
                value={systemPrompt}
                onChange={(e) => setSystemPrompt(e.target.value)}
                className="w-full rounded-xl bg-[#0F172A] p-4 font-mono text-xs leading-6 text-slate-100 focus:outline-none focus:ring-2 focus:ring-[#4F46E5]"
              />
            </div>
          </Card>
        </div>
      </div>

      {/* Dry-run Token & Cost Modal */}
      {dryRunResult && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4">
          <div className="w-full max-w-xl rounded-2xl bg-white p-6 shadow-2xl">
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold text-slate-900">试跑结果 · 真实 Token 与费用度量</h3>
              <button onClick={() => setDryRunResult(null)} className="text-slate-400 hover:text-slate-700">
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="mt-4 grid grid-cols-4 gap-2.5 rounded-xl bg-slate-50 p-3 text-center font-mono">
              <div>
                <div className="text-[10px] text-slate-400">输入 Token</div>
                <div className="text-sm font-bold text-slate-900">{dryRunResult.promptTokens}</div>
              </div>
              <div>
                <div className="text-[10px] text-slate-400">输出 Token</div>
                <div className="text-sm font-bold text-slate-900">{dryRunResult.completionTokens}</div>
              </div>
              <div>
                <div className="text-[10px] text-slate-400">耗时</div>
                <div className="text-sm font-bold text-slate-900">{dryRunResult.latencyMs}ms</div>
              </div>
              <div>
                <div className="text-[10px] text-slate-400">真实成本</div>
                <div className="text-sm font-bold text-[#4F46E5]">{formatCny(dryRunResult.costCny, 4)}</div>
              </div>
            </div>
            <pre className="mt-4 max-h-72 overflow-auto rounded-xl bg-slate-950 p-4 font-mono text-xs text-slate-100">
              {dryRunResult.output}
            </pre>
          </div>
        </div>
      )}
    </AdminShell>
  );
}
