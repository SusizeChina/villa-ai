"use client";

import React, { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import { Clock, Copy, Download, Video } from "lucide-react";
import { api } from "@/lib/api";
import { copyToClipboard, formatRemaining, saveVideoToDevice } from "@/lib/utils";
import { Button } from "@/components/ui/button";

function MobileDownloadInner() {
  const params = useSearchParams();
  const [meta, setMeta] = useState<Awaited<ReturnType<typeof api.getMobileDownloadMeta>> | null>(null);
  const [error, setError] = useState("");
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    const taskId = params.get("taskId") || "";
    const exp = params.get("exp") || "";
    const sig = params.get("sig") || "";
    if (!taskId || !exp || !sig) {
      setError("下载链接参数不完整");
      return;
    }
    api
      .getMobileDownloadMeta(taskId, exp, sig)
      .then(setMeta)
      .catch((e: unknown) => setError(e instanceof Error ? e.message : "临时链接已过期"));
  }, [params]);

  if (error) {
    return (
      <div className="flex min-h-screen flex-col items-center justify-center bg-slate-950 p-6 text-center text-white">
        <Video className="h-10 w-10 text-slate-500" />
        <p className="mt-4 text-sm font-medium text-red-400">{error}</p>
      </div>
    );
  }

  if (!meta) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-slate-950 text-xs text-slate-400">
        正在加载临时成片...
      </div>
    );
  }

  return (
    <div className="mx-auto flex min-h-screen max-w-md flex-col justify-between bg-slate-950 p-4 text-white">
      <div className="space-y-4">
        <div className="flex items-center justify-between">
          <span className="text-sm font-bold">乡墅智影 AI · 成片直取</span>
          <span className="flex items-center gap-1 rounded-full bg-amber-500/20 px-2.5 py-1 text-[11px] text-amber-300">
            <Clock className="h-3 w-3" />
            剩余 {formatRemaining(meta.expiresAt)}
          </span>
        </div>

        <div className="overflow-hidden rounded-2xl bg-black">
          <video src={meta.streamUrl} controls playsInline className="max-h-[58vh] w-full" />
        </div>

        <div className="space-y-2 rounded-xl bg-slate-900 p-4">
          <div className="text-sm font-bold">{meta.title}</div>
          <p className="text-xs leading-5 text-slate-300">{meta.caption}</p>
          <div className="text-xs font-medium text-indigo-400">{(meta.hashtags || []).join(" ")}</div>
        </div>
      </div>

      <div className="mt-5 grid grid-cols-2 gap-3 pb-4">
        <Button
          variant="secondary"
          onClick={async () => {
            await copyToClipboard(`${meta.title}\n${meta.caption}\n${(meta.hashtags || []).join(" ")}`);
            setCopied(true);
            setTimeout(() => setCopied(false), 2000);
          }}
        >
          <Copy className="h-4 w-4" />
          {copied ? "已复制文案" : "复制抖音文案"}
        </Button>
        <Button onClick={() => saveVideoToDevice(meta.downloadUrl, `${meta.taskNo}.mp4`)}>
          <Download className="h-4 w-4" />
          保存视频 MP4
        </Button>
      </div>
    </div>
  );
}

export default function MobileDownloadPage() {
  return (
    <Suspense fallback={<div className="flex min-h-screen items-center justify-center bg-slate-950 text-xs text-slate-400">加载中...</div>}>
      <MobileDownloadInner />
    </Suspense>
  );
}
