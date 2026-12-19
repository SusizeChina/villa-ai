"use client";

import React, { useEffect, useState } from "react";
import { Plus, Wallet, UserCheck, UserX, X } from "lucide-react";
import { AdminShell } from "@/components/admin-shell";
import { api, type UserProfile } from "@/lib/api";
import { formatCny } from "@/lib/utils";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { Card, Input } from "@/components/ui/card";

const TX_TYPE_LABELS: Record<string, string> = {
  RECHARGE: "充值入账",
  GIFT: "系统赠送",
  FREEZE: "任务预冻结",
  CONSUME: "实耗扣费",
  UNFREEZE_REFUND: "解冻退回",
  ADJUST: "人工调账",
};

export default function AdminUsersPage() {
  const [users, setUsers] = useState<UserProfile[]>([]);
  const [txList, setTxList] = useState<Array<Record<string, unknown>>>([]);
  const [createOpen, setCreateOpen] = useState(false);
  const [rechargeUser, setRechargeUser] = useState<UserProfile | null>(null);
  const [rechargeAmount, setRechargeAmount] = useState("100");
  const [rechargeRemark, setRechargeRemark] = useState("代理加盟首充算力包");
  const [toast, setToast] = useState("");

  const [newUser, setNewUser] = useState({
    username: "",
    displayName: "",
    phone: "",
    regionTag: "湖南长沙",
    password: "User@123456",
    dailyQuota: 20,
    initialBalanceCny: 50,
  });

  async function loadAll() {
    const [uList, txs] = await Promise.all([api.listUsers(), api.listWalletTx(1, 15)]);
    setUsers(uList);
    setTxList(txs.records || []);
  }

  useEffect(() => {
    loadAll();
  }, []);

  async function handleCreate(e: React.FormEvent) {
    e.preventDefault();
    try {
      await api.createUser(newUser);
      setCreateOpen(false);
      setToast("代理账号已创建并开通初始钱包额度");
      loadAll();
    } catch (err: unknown) {
      setToast(err instanceof Error ? err.message : "创建失败");
    }
  }

  async function handleToggleStatus(u: UserProfile) {
    await api.updateUser(u.id, { status: u.status === 1 ? 0 : 1 });
    setToast(u.status === 1 ? `已禁用 ${u.displayName} 并立即踢下线` : `已恢复启用 ${u.displayName}`);
    loadAll();
  }

  async function handleRecharge(e: React.FormEvent) {
    e.preventDefault();
    if (!rechargeUser) return;
    await api.rechargeWallet(rechargeUser.id, {
      txType: "RECHARGE",
      amountCny: Number(rechargeAmount),
      remark: rechargeRemark,
    });
    setRechargeUser(null);
    setToast(`已为 ${rechargeUser.displayName} 成功充值 ¥${rechargeAmount}`);
    loadAll();
  }

  return (
    <AdminShell>
      <div className="space-y-5">
        <div className="flex items-center justify-between">
          <div>
            <h1 className="text-2xl font-bold text-slate-900">代理用户、算力钱包与 RBAC 管理</h1>
            <p className="mt-1 text-xs text-slate-500">
              开通/禁用代理账号（秒级 Redis 踢人）、管理每日限额与算力钱包充值流水
            </p>
          </div>
          <Button onClick={() => setCreateOpen(true)}>
            <Plus className="h-4 w-4" />
            开通代理账号
          </Button>
        </div>

        {toast && <div className="rounded-xl bg-slate-900 px-4 py-2.5 text-xs text-white">{toast}</div>}

        <Card className="p-5">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="bg-slate-50 text-slate-500">
                  <th className="px-3 py-2.5 font-semibold">代理名称 / 账号</th>
                  <th className="px-3 py-2.5 font-semibold">RBAC 角色</th>
                  <th className="px-3 py-2.5 font-semibold">今日已用 / 日上限</th>
                  <th className="px-3 py-2.5 font-semibold">可用余额 (冻结中)</th>
                  <th className="px-3 py-2.5 font-semibold">累计充值 / 实耗</th>
                  <th className="px-3 py-2.5 font-semibold">状态</th>
                  <th className="px-3 py-2.5 font-semibold">操作</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {users.map((u) => (
                  <tr key={u.id}>
                    <td className="px-3 py-3">
                      <div className="font-bold text-slate-900">{u.displayName}</div>
                      <div className="font-mono text-[11px] text-slate-400">
                        {u.username} · {u.regionTag || "未填地区"}
                      </div>
                    </td>
                    <td className="px-3 py-3">
                      {(u.roles || []).map((r) => (
                        <Badge key={r} variant={r === "ADMIN" ? "info" : "neutral"} className="mr-1">
                          {r}
                        </Badge>
                      ))}
                    </td>
                    <td className="px-3 py-3 font-mono">
                      {u.todayUsed} / {u.dailyQuota} 条
                    </td>
                    <td className="px-3 py-3 font-mono">
                      <span className="font-bold text-[#4F46E5]">{formatCny(u.balanceCny, 2)}</span>
                      {Number(u.frozenCny) > 0 && (
                        <span className="ml-1 text-[10px] text-amber-600">(冻 {formatCny(u.frozenCny, 2)})</span>
                      )}
                    </td>
                    <td className="px-3 py-3 font-mono text-slate-600">
                      充 {formatCny(u.totalRechargedCny, 2)} / 耗 {formatCny(u.totalConsumedCny, 3)}
                    </td>
                    <td className="px-3 py-3">
                      <Badge variant={u.status === 1 ? "success" : "danger"}>
                        {u.status === 1 ? "正常" : "已禁用"}
                      </Badge>
                    </td>
                    <td className="px-3 py-3">
                      <div className="flex gap-2">
                        <Button size="sm" variant="soft" onClick={() => setRechargeUser(u)}>
                          <Wallet className="h-3 w-3" />
                          充值
                        </Button>
                        <Button size="sm" variant="secondary" onClick={() => handleToggleStatus(u)}>
                          {u.status === 1 ? <UserX className="h-3 w-3" /> : <UserCheck className="h-3 w-3" />}
                          {u.status === 1 ? "禁用" : "启用"}
                        </Button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>

        {/* Wallet Transaction Ledger */}
        <Card className="p-5">
          <h2 className="mb-3 text-sm font-bold text-slate-900">近期钱包充值 / 冻结 / 扣费不可变流水 (wallet_tx)</h2>
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="bg-slate-50 text-slate-500">
                  <th className="px-3 py-2">流水单号</th>
                  <th className="px-3 py-2">类型</th>
                  <th className="px-3 py-2">变动金额</th>
                  <th className="px-3 py-2">变动前 → 变动后</th>
                  <th className="px-3 py-2">备注</th>
                  <th className="px-3 py-2">时间</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 font-mono">
                {txList.map((tx) => (
                  <tr key={String(tx.id)}>
                    <td className="px-3 py-2.5 text-slate-600">{String(tx.txNo)}</td>
                    <td className="px-3 py-2.5 font-sans">
                      <Badge variant={Number(tx.amountCny) >= 0 ? "success" : "warning"}>
                        {TX_TYPE_LABELS[String(tx.txType)] || String(tx.txType)}
                      </Badge>
                    </td>
                    <td className="px-3 py-2.5 font-bold">{formatCny(String(tx.amountCny), 4)}</td>
                    <td className="px-3 py-2.5 text-slate-500">
                      {formatCny(String(tx.balanceBefore), 2)} → {formatCny(String(tx.balanceAfter), 2)}
                    </td>
                    <td className="px-3 py-2.5 font-sans text-slate-700">{String(tx.remark || "")}</td>
                    <td className="px-3 py-2.5 text-slate-400">{String(tx.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      </div>

      {/* Create Agent Modal */}
      {createOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4">
          <form onSubmit={handleCreate} className="w-full max-w-md space-y-3.5 rounded-2xl bg-white p-6 shadow-2xl">
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold">开通新代理账号</h3>
              <button type="button" onClick={() => setCreateOpen(false)}>
                <X className="h-4 w-4" />
              </button>
            </div>
            <Input
              placeholder="登录账号 / 手机号"
              value={newUser.username}
              onChange={(e) => setNewUser({ ...newUser, username: e.target.value, phone: e.target.value })}
              required
            />
            <Input
              placeholder="代理展示名（如：四川代理·李强）"
              value={newUser.displayName}
              onChange={(e) => setNewUser({ ...newUser, displayName: e.target.value })}
              required
            />
            <Input
              placeholder="初始密码"
              value={newUser.password}
              onChange={(e) => setNewUser({ ...newUser, password: e.target.value })}
              required
            />
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="text-xs text-slate-500">每日生成上限</label>
                <Input
                  type="number"
                  value={newUser.dailyQuota}
                  onChange={(e) => setNewUser({ ...newUser, dailyQuota: Number(e.target.value) })}
                />
              </div>
              <div>
                <label className="text-xs text-slate-500">初始赠送余额 (¥)</label>
                <Input
                  type="number"
                  value={newUser.initialBalanceCny}
                  onChange={(e) => setNewUser({ ...newUser, initialBalanceCny: Number(e.target.value) })}
                />
              </div>
            </div>
            <Button type="submit" className="w-full">
              确认开通
            </Button>
          </form>
        </div>
      )}

      {/* Recharge Modal */}
      {rechargeUser && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4">
          <form onSubmit={handleRecharge} className="w-full max-w-sm space-y-4 rounded-2xl bg-white p-6 shadow-2xl">
            <div className="flex items-center justify-between">
              <h3 className="text-base font-bold">为 {rechargeUser.displayName} 充值</h3>
              <button type="button" onClick={() => setRechargeUser(null)}>
                <X className="h-4 w-4" />
              </button>
            </div>
            <div className="space-y-1">
              <label className="text-xs text-slate-500">充值金额（人民币 ¥）</label>
              <Input
                type="number"
                step="0.01"
                value={rechargeAmount}
                onChange={(e) => setRechargeAmount(e.target.value)}
                className="font-mono"
                required
              />
            </div>
            <div className="space-y-1">
              <label className="text-xs text-slate-500">流水备注</label>
              <Input value={rechargeRemark} onChange={(e) => setRechargeRemark(e.target.value)} />
            </div>
            <Button type="submit" className="w-full">
              确认入账并发送短信通知
            </Button>
          </form>
        </div>
      )}
    </AdminShell>
  );
}
