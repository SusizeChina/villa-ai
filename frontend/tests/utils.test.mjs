import test from "node:test";
import assert from "node:assert/strict";

// Mirror & verify formatting helpers matching src/lib/utils.ts
function formatCny(val, digits = 3) {
  const num = Number(val ?? 0);
  if (Number.isNaN(num)) return "¥0.000";
  return `¥${num.toFixed(digits)}`;
}

function formatRemaining(expiresAt, nowMs = Date.now()) {
  if (!expiresAt) return "已过期";
  const diffMs = new Date(expiresAt.replace(" ", "T")).getTime() - nowMs;
  if (diffMs <= 0) return "即将清理";
  const hrs = Math.floor(diffMs / 3600000);
  const mins = Math.floor((diffMs % 3600000) / 60000);
  return `${hrs}小时${mins}分`;
}

test("formatCny formats numeric and string values with exact decimals", () => {
  assert.equal(formatCny(0.1124, 3), "¥0.112");
  assert.equal(formatCny("1.8", 2), "¥1.80");
  assert.equal(formatCny(null, 3), "¥0.000");
  assert.equal(formatCny("not-a-number", 3), "¥0.000");
});

test("formatRemaining computes remaining hours and expired states", () => {
  const base = new Date("2026-12-17T20:00:00").getTime();
  assert.equal(formatRemaining("2026-12-18 19:45:00", base), "23小时45分");
  assert.equal(formatRemaining("2026-12-17 19:59:00", base), "即将清理");
  assert.equal(formatRemaining(null, base), "已过期");
});
