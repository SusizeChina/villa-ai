import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // 纯静态导出模式：Nginx 直接托管极省内存，且原生兼容 Capacitor 打包 iOS/Android App
  output: "export",
  trailingSlash: true,
  images: {
    unoptimized: true,
  },
};

export default nextConfig;
