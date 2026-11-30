/** Read/unread account notifications navigate to the right ticket; browser fixtures only. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.ADMIN_UI_URL || "http://localhost:3158";
const browser = await chromium.launch(browserOptions());
try {
  for (const role of ["ADMIN", "MANAGER"]) {
    let read = false, writes = 0;
    const context = await browser.newContext();
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "notification-fixture"));
    await context.route("**/api/v1/**", async route => {
      const req = route.request(), url = new URL(req.url()), p = url.pathname.replace("/api/v1", "");
      const reply = (body, status = 200) => route.fulfill({ status, contentType: "application/json", body: JSON.stringify(body), headers: { "Access-Control-Allow-Origin": "*" } });
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
      if (p === "/auth/me") return reply({ id: 1, email: "fixture@example.invalid", full_name: "Fixture", role });
      if (p === "/auth/mfa/status") return reply({ enabled: false });
      if (p === "/vehicsim/notifications") return reply({ items: [{ id: 50, type: "SYSTEM", title: "Yêu cầu thử", content: "Chi tiết", created_date: "2026-12-01T00:00:00", is_read: read, reference_type: "ACCOUNT_REQUEST", reference_id: 44 }], unread_count: read ? 0 : 1 });
      if (p === "/vehicsim/notifications/50/read") { read = true; writes++; return reply({ unread_count: 0 }); }
      if (p === "/vehicsim/my-workspaces" || p === "/vehicsim/workspaces") return reply([]);
      if (p === "/vehicsim/admin/users") return reply({ items: [], total: 0, page: 1, page_size: 20 });
      if (p === "/vehicsim/admin/account-requests" || p === "/vehicsim/account-requests") return reply({ items: [], total: 0, page: 0, size: 20 });
      if (p.endsWith("account-requests/44")) return reply({ id: 44, title: "Yêu cầu thử", description: "Mô tả", requested_by_user_id: 1, file_name: "test.xlsx", status: "PENDING", created_date: "2026-12-01T00:00:00", decided_by_user_id: null, decided_at: null, rejection_reason: null, created_count: 0, email_counts: { pending: 0, sent: 0, failed: 0 }, items: [] });
      if (p === "/vehicsim/context") return reply({ project: null, workspace: null, vehicle: null, system: null, versions: [], families: [], parameters: [], reviewer_projects: [] });
      return reply({ items: [], total: 0 });
    });
    const page = await context.newPage(); page.setDefaultTimeout(15000);
    await page.goto(base + (role === "ADMIN" ? "/admin/users" : "/workspace"));
    for (let attempt = 0; attempt < 2; attempt++) {
      const bell = page.getByRole("button", { name: /^Thông báo/ }).first();
      await bell.click();
      await page.getByRole("dialog", { name: "Thông báo" }).getByRole("button", { name: /Yêu cầu thử/ }).click();
      await page.waitForURL(url => url.pathname === (role === "ADMIN" ? "/admin/users" : "/account-requests") && url.searchParams.get("request_id") === "44");
      const dialog = page.getByRole("dialog", { name: "Yêu cầu #44" }); await dialog.waitFor();
      await dialog.getByRole("button", { name: "Đóng", exact: true }).last().click();
    }
    assert.equal(writes, 1, `${role}: already-read notification must not be marked again`);
    await context.close();
  }
  console.log("PASS account notifications: admin and manager, unread and already-read; HTTP fixtures only.");
} finally { await browser.close(); }
