import { clsx, type ClassValue } from "clsx";
import { twMerge } from "tailwind-merge";

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

export function formatCny(val?: number | string | null, digits = 3): string {
  const num = Number(val ?? 0);
  if (Number.isNaN(num)) return "¥0.000";
  return `¥${num.toFixed(digits)}`;
}

export function formatRemaining(expiresAt?: string | null): string {
  if (!expiresAt) return "已过期";
  const diffMs = new Date(expiresAt.replace(" ", "T")).getTime() - Date.now();
  if (diffMs <= 0) return "即将清理";
  const hrs = Math.floor(diffMs / 3600000);
  const mins = Math.floor((diffMs % 3600000) / 60000);
  return `${hrs}小时${mins}分`;
}

/**
 * 统一设备保存方法：Web 端触发浏览器下载；后续打包 Capacitor 原生 App 时可无缝桥接原生相册保存。
 */
export function saveVideoToDevice(url: string, filename: string) {
  const sep = url.includes("?") ? "&" : "?";
  const downloadUrl = url.includes("attachment=") ? url : `${url}${sep}attachment=true`;
  const a = document.createElement("a");
  a.href = downloadUrl;
  a.download = filename;
  a.rel = "noopener";
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
}

export async function copyToClipboard(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    const ta = document.createElement("textarea");
    ta.value = text;
    document.body.appendChild(ta);
    ta.select();
    const ok = document.execCommand("copy");
    document.body.removeChild(ta);
    return ok;
  }
}
