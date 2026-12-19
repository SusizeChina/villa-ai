"use client";

import React, { useEffect, useState } from "react";
import {
  ExternalLink,
  HardDrive,
  MessageSquare,
  Send,
  ShieldCheck,
  Trash2,
} from "lucide-react";
import { AdminShell } from "@/components/admin-shell";
import { api } from "@/lib/api";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Card, Input } from "@/components/ui/card";

export default function AdminFilesSmsAuditPage() {
  const [tab, setTab] = useState<"SMS_CAPTCHA" | "STORAGE" | "AUDIT">("SMS_CAPTCHA");
  const [storage, setStorage] = useState<Awaited<ReturnType<typeof api.getStorageStats>> | null>(null);
  const [smsCfg, setSmsCfg] = useState<Record<string, unknown>>({});
  const [testPhone, setTestPhone] = useState("13800136210");
  const [audits, setAudits] = useState<Array<Record<string, unknown>>>([]);
  const [toast, setToast] = useState("");

  async function loadAll() {
    const [st, sms, aud] = await Promise.all([
      api.getStorageStats(),
      api.getSmsConfig(),
      api.listAuditLogs(1, 25),
    ]);
    setStorage(st);
    setSmsCfg(sms);
    setAudits(aud.records || []);
  }

  useEffect(() => {
    loadAll();
  }, []);

  function showToast(msg: string) {
    setToast(msg);
    setTimeout(() => setToast(""), 3000);
  }

  async function handleCleanup() {
    const res = await api.cleanupExpiredFiles();
    showToast(`清理完成：共删除 ${res.cleanedCount} 个过期临时视频，释放 ${res.freedMb} MB`);
    loadAll();
  }

  async function handleSaveSms(e: React.FormEvent) {
    e.preventDefault();
    await api.saveSmsConfig(smsCfg);
    showToast("阿里云短信配置已加密保存并即时生效");
    loadAll();
  }

  async function handleTestSms() {
    const res = await api.sendTestSms(testPhone);
    showToast(res.success ? `测试短信发送成功 (${res.bizId})` : `发送失败：${res.error}`);
  }

  return (
    <AdminShell>
      <div className="space-y-5">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">临时文件存储 / 短信服务 / 审计日志</h1>
          <p className="mt-1 text-xs text-slate-500">
            登录防刷已内置开源图形验证码（免配置）；此处管理阿里云短信凭证、临时文件清理及管理员操作审计日志
          </p>
        </div>

        {toast && (
          <div className="rounded-xl bg-slate-900 px-4 py-2.5 text-xs font-medium text-white shadow">
            {toast}
          </div>
        )}

        <div className="flex flex-wrap gap-2">
          {[
            ["SMS_CAPTCHA", "阿里云短信配置", MessageSquare],
            ["STORAGE", "服务端临时存储", HardDrive],
            ["AUDIT", "管理员操作审计日志", ShieldCheck],
          ].map(([k, lbl, Icon]) => {
            const Ic = Icon as React.ComponentType<{ className?: string }>;
            return (
              <button
                key={String(k)}
                onClick={() => setTab(k as "SMS_CAPTCHA" | "STORAGE" | "AUDIT")}
                className={`flex items-center gap-1.5 rounded-full px-4 py-1.5 text-xs font-medium transition-colors ${
                  tab === k
                    ? "bg-[#0F172A] text-white"
                    : "border border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
                }`}
              >
                <Ic className="h-3.5 w-3.5" />
                {String(lbl)}
              </button>
            );
          })}
        </div>

        {tab === "SMS_CAPTCHA" && (
          <div className="max-w-2xl">
            {/* 阿里云短信后台配置卡片 */}
            <Card className="p-6">
              <div className="mb-4 flex flex-wrap items-start justify-between gap-2 border-b border-slate-100 pb-4">
                <div className="flex items-center gap-2.5">
                  <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-emerald-50 text-emerald-600">
                    <MessageSquare className="h-5 w-5" />
                  </div>
                  <div>
                    <h2 className="text-base font-bold text-slate-900">阿里云短信服务 (Dysmsapi)</h2>
                    <p className="text-[11px] text-slate-500">
                      支持登录验证码发送，以及批量成片完成、充值到账等异步业务通知
                    </p>
                  </div>
                </div>
                <a
                  href="https://dysms.console.aliyun.com/overview"
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex items-center gap-1 rounded-md bg-emerald-50 px-2.5 py-1.5 text-xs font-medium text-emerald-700 hover:bg-emerald-100"
                >
                  申请阿里云短信 API
                  <ExternalLink className="h-3 w-3" />
                </a>
              </div>

              <form onSubmit={handleSaveSms} className="space-y-4">
                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <div className="space-y-1">
                    <label className="text-xs font-medium text-slate-600">短信通道模式</label>
                    <select
                      value={String(smsCfg.provider || "mock")}
                      onChange={(e) => setSmsCfg({ ...smsCfg, provider: e.target.value })}
                      className="h-10 w-full rounded-[10px] border border-slate-200 bg-slate-50 px-3 text-xs font-medium text-slate-800"
                    >
                      <option value="mock">MOCK（本地开发调试，不扣短信费）</option>
                      <option value="aliyun">ALIYUN（阿里云 Dysmsapi 生产通道）</option>
                    </select>
                  </div>
                  <div className="space-y-1">
                    <label className="text-xs font-medium text-slate-600">阿里云短信签名 (SignName)</label>
                    <Input
                      value={String(smsCfg.signName || "")}
                      onChange={(e) => setSmsCfg({ ...smsCfg, signName: e.target.value })}
                    />
                  </div>
                </div>

                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <div className="space-y-1">
                    <label className="text-xs font-medium text-slate-600">RAM AccessKeyId</label>
                    <Input
                      value={String(smsCfg.accessKeyId || "")}
                      onChange={(e) => setSmsCfg({ ...smsCfg, accessKeyId: e.target.value })}
                      className="font-mono text-xs"
                    />
                  </div>
                  <div className="space-y-1">
                    <label className="text-xs font-medium text-slate-600">RAM AccessKeySecret（AES 加密）</label>
                    <Input
                      type="password"
                      placeholder={String(smsCfg.accessKeySecretMasked || "留空保持原密钥")}
                      onChange={(e) => setSmsCfg({ ...smsCfg, accessKeySecret: e.target.value })}
                      className="font-mono text-xs"
                    />
                  </div>
                </div>

                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <div className="space-y-1">
                    <label className="text-xs font-medium text-slate-600">登录验证码模板码</label>
                    <Input
                      placeholder="SMS_xxxxxxxx"
                      value={String(smsCfg.tplLogin || "")}
                      onChange={(e) => setSmsCfg({ ...smsCfg, tplLogin: e.target.value })}
                      className="font-mono text-xs"
                    />
                  </div>
                  <div className="space-y-1">
                    <label className="text-xs font-medium text-slate-600">批量成片完成通知模板码</label>
                    <Input
                      placeholder="SMS_xxxxxxxx"
                      value={String(smsCfg.tplVideoDone || "")}
                      onChange={(e) => setSmsCfg({ ...smsCfg, tplVideoDone: e.target.value })}
                      className="font-mono text-xs"
                    />
                  </div>
                </div>

                <div className="flex flex-wrap gap-4 pt-1 text-xs text-slate-700">
                  <label className="flex cursor-pointer items-center gap-2">
                    <input
                      type="checkbox"
                      checked={Boolean(smsCfg.notifyVideoDone)}
                      onChange={(e) => setSmsCfg({ ...smsCfg, notifyVideoDone: e.target.checked })}
                      className="accent-[#4F46E5]"
                    />
                    批量视频完成通知
                  </label>
                  <label className="flex cursor-pointer items-center gap-2">
                    <input
                      type="checkbox"
                      checked={Boolean(smsCfg.notifyRecharge)}
                      onChange={(e) => setSmsCfg({ ...smsCfg, notifyRecharge: e.target.checked })}
                      className="accent-[#4F46E5]"
                    />
                    充值到账通知
                  </label>
                  <label className="flex cursor-pointer items-center gap-2">
                    <input
                      type="checkbox"
                      checked={Boolean(smsCfg.allowSmsAutoRegister)}
                      onChange={(e) => setSmsCfg({ ...smsCfg, allowSmsAutoRegister: e.target.checked })}
                      className="accent-[#4F46E5]"
                    />
                    允许未建档手机号自动注册
                  </label>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-100 pt-4">
                  <div className="flex items-center gap-2">
                    <Input
                      value={testPhone}
                      onChange={(e) => setTestPhone(e.target.value)}
                      placeholder="测试手机号"
                      className="h-9 w-36 font-mono text-xs"
                    />
                    <Button type="button" variant="secondary" size="sm" onClick={handleTestSms}>
                      <Send className="h-3.5 w-3.5" />
                      发送测试短信
                    </Button>
                  </div>
                  <Button type="submit">保存短信配置</Button>
                </div>
              </form>
            </Card>
          </div>
        )}

        {tab === "STORAGE" && (
          <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
            <Card className="p-5">
              <div className="text-xs text-slate-500">当前存储模式</div>
              <div className="mt-2 font-mono text-2xl font-bold text-slate-900">
                {storage?.storageType || "LOCAL"}（本地磁盘）
              </div>
              <div className="mt-1 text-xs text-slate-400">二期改 .env STORAGE_TYPE=s3 即可无缝切 OSS</div>
            </Card>
            <Card className="p-5">
              <div className="text-xs text-slate-500">临时成片占用 / 素材占用</div>
              <div className="mt-2 font-mono text-2xl font-bold text-[#4F46E5]">
                {storage?.tempUsedMb ?? 0} MB / {storage?.assetsUsedMb ?? 0} MB
              </div>
              <div className="mt-1 text-xs text-slate-500">
                当前可下载临时成片：{storage?.availableTempVideos ?? 0} 条
              </div>
            </Card>
            <Card className="flex flex-col justify-between p-5">
              <div>
                <div className="text-xs text-slate-500">已到期等待清理成片</div>
                <div className="mt-2 font-mono text-2xl font-bold text-amber-600">
                  {storage?.expiredPendingCleanup ?? 0} 条
                </div>
              </div>
              <Button variant="secondary" size="sm" onClick={handleCleanup} className="mt-3 w-fit">
                <Trash2 className="h-3.5 w-3.5" />
                立即手动清理过期文件
              </Button>
            </Card>
          </div>
        )}

        {tab === "AUDIT" && (
          <Card className="p-5">
            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="bg-slate-50 text-slate-500">
                    <th className="px-3 py-2">时间</th>
                    <th className="px-3 py-2">操作人</th>
                    <th className="px-3 py-2">模块 / 动作</th>
                    <th className="px-3 py-2">请求路径 & IP</th>
                    <th className="px-3 py-2">耗时</th>
                    <th className="px-3 py-2">结果</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {audits.map((a) => (
                    <tr key={String(a.id)}>
                      <td className="px-3 py-2.5 font-mono text-slate-500">{String(a.createdAt)}</td>
                      <td className="px-3 py-2.5 font-medium text-slate-900">{String(a.operatorName)}</td>
                      <td className="px-3 py-2.5 font-mono">
                        <Badge variant="info" className="mr-1">
                          {String(a.module)}
                        </Badge>
                        {String(a.action)}
                      </td>
                      <td className="px-3 py-2.5 font-mono text-slate-500">
                        {String(a.requestMethod)} {String(a.requestUri)} ({String(a.clientIp)})
                      </td>
                      <td className="px-3 py-2.5 font-mono">{String(a.latencyMs)}ms</td>
                      <td className="px-3 py-2.5">
                        <Badge variant={Number(a.success) === 1 ? "success" : "danger"}>
                          {Number(a.success) === 1 ? "成功" : "失败"}
                        </Badge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </Card>
        )}
      </div>
    </AdminShell>
  );
}
