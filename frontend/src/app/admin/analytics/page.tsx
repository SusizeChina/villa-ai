"use client";

import React, { useEffect, useState } from "react";
import { Download } from "lucide-react";
import { AdminShell } from "@/components/admin-shell";
import { api, getAccessToken } from "@/lib/api";
import { formatCny, formatRemaining } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Card } from "@/components/ui/card";

const BAR_COLORS = ["bg-blue-600", "bg-[#4F46E5]", "bg-emerald-500", "bg-violet-600", "bg-sky-500"];

export default function AdminAnalyticsPage() {
  const [days, setDays] = useState(7);
  const [overview, setOverview] = useState<Awaited<ReturnType<typeof api.getAnalyticsOverview>> | null>(null);
  const [ledger, setLedger] = useState<Awaited<ReturnType<typeof api.getAnalyticsLedger>> | null>(null);

  useEffect(() => {
    Promise.all([api.getAnalyticsOverview(days), api.getAnalyticsLedger(1, 15, days)])
      .then(([ov, lg]) => {
        setOverview(ov);
        setLedger(lg);
      })
      .catch(() => {});
  }, [days]);

  async function handleExportCsv() {
    const token = getAccessToken();
    const res = await fetch(api.exportCsvUrl(days), {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    });
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `villa-ai-token-bill-${days}d.csv`;
    a.click();
    URL.revokeObjectURL(url);
  }

  const kpi = overview?.kpi;
  const trend = overview?.dailyTrend || [];
  const maxVideos = Math.max(1, ...trend.map((d) => d.videoCount));

  return (
    <AdminShell>
      <div className="space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h1 className="text-2xl font-bold text-slate-900">Token 消耗与视频成本统计</h1>
            <p className="mt-1 text-xs text-slate-500">
              实时度量每次视频生成的 Token 消耗、折合人民币成本与各代理商 / 厂商用量分布
            </p>
          </div>
          <div className="flex items-center gap-2.5">
            <div className="flex rounded-[10px] border border-slate-200 bg-white p-1">
              {[7, 30, 90].map((d) => (
                <button
                  key={d}
                  onClick={() => setDays(d)}
                  className={`rounded-md px-3 py-1 text-xs font-medium ${
                    days === d ? "bg-[#4F46E5] text-white" : "text-slate-600 hover:text-slate-900"
                  }`}
                >
                  近 {d} 天
                </button>
              ))}
            </div>
            <Button variant="secondary" size="sm" onClick={handleExportCsv}>
              <Download className="h-3.5 w-3.5" />
              导出账单 CSV
            </Button>
          </div>
        </div>

        {/* 4 KPI Cards matching Figma Screen 05 */}
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
          <Card className="p-5">
            <div className="text-xs font-medium text-slate-500">累计生成视频数</div>
            <div className="mt-2 font-mono text-3xl font-bold text-slate-900">
              {(kpi?.totalVideos || 0).toLocaleString()} 条
            </div>
            <div className="mt-1.5 text-xs text-emerald-600">近 {days} 天已完成渲染成片</div>
          </Card>

          <Card className="p-5">
            <div className="text-xs font-medium text-slate-500">累计消耗 Token</div>
            <div className="mt-2 font-mono text-3xl font-bold text-slate-900">
              {(kpi?.totalTokens || 0).toLocaleString()}
            </div>
            <div className="mt-1.5 font-mono text-xs text-slate-500">
              入 {(kpi?.totalPromptTokens || 0).toLocaleString()} / 出 {(kpi?.totalCompletionTokens || 0).toLocaleString()}
            </div>
          </Card>

          <Card className="p-5">
            <div className="text-xs font-medium text-slate-500">总计 API 真实成本</div>
            <div className="mt-2 font-mono text-3xl font-bold text-slate-900">
              {formatCny(kpi?.totalCostCny, 3)}
            </div>
            <div className="mt-1.5 font-mono text-xs text-emerald-600">
              对外折算计费：{formatCny(kpi?.totalBilledCny, 3)}
            </div>
          </Card>

          <Card className="border-[#4F46E5]/30 bg-[#EEF2FF]/40 p-5">
            <div className="text-xs font-medium text-[#4F46E5]">单条视频平均成本</div>
            <div className="mt-2 font-mono text-3xl font-bold text-[#4F46E5]">
              {formatCny(kpi?.avgCostPerVideoCny, 3)}
            </div>
            <div className="mt-1.5 text-xs text-slate-600">BigDecimal 6位小数单价快照核算</div>
          </Card>
        </div>

        {/* Row 2: Bar Chart + Provider Cost Share */}
        <div className="grid grid-cols-1 gap-5 xl:grid-cols-12">
          <Card className="p-5 xl:col-span-8">
            <div className="flex items-center justify-between">
              <h2 className="text-sm font-bold text-slate-900">近 {days} 天视频产量与每日费用趋势</h2>
              <span className="text-[11px] text-slate-400">柱高 = 成片条数 · 顶部 = 当日成本</span>
            </div>
            <div className="mt-6 flex h-52 items-end justify-between gap-2 overflow-x-auto px-2">
              {trend.slice(-14).map((item, idx, arr) => {
                const isLast = idx === arr.length - 1;
                const hPct = Math.max(8, Math.round((item.videoCount / maxVideos) * 100));
                return (
                  <div key={item.date} className="flex min-w-[44px] flex-1 flex-col items-center gap-1.5">
                    <span className={`font-mono text-[10px] font-bold ${isLast ? "text-[#4F46E5]" : "text-slate-500"}`}>
                      ¥{Number(item.costCny).toFixed(2)}
                    </span>
                    <div className="flex h-36 w-full max-w-[46px] items-end">
                      <div
                        className={`w-full rounded-t-lg transition-all ${
                          isLast ? "bg-[#4F46E5]" : "bg-indigo-300/80"
                        }`}
                        style={{ height: `${hPct}%` }}
                      />
                    </div>
                    <span className="text-[10px] text-slate-500">
                      {item.label} ({item.videoCount})
                    </span>
                  </div>
                );
              })}
            </div>
          </Card>

          <Card className="space-y-4 p-5 xl:col-span-4">
            <h2 className="text-sm font-bold text-slate-900">各厂商 API 费用占比分布</h2>
            {(overview?.providerShare || []).length === 0 ? (
              <div className="py-12 text-center text-xs text-slate-400">暂无 API 消耗记录</div>
            ) : (
              <div className="space-y-3.5">
                {(overview?.providerShare || []).map((p, i) => (
                  <div key={p.providerCode} className="space-y-1.5">
                    <div className="flex items-center justify-between text-xs">
                      <span className="font-medium uppercase text-slate-700">{p.providerCode}</span>
                      <span className="font-mono font-bold text-slate-900">
                        {formatCny(p.costCny, 3)} ({p.percent}%)
                      </span>
                    </div>
                    <div className="h-2 w-full overflow-hidden rounded-full bg-slate-100">
                      <div
                        className={`h-full rounded-full ${BAR_COLORS[i % BAR_COLORS.length]}`}
                        style={{ width: `${Math.max(4, Number(p.percent))}%` }}
                      />
                    </div>
                  </div>
                ))}
              </div>
            )}
          </Card>
        </div>

        {/* Row 3: Granular Per-Video Token & Cost Audit Table */}
        <Card className="p-5">
          <div className="mb-4 flex items-center justify-between">
            <h2 className="text-sm font-bold text-slate-900">每次视频生成 Token 与费用明细记录</h2>
            <span className="text-xs text-slate-400">共 {ledger?.total || 0} 条记录</span>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="rounded-lg bg-slate-50 text-slate-500">
                  <th className="px-3 py-2.5 font-semibold">任务编号 / 时间</th>
                  <th className="px-3 py-2.5 font-semibold">用户 / 代理</th>
                  <th className="px-3 py-2.5 font-semibold">预置模板</th>
                  <th className="px-3 py-2.5 font-semibold">执行引擎</th>
                  <th className="px-3 py-2.5 font-semibold">Token (入/出)</th>
                  <th className="px-3 py-2.5 font-semibold">实耗成本</th>
                  <th className="px-3 py-2.5 font-semibold">临时文件状态</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {(ledger?.records || []).length === 0 ? (
                  <tr>
                    <td colSpan={7} className="py-10 text-center text-slate-400">
                      暂无视频生成消耗流水，去用户工作台生成一条即可实时度量
                    </td>
                  </tr>
                ) : (
                  (ledger?.records || []).map((r) => (
                    <tr key={r.id} className="hover:bg-slate-50/60">
                      <td className="px-3 py-3 font-mono text-slate-600">
                        <div>{r.taskNo}</div>
                        <div className="text-[10px] text-slate-400">{r.createdAt}</div>
                      </td>
                      <td className="px-3 py-3 font-medium text-slate-900">{r.userName}</td>
                      <td className="px-3 py-3 text-slate-700">{r.templateName}</td>
                      <td className="px-3 py-3 font-mono text-slate-500">{r.engineType}</td>
                      <td className="px-3 py-3 font-mono text-slate-800">
                        {r.promptTokens} / {r.completionTokens} ({r.totalTokens})
                      </td>
                      <td className="px-3 py-3 font-mono font-bold text-[#4F46E5]">
                        {formatCny(r.costCny, 4)}
                      </td>
                      <td className="px-3 py-3">
                        <Badge
                          variant={
                            r.fileStatus === "AVAILABLE"
                              ? "success"
                              : r.fileStatus === "EXPIRED"
                              ? "neutral"
                              : "warning"
                          }
                        >
                          {r.fileStatus === "AVAILABLE"
                            ? `可下载 · 剩${formatRemaining(r.expiresAt)}`
                            : r.fileStatus === "EXPIRED"
                            ? "已自动清理"
                            : r.status}
                        </Badge>
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </Card>
      </div>
    </AdminShell>
  );
}
