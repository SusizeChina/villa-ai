import fs from "node:fs";
import path from "node:path";
import type { NextConfig } from "next";

function stripWrappingQuotes(rawValue: string): string {
  const trimmed = rawValue.trim();
  if (!trimmed) return "";

  const quote = trimmed[0];
  if (quote === '"' || quote === "'") {
    let escaped = false;
    for (let i = 1; i < trimmed.length; i += 1) {
      const ch = trimmed[i];
      if (quote === '"' && ch === "\\" && !escaped) {
        escaped = true;
        continue;
      }
      if (ch === quote && !escaped) {
        const inner = trimmed.slice(1, i);
        if (quote === '"') {
          return inner
            .replace(/\\n/g, "\n")
            .replace(/\\r/g, "\r")
            .replace(/\\t/g, "\t")
            .replace(/\\"/g, '"')
            .replace(/\\\\/g, "\\");
        }
        return inner;
      }
      escaped = false;
    }
    return trimmed.slice(1);
  }

  // Unquoted value: strip inline comment only when preceded by whitespace (keeps URL fragments)
  const inlineCommentIdx = trimmed.search(/\s+#/);
  return (inlineCommentIdx >= 0 ? trimmed.slice(0, inlineCommentIdx) : trimmed).trim();
}

function parseDotEnv(content: string): Record<string, string> {
  const parsed: Record<string, string> = {};
  const normalized = content.replace(/^\uFEFF/, "").replace(/\r\n?/g, "\n");

  for (const rawLine of normalized.split("\n")) {
    const line = rawLine.trim();
    if (!line || line.startsWith("#")) continue;

    const withoutExport = line.startsWith("export ") ? line.slice(7).trim() : line;
    const eqIndex = withoutExport.indexOf("=");
    if (eqIndex <= 0) continue;

    const key = withoutExport.slice(0, eqIndex).trim();
    if (!/^[A-Za-z_][A-Za-z0-9_]*$/.test(key)) continue;

    parsed[key] = stripWrappingQuotes(withoutExport.slice(eqIndex + 1));
  }

  return parsed;
}

function loadRepoRootEnv(): Record<string, string> {
  const injectedPublicEnv: Record<string, string> = {};
  const repoRootDir = path.resolve(__dirname, "..");
  const envMode =
    process.env.NODE_ENV === "production"
      ? "production"
      : process.env.NODE_ENV === "test"
        ? "test"
        : "development";
  const envFiles = [
    `.env.${envMode}.local`,
    ...(envMode !== "test" ? [".env.local"] : []),
    `.env.${envMode}`,
    ".env",
    ".env.example", // 无本地 .env 的 CI 检查仅使用模板中的模式
  ];

  for (const filename of envFiles) {
    const envPath = path.join(repoRootDir, filename);
    if (!fs.existsSync(envPath) || !fs.statSync(envPath).isFile()) continue;

    const parsed = parseDotEnv(fs.readFileSync(envPath, "utf8"));
    for (const [key, value] of Object.entries(parsed)) {
      if (filename === ".env.example" && key !== "NEXT_PUBLIC_PROVIDER_MODE") continue;
      if (key === "NEXT_PUBLIC_PROVIDER_MODE" && filename !== ".env" && filename !== ".env.example") continue;
      if (key === "NEXT_PUBLIC_LOCKED_PROVIDER_API_KEY") continue;
      const isFrontendVar = key.startsWith("NEXT_PUBLIC_") || key === "DEV_BACKEND_URL" || key === "BACKEND_PORT";
      if (!isFrontendVar || process.env[key] !== undefined) continue;

      process.env[key] = value;
      if (key.startsWith("NEXT_PUBLIC_")) {
        injectedPublicEnv[key] = value;
      }
    }
  }

  return injectedPublicEnv;
}

// 该配置仅由后端使用，禁止 Next.js 将其内联到客户端。
delete process.env.NEXT_PUBLIC_LOCKED_PROVIDER_API_KEY;
const rootPublicEnv = loadRepoRootEnv();
if (!["locked", "local", "custom"].includes(process.env.NEXT_PUBLIC_PROVIDER_MODE ?? "")) {
  throw new Error("请在根目录 .env 将 NEXT_PUBLIC_PROVIDER_MODE 设置为 locked、local 或 custom");
}
const isProd = process.env.NODE_ENV === "production";
const devBackendUrl = (process.env.DEV_BACKEND_URL || `http://127.0.0.1:${process.env.BACKEND_PORT || "8089"}`).replace(/\/+$/, "");

const nextConfig: NextConfig = {
  ...(Object.keys(rootPublicEnv).length > 0 ? { env: rootPublicEnv } : {}),
  // 生产构建走纯静态导出（Nginx 托管 + Capacitor 原生 App）；本地 npm run dev 开启反向代理直连本地后端
  ...(isProd ? { output: "export" as const } : { skipTrailingSlashRedirect: true }),
  trailingSlash: isProd,
  images: {
    unoptimized: true,
  },
  ...(!isProd
    ? {
        async rewrites() {
          return [
            {
              source: "/api/:path*",
              destination: `${devBackendUrl}/api/:path*`,
            },
            {
              source: "/files/:path*",
              destination: `${devBackendUrl}/files/:path*`,
            },
          ];
        },
      }
    : {}),
};

export default nextConfig;
