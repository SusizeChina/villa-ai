"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  Check,
  Clock,
  Copy,
  Download,
  LogOut,
  Play,
  QrCode,
  RefreshCw,
  Shield,
  Sparkles,
  Trash2,
  Upload,
  Video,
  X,
} from "lucide-react";
import { QRCodeSVG } from "qrcode.react";
import {
  api,
  clearAuthSession,
  getStoredUser,
  type MediaAssetItem,
  type Complexity,
  type RenderProfile,
  type PublicTemplateItem,
  type StudioModelItem,
  type UserProfile,
  type VideoTaskItem,
} from "@/lib/api";
import { copyToClipboard, formatCny, formatRemaining, saveVideoToDevice } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Card, Input } from "@/components/ui/card";

const isLocked = process.env.NEXT_PUBLIC_PROVIDER_MODE === "locked";

export default function StudioPage() {
  const router = useRouter();
  const [user, setUser] = useState<UserProfile | null>(null);
  const [assets, setAssets] = useState<MediaAssetItem[]>([]);
  const [illustrated, setIllustrated] = useState(true);
  const [profiles, setProfiles] = useState<RenderProfile[]>([]);
  const [complexity, setComplexity] = useState<Complexity>("STANDARD");
  const profile = profiles.find(p => p.code === complexity);
  const [selectedAssetIds, setSelectedAssetIds] = useState<string[]>([]);
  const [templates, setTemplates] = useState<PublicTemplateItem[]>([]);
  const [selectedTemplateId, setSelectedTemplateId] = useState<string>("");
  const [studioModels, setStudioModels] = useState<StudioModelItem[]>([]);
  const selectedTemplate = templates.find((t) => t.id === selectedTemplateId) || templates[0];
  const [useLocal, setUseLocal] = useState(false);
  const [llmChoice, setLlmChoice] = useState<string>();
  const textModels = studioModels.filter(
    (m) => m.capability === "TEXT_LLM" && (!isLocked || m.providerCode === "sub2api")
  );
  const selectedLlmModelId = (!isLocked && llmChoice === "")
    ? ""
    : (textModels.find((m) => m.id === (llmChoice ?? selectedTemplate?.llmModelId)) ?? textModels[0])?.id ?? "";
  const [videoChoice, setSelectedVideoModelId] = useState<string>();
  const videoModels = studioModels.filter(m => m.capability === "VIDEO_GEN" && (!isLocked || m.providerCode === "sub2api"));
  const videoModel = videoModels.find(m => m.id === (videoChoice ?? selectedTemplate?.videoModelId)) ?? videoModels[0];
  const selectedVideoModelId = videoModel?.id;
  const preferAi = selectedTemplate?.engineType === "AI_VIDEO_API";
  const external = preferAi && !useLocal && !!videoModel;
  const productionFee = (p: RenderProfile) => external
    ? Number((Number(videoModel.clipBilledCny) * p.shots).toFixed(6)) : Number(p.feeCny);
  const [variables, setVariables] = useState<Record<string, string>>({});
  const [batchCount, setBatchCount] = useState<number>(1);
  const [dedupEnabled, setDedupEnabled] = useState<boolean>(true);
  const [tasks, setTasks] = useState<VideoTaskItem[]>([]);
  const [uploading, setUploading] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [toast, setToast] = useState("");
  const [qrTask, setQrTask] = useState<VideoTaskItem | null>(null);
  const [originalPreview, setOriginalPreview] = useState(false);
  const [previewError, setPreviewError] = useState(false);
  const [previewTask, setPreviewTask] = useState<VideoTaskItem | null>(null);

  const loadAll = useCallback(async () => {
    try {
      const [me, assetList, tplList, modelList, taskPage, rates] = await Promise.all([
        api.me(),
        api.listAssets("ALL"),
        api.listPublicTemplates(),
        api.listStudioModels(),
        api.listTasks(1, 15),
        api.listRenderProfiles().catch(() => [] as RenderProfile[]),
      ]);
      setUser(me);
      setProfiles(rates);
      setAssets(assetList.filter(a => a.mediaType !== "AUDIO_BGM"));
      setTemplates(tplList);
      setStudioModels(modelList);
      setTasks(taskPage.records || []);
      if (tplList.length > 0 && !selectedTemplateId) {
        selectTemplate(tplList[0]);
      }
    } catch {
      showToast("工作台数据加载失败，请刷新后重试");
    }
  }, [selectedTemplateId]);

  useEffect(() => {
    if (!getStoredUser()) {
      router.replace("/login/");
      return;
    }
    loadAll();
  }, [router, loadAll]);

  // 自动轮询进行中的视频任务
  useEffect(() => {
    const hasRunning = tasks.some((t) => !["COMPLETED", "FAILED"].includes(t.status));
    if (!hasRunning) return;
    const timer = setInterval(async () => {
      try {
        const [taskPage, me] = await Promise.all([api.listTasks(1, 15), api.me()]);
        setTasks(taskPage.records || []);
        setUser(me);
      } catch {}
    }, 3500);
    return () => clearInterval(timer);
  }, [tasks]);

  function showToast(msg: string) {
    setToast(msg);
    setTimeout(() => setToast(""), 2800);
  }

  function selectTemplate(tpl: PublicTemplateItem) {
    setSelectedTemplateId(tpl.id);
    setLlmChoice(undefined);
    setSelectedVideoModelId(undefined);
    const defaults: Record<string, string> = {};
    (tpl.variablesSchema || []).forEach((v) => {
      defaults[v.key] = v.defaultValue || "";
    });
    setVariables(defaults);
  }

  async function handleFileUpload(e: React.ChangeEvent<HTMLInputElement>) {
    if (!e.target.files || e.target.files.length === 0) return;
    setUploading(true);
    try {
      const uploaded = await api.uploadAssets(e.target.files, "PRIVATE", "本地上传");
      setAssets((prev) => [...uploaded, ...prev]);
      setSelectedAssetIds((prev) => [...uploaded.map((u) => u.id), ...prev].slice(0, 12));
      showToast(`成功上传 ${uploaded.length} 个素材`);
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : "上传失败");
    } finally {
      setUploading(false);
      e.target.value = "";
    }
  }

  function toggleAsset(id: string) {
    setSelectedAssetIds((prev) =>
      prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id].slice(0, 12)
    );
  }

  async function handleDeleteAsset(id: string, e: React.MouseEvent) {
    e.stopPropagation();
    try {
      await api.deleteAsset(id);
      setAssets((prev) => prev.filter((a) => a.id !== id));
      setSelectedAssetIds((prev) => prev.filter((x) => x !== id));
    } catch {}
  }

  async function handleGenerate() {
    if (isLocked && !selectedLlmModelId) {
      showToast("锁定厂商暂无可用文案模型，请联系管理员启用模型");
      return;
    }
    if (!selectedTemplate) {
      showToast("请先选择预置提示词模板");
      return;
    }
    if (external && !selectedVideoModelId) {
      showToast("暂无可用图生视频模型");
      return;
    }
    if (!illustrated && selectedAssetIds.length === 0) {
      showToast("请选择图片或视频，或切换为免上传图纸");
      return;
    }
    setSubmitting(true);
    try {
      const res = await api.submitTasks({
        templateId: selectedTemplate.id,
        llmModelId: selectedLlmModelId || undefined,
        videoModelId: external ? selectedVideoModelId : undefined,
        assetIds: illustrated ? [] : selectedAssetIds,
        complexity,
        useLocal: !external,
        quotedFeeCny: profile && productionFee(profile),
        variables,
        count: batchCount,
        dedupEnabled,
      });
      setTasks((prev) => [...res.tasks, ...prev]);
      const me = await api.me();
      setUser(me);
      showToast(`已提交 ${res.count} 条去重视频生成任务，云端异步渲染中`);
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : "提交任务失败");
    } finally {
      setSubmitting(false);
    }
  }

  async function handlePackZip() {
    const readyIds = tasks
      .filter((t) => t.status === "COMPLETED" && t.fileStatus === "AVAILABLE")
      .map((t) => t.id);
    if (readyIds.length === 0) {
      showToast("暂无可打包下载的已完成视频");
      return;
    }
    try {
      await api.downloadBatchZip(readyIds);
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : "打包下载失败");
    }
  }

  async function handleLogout() {
    try {
      await api.logout();
    } catch {}
    clearAuthSession();
    router.replace("/login/");
  }

  const templateEstimate = Number(selectedTemplate?.estimatedCostCny ?? 0.12);
  const estimatedTotal = (templateEstimate + (profile ? productionFee(profile) : 0)) * batchCount;
  const remainQuota = Math.max(0, (user?.dailyQuota || 20) - (user?.todayUsed || 0));

  return (
    <div className="min-h-screen bg-[#F5F7FA]">
      {/* Top Navbar matching Figma Screen 02 */}
      <header className="sticky top-0 z-30 flex h-16 items-center justify-between border-b border-slate-200 bg-white px-7">
        <div className="flex items-center gap-7">
          <div className="flex items-center gap-2.5">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-[#4F46E5]">
              <Video className="h-4 w-4 text-white" />
            </div>
            <span className="text-base font-bold text-slate-900">乡墅智影 AI</span>
            <Badge variant="info">普通用户端</Badge>
          </div>
          <nav className="hidden items-center gap-5 md:flex">
            <span className="flex items-center gap-1.5 rounded-[10px] bg-[#EEF2FF] px-3 py-1.5 text-xs font-bold text-[#4F46E5]">
              <Sparkles className="h-3.5 w-3.5" />
              AI 视频生成
            </span>
            {user?.roles?.includes("ADMIN") && (
              <Link
                href="/admin/analytics/"
                className="flex items-center gap-1 text-xs font-medium text-slate-600 hover:text-[#4F46E5]"
              >
                <Shield className="h-3.5 w-3.5" />
                进入管理员后台
              </Link>
            )}
          </nav>
        </div>

        <div className="flex items-center gap-4">
          <div className="hidden items-center gap-3 sm:flex">
            <span className="flex items-center gap-1.5 rounded-full bg-emerald-50 px-3 py-1 text-xs font-medium text-emerald-700">
              <span className="h-2 w-2 rounded-full bg-emerald-500" />
              今日剩余：{remainQuota} / {user?.dailyQuota || 20} 条
            </span>
            <span className="rounded-full bg-slate-100 px-3 py-1 font-mono text-xs font-semibold text-slate-700">
              余额 {formatCny(user?.balanceCny, 2)}
            </span>
          </div>
          <div className="flex items-center gap-2">
            <div className="flex h-8 w-8 items-center justify-center rounded-full bg-[#4F46E5] text-xs font-bold text-white">
              {(user?.displayName || "代").slice(0, 1)}
            </div>
            <span className="hidden text-xs font-medium text-slate-800 md:inline">
              {user?.displayName || "代理用户"}
            </span>
          </div>
          <button
            onClick={handleLogout}
            className="flex items-center gap-1 text-xs text-slate-400 hover:text-slate-700"
          >
            <LogOut className="h-3.5 w-3.5" />
            退出
          </button>
        </div>
      </header>

      {toast && (
        <div className="fixed right-6 top-20 z-50 rounded-xl bg-slate-900 px-4 py-2.5 text-xs font-medium text-white shadow-lg">
          {toast}
        </div>
      )}

      {/* Main 2-Column Workspace */}
      <div className="mx-auto grid max-w-[1440px] grid-cols-1 gap-6 p-6 lg:grid-cols-12">
        {/* Left Creation Panel (5 cols) */}
        <Card className="space-y-5 p-6 lg:col-span-5">
          {/* Step 1: Upload Assets */}
          <div className="space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="text-[15px] font-bold text-slate-900">
                ① 选择画面来源
              </h2>
              <span className="text-xs text-slate-500">{illustrated ? "无需上传照片或视频" : "已选 " + selectedAssetIds.length + " 个"}</span>
            </div>

            <div className="grid grid-cols-2 gap-1 rounded-xl bg-slate-100 p-1">
              {[true, false].map(auto => (
                <button key={String(auto)} type="button" aria-pressed={illustrated === auto} onClick={() => setIllustrated(auto)}
                  className={"flex items-center justify-center gap-2 rounded-lg py-2.5 text-sm font-semibold " + (illustrated === auto ? "bg-white text-indigo-600 shadow-sm" : "text-slate-600")}>
                  {auto ? <Sparkles className="h-4 w-4" /> : <Upload className="h-4 w-4" />}
                  {auto ? "免上传图纸" : "使用我的素材"}
                </button>
              ))}
            </div>
            {illustrated ? (
              <p className="text-xs leading-5 text-slate-600">按模板与面宽、进深排版静态建筑图纸，配上 AI 文案和字幕。图纸直接切换，无动画，仅供方案讲解。</p>
            ) : <>
            <label className="flex cursor-pointer flex-col items-center justify-center gap-1.5 rounded-[10px] border-2 border-dashed border-slate-300 bg-slate-50 py-6 text-center transition-colors hover:border-[#4F46E5] hover:bg-indigo-50/40">
              <Upload className="h-5 w-5 text-[#4F46E5]" />
              <span className="text-xs font-semibold text-slate-800">
                {uploading ? "正在上传素材到服务端..." : "点击上传参考图纸、建筑图片或视频"}
              </span>
              <span className="text-[11px] text-slate-400">{external ? "按选中顺序轮用参考图，视频取首帧，每段一张" : "单次最多选 12 个素材 · 自动适配 9:16 竖屏"}</span>
              <input
                type="file"
                multiple
                accept="video/*,image/*"
                onChange={handleFileUpload}
                className="hidden"
              />
            </label>

            {assets.length > 0 && (
              <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-4">
                {assets.slice(0, 12).map((a) => {
                  const active = selectedAssetIds.includes(a.id);
                  return (
                    <div
                      key={a.id}
                      onClick={() => toggleAsset(a.id)}
                      className={`group relative cursor-pointer rounded-lg border p-1.5 transition-all ${
                        active ? "border-[#4F46E5] bg-[#EEF2FF]" : "border-slate-200 bg-slate-50"
                      }`}
                    >
                      <div
                        className={`flex h-12 items-start justify-between rounded-md p-1.5 text-[10px] text-white ${
                          a.mediaType === "VIDEO"
                            ? "bg-gradient-to-br from-sky-500 to-blue-700"
                            : "bg-gradient-to-br from-indigo-500 to-violet-700"
                        }`}
                      >
                        <span className="rounded bg-black/40 px-1 py-0.5 font-mono text-[9px]">
                          {a.mediaType === "VIDEO" ? "视频" : "图片"}
                        </span>
                        <button
                          onClick={(e) => handleDeleteAsset(a.id, e)}
                          className="rounded bg-black/30 p-0.5 opacity-0 transition-opacity group-hover:opacity-100"
                        >
                          <Trash2 className="h-2.5 w-2.5" />
                        </button>
                      </div>
                      <div className="mt-1 truncate text-[11px] font-medium text-slate-800">
                        {a.originalName}
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
            </>}
          </div>

          {/* Step 2: Select Admin Preset Prompt Templates */}
          <div className="space-y-3">
            <div className="flex items-center justify-between">
              <h2 className="text-[15px] font-bold text-slate-900">② 选择管理员预置提示词模板</h2>
              <span className="text-[11px] text-slate-400">由管理员统一调优，点选即用</span>
            </div>
            <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
              {templates.map((tpl) => {
                const isSel = selectedTemplate?.id === tpl.id;
                const isVideo = !useLocal && tpl.engineType === "AI_VIDEO_API" && videoModels.length > 0;
                const options = isVideo ? videoModels : textModels;
                const configured = isVideo ? tpl.videoModelId : tpl.llmModelId;
                const model = options.find(m => m.id === configured) ?? options[0];
                return (
                  <button
                    key={tpl.id}
                    type="button"
                    onClick={() => selectTemplate(tpl)}
                    className={`flex flex-col justify-between rounded-[10px] border p-3 text-left transition-all ${
                      isSel
                        ? "border-[#4F46E5] bg-[#EEF2FF] ring-1 ring-[#4F46E5]"
                        : "border-slate-200 bg-white hover:border-slate-300"
                    }`}
                  >
                    <div>
                      <div className="flex items-center justify-between gap-2">
                        <span className={`text-[13px] font-bold ${isSel ? "text-[#4F46E5]" : "text-slate-900"}`}>
                          {tpl.name}
                        </span>
                        {isSel && (
                          <span className="flex h-4 w-4 shrink-0 items-center justify-center rounded-full bg-[#4F46E5] text-white">
                            <Check className="h-2.5 w-2.5" />
                          </span>
                        )}
                      </div>
                      <p className="mt-1 line-clamp-2 text-[11px] leading-4 text-slate-500">
                        {tpl.description}
                      </p>
                    </div>
                    <div className="mt-2.5 flex items-center justify-between">
                      <span className="min-w-0 truncate rounded bg-white/80 px-1.5 py-0.5 font-mono text-[10px] text-slate-600">
                        {isVideo ? "AI 图纸" : illustrated ? "本地图纸" : "素材混剪"} · {model?.modelCode || "暂无可用模型"}
                      </span>
                      <span className="shrink-0 font-mono text-[11px] font-bold text-[#4F46E5]">
                        文案预估 {formatCny(tpl.estimatedCostCny, 2)}
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Step 3: Dynamic Variables + Batch & Dedup */}
          <div className="space-y-3">
            <h2 className="text-[15px] font-bold text-slate-900">③ 填写快捷变量与批量去重选项</h2>
            <div className="grid grid-cols-3 gap-2.5">
              {(selectedTemplate?.variablesSchema || []).map((v) => (
                <div key={v.key} className="space-y-1">
                  <label className="text-[11px] font-medium text-slate-500">
                    {v.label} <span className="font-mono text-[10px]">{`{{${v.key}}}`}</span>
                  </label>
                  <Input
                    value={variables[v.key] ?? ""}
                    onChange={(e) => setVariables((prev) => ({ ...prev, [v.key]: e.target.value }))}
                    placeholder={v.placeholder || v.defaultValue}
                    className="h-9 text-xs"
                  />
                </div>
              ))}
            </div>

            <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
              <div className="space-y-1">
                <label className="text-[11px] font-medium text-slate-600">
                  文案大模型（共 {textModels.length} 个可用）
                </label>
                <select
                  value={selectedLlmModelId}
                  onChange={(e) => setLlmChoice(e.target.value)}
                  disabled={isLocked && !textModels.length}
                  className="h-9 w-full rounded-[10px] border border-slate-200 bg-white px-2.5 text-xs font-medium text-slate-800"
                >
                  {!isLocked && <option value="">跟随模板默认（{selectedTemplate?.modelLabel || "默认"}）</option>}
                  {isLocked && !textModels.length && <option value="">锁定厂商暂无可用文案模型</option>}
                  {textModels
                    .map((m) => (
                      <option key={m.id} value={m.id}>
                        {m.providerName} · {m.modelCode}
                      </option>
                    ))}
                </select>
              </div>
              {preferAi && <div className="space-y-2 rounded-xl border border-indigo-100 bg-indigo-50/50 p-3">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-sm font-semibold text-indigo-800">{external ? "AI 生成 · 原生配音优先" : "备用方案 · 本地合成"}</span>
                  {videoModel && <button type="button" className="text-xs font-medium text-indigo-700 underline" onClick={() => setUseLocal(!useLocal)}>
                    {useLocal ? "切回 AI 生成" : "改用本地合成"}
                  </button>}
                </div>
                <p className="text-xs leading-5 text-slate-600">{external
                  ? "由视频模型生成图纸与普通话旁白，静态切换并烧录中文字幕。缺少有效音轨时补配音。"
                  : (videoModel ? "已选本地合成。" : "当前无可用视频模型，已切换到合成方案。") + "使用 AI 文案、本地画面和中文配音。"}</p>
              </div>}
              {external && (
                <div className="space-y-1">
                  <label className="text-[11px] font-medium text-slate-600">AI 视频模型</label>
                  <select
                    value={selectedVideoModelId}
                    onChange={(e) => setSelectedVideoModelId(e.target.value)}
                    className="h-9 w-full rounded-[10px] border border-slate-200 bg-white px-2.5 text-xs font-medium text-slate-800"
                  >
                    {!videoModels.length && <option value="">暂无可用视频模型</option>}
                    {videoModels
                      .map((m) => (
                        <option key={m.id} value={m.id}>
                          {m.providerName} · {m.modelCode}
                        </option>
                      ))}
                  </select>
                </div>
              )}
            </div>

            <fieldset className="space-y-2.5">
              <legend className="text-sm font-bold text-slate-900">④ 生成复杂度</legend>
              <div className="grid grid-cols-3 gap-2">
                {profiles.map(p => (
                  <button key={p.code} type="button" aria-pressed={complexity === p.code} onClick={() => setComplexity(p.code)}
                    className={"relative space-y-1 rounded-xl border px-2.5 py-3 text-left " + (complexity === p.code ? "border-indigo-600 bg-indigo-50 ring-1 ring-indigo-600" : "border-slate-200 hover:border-indigo-300")}>
                    <span className="flex items-center justify-between text-sm font-semibold">{p.label}{complexity === p.code && <Check className="h-4 w-4 text-indigo-600" />}</span>
                    <span className="block text-[11px] text-slate-600">{p.width}P · {p.fps} 帧</span>
                    <span className="block text-[11px] text-slate-600">{external ? p.shots + " 段 × 5 秒" : illustrated ? p.shots + " 张建筑图纸" : ({BASIC:"快速编码", STANDARD:"高清混剪", PREMIUM:"高码率精剪"})[p.code]}</span>
                    <span className="block text-xs font-semibold text-indigo-700">{formatCny(productionFee(p), 3)}/条</span>
                  </button>
                ))}
              </div>
              {(illustrated || external) && profile && <p className="text-xs text-slate-600">{profile.sheets.join(" · ")}</p>}
              {profile ? <p className="text-[11px] leading-5 text-slate-500">上方为单条{external ? "视频模型费用" : "渲染费"}，另按文案模型实际用量结算。文案预估 {formatCny(templateEstimate, 2)}/条。</p>
                : <p className="text-xs text-red-600">暂时无法获取渲染报价，请刷新页面重试。</p>}
            </fieldset>
            <div className="flex flex-wrap items-center justify-between gap-3 rounded-[10px] bg-slate-50 px-3.5 py-2.5">
              <div className="flex items-center gap-1.5">
                <span className="text-xs font-medium text-slate-600">批量生成：</span>
                {[1, 3, 5].map((n) => (
                  <button
                    key={n}
                    type="button"
                    onClick={() => setBatchCount(n)}
                    className={`rounded-md px-2.5 py-1 text-xs font-medium transition-colors ${
                      batchCount === n
                        ? "bg-[#4F46E5] text-white"
                        : "border border-slate-200 bg-white text-slate-700"
                    }`}
                  >
                    {n} 条
                  </button>
                ))}
              </div>

              <label className="flex cursor-pointer items-center gap-2 text-xs font-medium text-slate-700">
                <span>抖音防搬运去重</span>
                <input
                  type="checkbox"
                  checked={dedupEnabled}
                  onChange={(e) => setDedupEnabled(e.target.checked)}
                  className="h-4 w-4 accent-emerald-500"
                />
              </label>
            </div>
          </div>

          <div className="space-y-3 pt-1">
            <div className="flex items-center justify-between rounded-[10px] bg-[#EEF2FF] px-3.5 py-2.5 text-xs text-[#4F46E5]">
              <span>{external && profile ? "共 " + (batchCount * profile.shots) + " 次视频调用 · " : ""}预计冻结 {batchCount} 条费用（按实结算）</span>
              <span className="font-mono font-bold">~{formatCny(estimatedTotal, 2)}</span>
            </div>
            <Button
              size="lg"
              disabled={submitting || uploading || !selectedTemplate || (!profile || !Number.isFinite(estimatedTotal)) || (isLocked && !selectedLlmModelId)}
              onClick={handleGenerate}
              className="w-full"
            >
              <Sparkles className="h-4 w-4" />
              {submitting ? "正在提交任务..." : `一键生成 ${batchCount} 条去重抖音视频`}
            </Button>
          </div>
        </Card>

        {/* Right Task Queue & Temp Downloads (7 cols) */}
        <Card className="flex flex-col justify-between p-6 lg:col-span-7">
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2.5">
                <h2 className="text-base font-bold text-slate-900">生成任务与服务端临时成片</h2>
                <Badge variant="warning">
                  <Clock className="h-3 w-3" />
                  临时保存 24h 自动清理
                </Badge>
              </div>
              <div className="flex items-center gap-2">
                <Button variant="secondary" size="sm" onClick={() => loadAll()}>
                  <RefreshCw className="h-3.5 w-3.5" />
                  刷新
                </Button>
                <Button variant="secondary" size="sm" onClick={handlePackZip}>
                  <Download className="h-3.5 w-3.5" />
                  全部打包下载 (ZIP)
                </Button>
              </div>
            </div>

            {tasks.length === 0 ? (
              <div className="flex flex-col items-center justify-center rounded-xl border border-dashed border-slate-200 py-20 text-center">
                <Video className="h-10 w-10 text-slate-300" />
                <p className="mt-3 text-sm font-medium text-slate-600">还没有生成记录</p>
                <p className="mt-1 text-xs text-slate-400">
                  在左侧上传别墅素材、点选预置提示词模板，即可一键批量出片
                </p>
              </div>
            ) : (
              <div className="space-y-3.5">
                {tasks.map((t) => {
                  const isDone = t.status === "COMPLETED";
                  const isFail = t.status === "FAILED";
                  const canDownload = isDone && t.fileStatus === "AVAILABLE" && t.downloadUrl;
                  return (
                    <div
                      key={t.id}
                      className={`flex flex-col gap-4 rounded-xl border p-4 sm:flex-row ${
                        !isDone && !isFail ? "border-[#4F46E5] bg-slate-50/70" : "border-slate-200 bg-white"
                      }`}
                    >
                      {/* 9:16 Cover */}
                      <div
                        role="button" tabIndex={canDownload ? 0 : -1} aria-label="播放成片预览"
                        onKeyDown={e => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); e.currentTarget.click(); } }}
                        onClick={() => { if (canDownload) { setOriginalPreview(!t.previewUrl); setPreviewError(false); setPreviewTask(t); } }}
                        className={`relative isolate overflow-hidden flex h-40 w-24 shrink-0 flex-col items-center justify-between rounded-lg p-2 text-white ${
                          canDownload
                            ? "cursor-pointer bg-gradient-to-br from-blue-900 to-indigo-600"
                            : isFail
                            ? "bg-red-950"
                            : "bg-slate-900"
                        }`}
                      >
                        {canDownload && t.coverUrl && <img src={t.coverUrl} loading="lazy" alt="" onError={e => {e.currentTarget.hidden = true;}} className="absolute inset-0 -z-10 h-full w-full object-cover" />}
                        <span className="self-start rounded bg-black/60 px-1.5 py-0.5 font-mono text-[9px]">
                          {t.engineType === "AI_VIDEO_API" ? "AI视频" : (profiles.find(p => p.code === t.complexity)?.width ?? 1080) + "P"}
                        </span>
                        {canDownload ? (
                          <div className="flex h-9 w-9 items-center justify-center rounded-full bg-white/90 text-slate-900 shadow">
                            <Play className="ml-0.5 h-4 w-4 fill-slate-900" />
                          </div>
                        ) : isFail ? (
                          <span className="text-xs font-bold text-red-300">失败</span>
                        ) : (
                          <div className="text-center">
                            <div className="font-mono text-base font-bold">{t.progressPct}%</div>
                            <div className="text-[10px] text-indigo-300">渲染中</div>
                          </div>
                        )}
                        <span className="rounded bg-black/50 px-1.5 py-0.5 font-mono text-[10px]">
                          {t.outputDurationSec ? `00:${String(Math.round(Number(t.outputDurationSec))).padStart(2, "0")}` : t.taskNo.slice(-4)}
                        </span>
                      </div>

                      {/* Right Details */}
                      <div className="flex min-w-0 flex-1 flex-col justify-between space-y-2.5">
                        <div className="flex items-start justify-between gap-2">
                          <div className="min-w-0">
                            <h3 className="truncate text-sm font-bold text-slate-900">
                              {t.generatedTitle || `任务 ${t.taskNo}`}
                            </h3>
                            <div className="mt-0.5 font-mono text-[11px] text-slate-400">
                              {t.taskNo} · {t.createdAt}
                            </div>
                          </div>
                          <Badge variant={isDone ? "success" : isFail ? "danger" : "info"}>
                            {isDone ? "已完成" : isFail ? "生成失败" : `${t.status} ${t.progressPct}%`}
                          </Badge>
                        </div>

                        {!isDone && !isFail && (
                          <div className="space-y-1.5">
                            <div className="h-2 w-full overflow-hidden rounded-full bg-slate-200">
                              <div
                                className="h-full rounded-full bg-[#4F46E5] transition-all duration-500"
                                style={{ width: `${Math.max(8, t.progressPct)}%` }}
                              />
                            </div>
                            <p className="text-xs font-medium text-[#4F46E5]">{t.statusMessage}</p>
                          </div>
                        )}

                        {isFail && (
                          <div className="flex items-center justify-between rounded-lg bg-red-50 px-3 py-2 text-xs text-red-600">
                            <span className="truncate">{t.statusMessage}</span>
                            <Button
                              size="sm"
                              variant="secondary"
                              onClick={async () => {
                                await api.retryTask(t.id);
                                showToast("已重新提交重试");
                                loadAll();
                              }}
                            >
                              重试
                            </Button>
                          </div>
                        )}

                        {isDone && (
                          <>
                            <div className="flex items-center justify-between gap-2 rounded-lg bg-slate-50 px-3 py-2 text-xs text-slate-600">
                              <p className="line-clamp-2">
                                {t.generatedCaption}{" "}
                                <span className="font-medium text-[#4F46E5]">
                                  {(t.generatedHashtags || []).join(" ")}
                                </span>
                              </p>
                              <button
                                onClick={async () => {
                                  await copyToClipboard(
                                    `${t.generatedTitle}\n${t.generatedCaption}\n${(t.generatedHashtags || []).join(" ")}`
                                  );
                                  showToast("已复制抖音标题、文案与话题标签");
                                }}
                                className="flex shrink-0 items-center gap-1 rounded border border-slate-200 bg-white px-2 py-1 text-[11px] font-medium text-slate-600 hover:bg-slate-100"
                              >
                                <Copy className="h-3 w-3" />
                                复制文案
                              </button>
                            </div>

                            <div className="flex flex-wrap items-center gap-x-4 gap-y-1 rounded-lg border border-slate-100 bg-slate-50/70 px-3 py-1.5 font-mono text-[11px]">
                              <span className="text-slate-700">
                                Token: {t.promptTokens}入 / {t.completionTokens}出 ({t.totalTokens})
                              </span>
                              <span className="font-bold text-[#4F46E5]">
                                实耗: {formatCny(t.billedCny, 3)}
                              </span>
                              {t.complexity && <span className="text-slate-600">{t.engineType === "AI_VIDEO_API" ? "AI 生成" : t.illustrated ? "图纸" : "混剪"} · {profiles.find(p => p.code === t.complexity)?.label}{t.engineType !== "AI_VIDEO_API" && " · 含渲染费 " + formatCny(t.renderFeeCny ?? 0, 2)}</span>}
                              {t.outputMd5 && (
                                <span className="text-emerald-600">
                                  去重MD5: #{t.outputMd5.slice(0, 6).toUpperCase()}
                                </span>
                              )}
                            </div>

                            <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5">
                              <span className="flex items-center gap-1 text-xs text-slate-500">
                                <Clock className="h-3.5 w-3.5 text-amber-500" />
                                {t.fileStatus === "AVAILABLE"
                                  ? `服务端临时保留：剩余 ${formatRemaining(t.expiresAt)}`
                                  : "临时文件已过期自动清理"}
                              </span>
                              {canDownload && (
                                <div className="flex items-center gap-2">
                                  <Button size="sm" variant="secondary" onClick={() => setQrTask(t)}>
                                    <QrCode className="h-3.5 w-3.5" />
                                    扫码存手机
                                  </Button>
                                  <Button
                                    size="sm"
                                    onClick={() => saveVideoToDevice(t.downloadUrl!, `${t.taskNo}.mp4`)}
                                  >
                                    <Download className="h-3.5 w-3.5" />
                                    下载 MP4
                                  </Button>
                                </div>
                              )}
                            </div>
                          </>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </Card>
      </div>

      {/* Mobile QR Code Modal */}
      {qrTask && qrTask.mobileQrUrl && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4">
          <div className="w-full max-w-xs rounded-2xl bg-white p-6 text-center shadow-2xl">
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-bold text-slate-900">手机扫码直接保存发抖音</h3>
              <button onClick={() => setQrTask(null)} className="text-slate-400 hover:text-slate-700">
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="my-5 flex justify-center rounded-xl bg-slate-50 p-5">
              <QRCodeSVG value={qrTask.mobileQrUrl} size={184} />
            </div>
            <p className="text-xs text-slate-500">
              微信 / 手机浏览器扫码免登录打开，一键保存 MP4 到相册并复制抖音文案
            </p>
            <p className="mt-2 font-mono text-[11px] text-amber-600">
              剩余有效时间：{formatRemaining(qrTask.expiresAt)}
            </p>
          </div>
        </div>
      )}

      {/* Video Player Preview Modal */}
      {previewTask && previewTask.downloadUrl && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/75 p-4">
          <div className="relative w-full max-w-sm overflow-hidden rounded-2xl bg-black shadow-2xl">
            <button
              onClick={() => setPreviewTask(null)}
              className="absolute right-3 top-3 z-10 rounded-full bg-black/60 p-1.5 text-white hover:bg-black"
            >
              <X className="h-4 w-4" />
            </button>
            <div className="bg-slate-900 px-4 py-3 text-xs text-white">
              {originalPreview ? "原片预览" : "压缩预览 · 首次加载需要转码"}
              {!originalPreview && <button className="ml-3 text-indigo-200 underline" onClick={() => setOriginalPreview(true)}>切换原片</button>}
            </div>
            {previewError ? <p className="p-8 text-sm text-white">视频加载失败，请刷新任务列表后重试</p> : (
              <video src={originalPreview ? previewTask.downloadUrl : previewTask.previewUrl} poster={previewTask.coverUrl}
                onError={() => originalPreview ? setPreviewError(true) : setOriginalPreview(true)}
                controls autoPlay playsInline className="max-h-[72vh] w-full" />
            )}
            <div className="flex items-center justify-between bg-slate-900 px-4 py-3 text-white">
              <span className="truncate text-xs">{previewTask.generatedTitle}</span>
              <Button
                size="sm"
                onClick={() => saveVideoToDevice(previewTask.downloadUrl!, `${previewTask.taskNo}.mp4`)}
              >
                下载
              </Button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
