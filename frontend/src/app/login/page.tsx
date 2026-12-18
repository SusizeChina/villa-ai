"use client";

import React, { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Check, Shield, Smartphone, User, Video, Lock } from "lucide-react";
import { api, saveAuthSession } from "@/lib/api";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/card";

declare global {
  interface Window {
    initAliyunCaptcha?: (opts: Record<string, unknown>) => void;
  }
}

export default function LoginPage() {
  const router = useRouter();
  const [roleTab, setRoleTab] = useState<"USER" | "ADMIN">("USER");
  const [authMode, setAuthMode] = useState<"PASSWORD" | "SMS">("PASSWORD");
  const [username, setUsername] = useState("13800136210");
  const [password, setPassword] = useState("User@123456");
  const [phone, setPhone] = useState("13800136210");
  const [smsCode, setSmsCode] = useState("");
  const [rememberMe, setRememberMe] = useState(true);
  const [cooldown, setCooldown] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [infoTip, setInfoTip] = useState("");
  const [captchaCfg, setCaptchaCfg] = useState<{ provider: string; appId: string; prefix: string; sceneId: string }>({
    provider: "mock",
    appId: "",
    prefix: "",
    sceneId: "",
  });

  // Mock slider modal when CAPTCHA_PROVIDER=mock (local dev)
  const [mockSliderOpen, setMockSliderOpen] = useState(false);
  const [mockSliderVal, setMockSliderVal] = useState(0);
  const phoneRef = useRef(phone);
  phoneRef.current = phone;

  useEffect(() => {
    api.getCaptchaConfig().then((cfg) => {
      setCaptchaCfg(cfg);
      if (cfg.provider === "aliyun" && cfg.prefix && cfg.sceneId) {
        loadAliyunCaptchaScript(cfg.prefix, cfg.sceneId);
      }
    }).catch(() => {});
  }, []);

  useEffect(() => {
    if (cooldown <= 0) return;
    const t = setTimeout(() => setCooldown((c) => c - 1), 1000);
    return () => clearTimeout(t);
  }, [cooldown]);

  function switchRole(next: "USER" | "ADMIN") {
    setRoleTab(next);
    setError("");
    if (next === "ADMIN") {
      setAuthMode("PASSWORD");
      setUsername("admin");
      setPassword("Admin@123456");
    } else {
      setUsername("13800136210");
      setPassword("User@123456");
    }
  }

  function loadAliyunCaptchaScript(prefix: string, sceneId: string) {
    if (document.getElementById("aliyun-captcha-script")) return;
    const script = document.createElement("script");
    script.id = "aliyun-captcha-script";
    script.src = "https://o.alicdn.com/captcha-frontend/aliyunCaptcha/AliyunCaptcha.js";
    script.async = true;
    script.onload = () => {
      window.initAliyunCaptcha?.({
        SceneId: sceneId,
        prefix,
        mode: "popup",
        element: "#aliyun-captcha-element",
        button: "#aliyun-captcha-trigger",
        language: "cn",
        captchaVerifyCallback: async (captchaVerifyParam: string) => {
          try {
            const res = await api.sendSmsCode({ phone: phoneRef.current, captchaVerifyParam });
            if (res.captchaResult && res.bizResult) {
              setCooldown(res.cooldownSec || 60);
              setInfoTip(res.debugCode ? `调试验证码：${res.debugCode}` : "短信验证码已发送，5分钟内有效");
            } else {
              setError(res.message || "验证未通过");
            }
            return { captchaResult: res.captchaResult, bizResult: res.bizResult };
          } catch (e: unknown) {
            setError(e instanceof Error ? e.message : "发送失败");
            return { captchaResult: true, bizResult: false };
          }
        },
        onBizResultCallback: () => {},
      });
    };
    document.body.appendChild(script);
  }

  function handleSendSmsClick() {
    setError("");
    setInfoTip("");
    if (!/^1\d{10}$/.test(phone.trim())) {
      setError("请输入正确的 11 位中国大陆手机号");
      return;
    }
    if (captchaCfg.provider === "aliyun" && captchaCfg.sceneId) {
      document.getElementById("aliyun-captcha-trigger")?.click();
    } else {
      setMockSliderVal(0);
      setMockSliderOpen(true);
    }
  }

  async function handleMockSliderComplete(val: number) {
    setMockSliderVal(val);
    if (val < 95) return;
    setMockSliderOpen(false);
    try {
      const res = await api.sendSmsCode({
        phone: phone.trim(),
        captchaVerifyParam: `MOCK_SLIDER_OK_${Date.now()}`,
      });
      setCooldown(res.cooldownSec || 60);
      if (res.debugCode) {
        setSmsCode(res.debugCode);
        setInfoTip(`本地 Mock 短信模式，已自动填充调试验证码：${res.debugCode}`);
      } else {
        setInfoTip("验证码已发送至您的手机，5 分钟内有效");
      }
    } catch (e: unknown) {
      setError(e instanceof Error ? e.message : "发送短信失败");
    }
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError("");
    setLoading(true);
    try {
      const res =
        authMode === "SMS"
          ? await api.loginSms({ phone: phone.trim(), code: smsCode.trim(), expectedRole: roleTab, rememberMe })
          : await api.loginPassword({ username: username.trim(), password, expectedRole: roleTab, rememberMe });
      saveAuthSession(res);
      if (roleTab === "ADMIN" && res.user.roles.includes("ADMIN")) {
        router.push("/admin/analytics/");
      } else {
        router.push("/studio/");
      }
    } catch (err: unknown) {
      setError(err instanceof Error ? err.message : "登录失败");
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="flex min-h-screen w-full">
      {/* Left Brand Showcase matching Figma Screen 01 */}
      <div className="hidden w-[42%] max-w-[580px] flex-col justify-between bg-gradient-to-br from-[#0F172A] via-[#1E1B4B] to-[#3B3291] p-14 text-white lg:flex">
        <div className="space-y-7">
          <div className="flex items-center gap-3">
            <div className="flex h-11 w-11 items-center justify-center rounded-xl bg-[#4F46E5] shadow-lg shadow-indigo-950/50">
              <Video className="h-6 w-6 text-white" />
            </div>
            <div>
              <div className="text-xl font-bold tracking-tight">乡墅智影 AI</div>
              <div className="font-mono text-[10px] tracking-wider text-indigo-300">
                AI SHORT-VIDEO MATRIX STUDIO
              </div>
            </div>
          </div>

          <h1 className="text-3xl font-bold leading-[1.35]">
            上传工地与别墅素材
            <br />
            一键批量生成抖音爆款视频
          </h1>
          <p className="text-sm leading-6 text-slate-300">
            管理员统一配置大模型 API 与行业爆款提示词，普通代理商无需懂提示词，上传素材即可自动出片、去重并下载，精准度量每条视频 Token 与成本。
          </p>

          <div className="space-y-3.5 pt-2">
            {[
              ["零提示词小白可用", "选择管理员预置模板 + 填空地区/造价，3 步直出成片"],
              ["主流模型与 Sub2API 全接入", "支持豆包、DeepSeek、千问、GPT、Claude、Gemini 及通用聚合"],
              ["Token 与费用实时核算", "单条视频消耗多少 Token、折合多少元一目了然"],
            ].map(([title, desc]) => (
              <div
                key={title}
                className="flex items-center gap-3.5 rounded-xl border border-white/15 bg-white/[0.08] px-4 py-3.5"
              >
                <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-indigo-500/40">
                  <Check className="h-4 w-4 text-indigo-200" />
                </div>
                <div>
                  <div className="text-sm font-bold">{title}</div>
                  <div className="text-xs text-slate-300">{desc}</div>
                </div>
              </div>
            ))}
          </div>
        </div>

        <div className="flex items-center justify-between rounded-xl border border-indigo-400/40 bg-slate-950/60 px-4 py-3.5">
          <div>
            <div className="text-[13px] font-medium">最近生成 · 新中式二层120㎡造价科普.mp4</div>
            <div className="text-[11px] text-slate-400">DeepSeek-V3 + FFmpeg去重混剪 · 42秒 1080P</div>
          </div>
          <div className="text-right font-mono">
            <div className="text-lg font-bold text-emerald-400">¥0.112</div>
            <div className="text-[11px] text-indigo-300">1,420 Tokens</div>
          </div>
        </div>
      </div>

      {/* Right Login Card */}
      <div className="flex flex-1 items-center justify-center bg-[#F5F7FA] p-6">
        <div className="w-full max-w-[468px] rounded-2xl border border-slate-200 bg-white p-9 shadow-[0_8px_32px_rgba(15,23,42,0.07)]">
          <div className="mb-6">
            <h2 className="text-2xl font-bold text-slate-900">欢迎登录乡墅智影</h2>
            <p className="mt-1 text-xs text-slate-500">选择角色进入普通用户创作端或系统管理后台</p>
          </div>

          {/* Dual Role Switcher */}
          <div className="mb-5 grid grid-cols-2 gap-1.5 rounded-[10px] border border-slate-200 bg-slate-50 p-1">
            <button
              type="button"
              onClick={() => switchRole("USER")}
              className={`flex items-center justify-center gap-2 rounded-md py-2.5 text-xs font-bold transition-all ${
                roleTab === "USER" ? "bg-white text-[#4F46E5] shadow-sm" : "text-slate-500 hover:text-slate-800"
              }`}
            >
              <User className="h-3.5 w-3.5" />
              普通用户 / 代理登录
            </button>
            <button
              type="button"
              onClick={() => switchRole("ADMIN")}
              className={`flex items-center justify-center gap-2 rounded-md py-2.5 text-xs font-bold transition-all ${
                roleTab === "ADMIN" ? "bg-white text-[#4F46E5] shadow-sm" : "text-slate-500 hover:text-slate-800"
              }`}
            >
              <Shield className="h-3.5 w-3.5" />
              管理员登录
            </button>
          </div>

          {/* Password vs Aliyun SMS Login Sub-tabs */}
          <div className="mb-5 flex gap-4 border-b border-slate-100 text-xs font-medium">
            <button
              type="button"
              onClick={() => setAuthMode("PASSWORD")}
              className={`flex items-center gap-1.5 border-b-2 pb-2.5 transition-colors ${
                authMode === "PASSWORD"
                  ? "border-[#4F46E5] font-bold text-[#4F46E5]"
                  : "border-transparent text-slate-500"
              }`}
            >
              <Lock className="h-3.5 w-3.5" />
              账号密码登录
            </button>
            <button
              type="button"
              onClick={() => setAuthMode("SMS")}
              className={`flex items-center gap-1.5 border-b-2 pb-2.5 transition-colors ${
                authMode === "SMS"
                  ? "border-[#4F46E5] font-bold text-[#4F46E5]"
                  : "border-transparent text-slate-500"
              }`}
            >
              <Smartphone className="h-3.5 w-3.5" />
              手机验证码登录（滑块防刷）
            </button>
          </div>

          <form onSubmit={handleSubmit} className="space-y-4">
            {authMode === "PASSWORD" ? (
              <>
                <div className="space-y-1.5">
                  <label className="text-xs font-medium text-slate-700">账号 / 手机号</label>
                  <Input
                    value={username}
                    onChange={(e) => setUsername(e.target.value)}
                    placeholder="请输入账号或手机号"
                    required
                  />
                </div>
                <div className="space-y-1.5">
                  <label className="text-xs font-medium text-slate-700">登录密码</label>
                  <Input
                    type="password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="请输入登录密码"
                    className="font-mono"
                    required
                  />
                </div>
              </>
            ) : (
              <>
                <div className="space-y-1.5">
                  <label className="text-xs font-medium text-slate-700">代理商手机号</label>
                  <Input
                    value={phone}
                    onChange={(e) => setPhone(e.target.value)}
                    placeholder="请输入已建档的 11 位手机号"
                    className="font-mono"
                    required
                  />
                </div>
                <div className="space-y-1.5">
                  <label className="text-xs font-medium text-slate-700">阿里云短信验证码</label>
                  <div className="flex gap-2">
                    <Input
                      value={smsCode}
                      onChange={(e) => setSmsCode(e.target.value)}
                      placeholder="6 位数字验证码"
                      className="font-mono"
                      maxLength={6}
                      required
                    />
                    <Button
                      type="button"
                      variant="soft"
                      disabled={cooldown > 0}
                      onClick={handleSendSmsClick}
                      className="shrink-0 px-3.5 text-xs"
                    >
                      {cooldown > 0 ? `${cooldown}s 后重试` : "获取验证码"}
                    </Button>
                  </div>
                </div>
                {/* 阿里云验证码 2.0 隐藏触发锚点 */}
                <div id="aliyun-captcha-element" />
                <button id="aliyun-captcha-trigger" type="button" className="hidden" />
              </>
            )}

            <div className="flex items-center justify-between text-xs">
              <label className="flex cursor-pointer items-center gap-2 text-slate-600">
                <input
                  type="checkbox"
                  checked={rememberMe}
                  onChange={(e) => setRememberMe(e.target.checked)}
                  className="h-4 w-4 rounded accent-[#4F46E5]"
                />
                记住登录状态（7天）
              </label>
              <span className="font-medium text-[#4F46E5]">账号与额度由管理员统一开通</span>
            </div>

            {error && (
              <div className="rounded-lg bg-red-50 px-3.5 py-2.5 text-xs font-medium text-red-600">
                {error}
              </div>
            )}
            {infoTip && (
              <div className="rounded-lg bg-emerald-50 px-3.5 py-2.5 text-xs font-medium text-emerald-700">
                {infoTip}
              </div>
            )}

            <Button type="submit" size="lg" disabled={loading} className="w-full">
              {loading ? "正在验证登录..." : roleTab === "ADMIN" ? "登录管理员控制台" : "立即登录进入工作台"}
            </Button>

            <div className="rounded-[10px] bg-[#EEF2FF] px-3.5 py-3 text-xs leading-5 text-[#4F46E5]">
              💡 管理员登录后可配置豆包 / DeepSeek / 千问 / GPT / Claude / Gemini / Sub2API、预置提示词及查看全员 Token 费用报表。
            </div>
          </form>
        </div>
      </div>

      {/* Local Dev Mock Slider Modal (when CAPTCHA_PROVIDER=mock) */}
      {mockSliderOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4">
          <div className="w-full max-w-sm rounded-2xl bg-white p-6 shadow-xl">
            <h3 className="text-base font-bold text-slate-900">安全滑块验证（开发联调模式）</h3>
            <p className="mt-1 text-xs text-slate-500">
              向右拖动滑块到底端完成人机校验（生产环境自动切换为阿里云验证码 2.0 弹出滑块）
            </p>
            <div className="mt-5 space-y-3">
              <input
                type="range"
                min={0}
                max={100}
                value={mockSliderVal}
                onChange={(e) => handleMockSliderComplete(Number(e.target.value))}
                className="h-3 w-full cursor-pointer accent-[#4F46E5]"
              />
              <div className="flex justify-between text-xs text-slate-500">
                <span>请向右滑动验证</span>
                <span className="font-mono font-bold text-[#4F46E5]">{mockSliderVal}%</span>
              </div>
            </div>
            <div className="mt-4 flex justify-end">
              <Button variant="secondary" size="sm" onClick={() => setMockSliderOpen(false)}>
                取消
              </Button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
