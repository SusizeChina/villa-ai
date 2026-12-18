import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "乡墅智影 AI · 短视频批量生成工作台",
  description: "面向乡村别墅建设行业的 Web 端 AI 矩阵短视频批量生产与成本核算平台",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="zh-CN">
      <body className="min-h-screen font-sans">{children}</body>
    </html>
  );
}
