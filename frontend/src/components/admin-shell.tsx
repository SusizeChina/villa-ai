"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import {
  BarChart3,
  Plug,
  Sparkles,
  Users,
  FolderClock,
  Video,
  ArrowLeftRight,
  LogOut,
} from "lucide-react";
import { api, clearAuthSession, getStoredUser, type UserProfile } from "@/lib/api";
import { cn } from "@/lib/utils";

const NAV_ITEMS = [
  { href: "/admin/analytics/", label: "Token 与费用统计", icon: BarChart3 },
  { href: "/admin/providers/", label: "模型与 API 厂商", icon: Plug },
  { href: "/admin/prompts/", label: "预置提示词模板", icon: Sparkles },
  { href: "/admin/users/", label: "代理用户与钱包", icon: Users },
  { href: "/admin/files/", label: "临时文件 / 短信 / 审计", icon: FolderClock },
];

export function AdminShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const router = useRouter();
  const [user, setUser] = useState<UserProfile | null>(null);

  useEffect(() => {
    const u = getStoredUser();
    if (!u || !u.roles?.includes("ADMIN")) {
      router.replace("/login/");
      return;
    }
    setUser(u);
  }, [router]);

  async function handleLogout() {
    try {
      await api.logout();
    } catch {}
    clearAuthSession();
    router.replace("/login/");
  }

  return (
    <div className="flex min-h-screen bg-[#F5F7FA]">
      {/* Dark Slate Admin Sidebar matching Figma Screen 03-05 */}
      <aside className="sticky top-0 flex h-screen w-[244px] shrink-0 flex-col justify-between bg-[#0F172A] px-4 py-5 text-white">
        <div className="space-y-6">
          <div className="flex items-center gap-2.5 px-1.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-[9px] bg-[#4F46E5]">
              <Video className="h-5 w-5 text-white" />
            </div>
            <div>
              <div className="text-[15px] font-bold leading-tight">乡墅智影 AI</div>
              <div className="text-[11px] font-medium text-slate-400">系统管理控制台</div>
            </div>
          </div>

          <nav className="space-y-1.5">
            {NAV_ITEMS.map((item) => {
              const Icon = item.icon;
              const active = pathname?.startsWith(item.href.replace(/\/$/, ""));
              return (
                <Link
                  key={item.href}
                  href={item.href}
                  className={cn(
                    "flex items-center gap-3 rounded-[10px] px-3.5 py-2.5 text-[13px] font-medium transition-colors",
                    active
                      ? "bg-[#4F46E5] font-bold text-white"
                      : "text-slate-300 hover:bg-slate-800 hover:text-white"
                  )}
                >
                  <Icon className={cn("h-4 w-4", active ? "text-white" : "text-slate-400")} />
                  {item.label}
                </Link>
              );
            })}
          </nav>
        </div>

        <div className="space-y-3">
          <Link
            href="/studio/"
            className="flex w-full items-center justify-center gap-2 rounded-[10px] border border-slate-700 bg-slate-800/80 py-2 text-xs font-medium text-slate-200 transition-colors hover:bg-slate-700"
          >
            <ArrowLeftRight className="h-3.5 w-3.5" />
            切换预览普通用户端
          </Link>

          <div className="flex items-center justify-between px-1.5 pt-1">
            <div className="flex items-center gap-2.5">
              <div className="flex h-8 w-8 items-center justify-center rounded-full bg-[#7C3AED] text-xs font-bold">
                管
              </div>
              <div className="min-w-0">
                <div className="truncate text-[13px] font-bold">{user?.displayName || "超级管理员"}</div>
                <div className="truncate font-mono text-[11px] text-slate-400">{user?.username || "admin"}</div>
              </div>
            </div>
            <button
              onClick={handleLogout}
              title="退出登录"
              className="rounded-lg p-1.5 text-slate-400 hover:bg-slate-800 hover:text-white"
            >
              <LogOut className="h-4 w-4" />
            </button>
          </div>
        </div>
      </aside>

      <main className="min-w-0 flex-1 p-7">{children}</main>
    </div>
  );
}
