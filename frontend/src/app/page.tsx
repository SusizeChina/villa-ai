"use client";

import { useEffect } from "react";
import { useRouter } from "next/navigation";
import { getStoredUser } from "@/lib/api";

export default function HomePage() {
  const router = useRouter();
  useEffect(() => {
    const user = getStoredUser();
    if (!user) {
      router.replace("/login/");
    } else if (user.roles?.includes("ADMIN")) {
      router.replace("/admin/analytics/");
    } else {
      router.replace("/studio/");
    }
  }, [router]);

  return (
    <div className="flex min-h-screen items-center justify-center bg-[#F5F7FA] text-sm text-slate-500">
      正在进入乡墅智影 AI 工作台...
    </div>
  );
}
