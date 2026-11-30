/** Isolated browser fixture: all API traffic is intercepted. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = "http://localhost:3000";
const browser = await chromium.launch(browserOptions());
try {
  for (const width of [320, 1440]) {
    let role = "MANAGER", requested = false, approved = false;
    const writes = [];
    const context = await browser.newContext({ viewport: { width, height: 844 } });
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-only"));
    await context.route("**/*", async route => {
      const req = route.request(), url = new URL(req.url());
      if (!url.pathname.startsWith("/api/v1/")) return url.origin === base ? route.continue() : route.abort();
      const path = url.pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" };
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      const reply = (body, status = 200) => route.fulfill({ status, headers, json: body });
      if (path === "/auth/me") return reply({ id: 7, email: "fixture@example.invalid", full_name: "Demo", role, is_active: true });
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (path === "/vehicsim/my-workspaces") return reply([]);
      if (path === "/vehicsim/workspaces/1") return reply({ workspace: { id: 1, name: "Demo", status: "ACTIVE", manager: { id: 7, full_name: "Quản lý", email: "manager@example.invalid" }, member_count: 0, project_count: 0 }, projects: [] });
      if (path === "/vehicsim/workspaces/1/members") return reply([]);
      if (path === "/vehicsim/workspaces/1/member-candidates") return reply([{ user_id: 8, full_name: "Demo Experiencer", email: "demo@example.invalid", role: "EXPERIENCER" }]);
      if (path === "/vehicsim/workspaces/1/role-requests" && req.method() === "POST") {
        writes.push(req.postDataJSON()); requested = true; return reply({ id: 11 });
      }
      if (path === "/vehicsim/admin/workspace-role-requests" && req.method() === "GET")
        return reply(requested && !approved ? [{ id: 11, workspace_name: "Demo", user_name: "Demo Experiencer", user_email: "demo@example.invalid", manager_email: "manager@example.invalid", requested_role: "ENGINEER", created_date: "2026-11-30T12:00:00" }] : []);
      if (path === "/vehicsim/admin/workspace-role-requests/11/decision" && req.method() === "POST") {
        writes.push(req.postDataJSON()); approved = true; return reply({ id: 11 });
      }
      if (path === "/vehicsim/admin/workspaces") return reply({ items: [], total: 0, page: 1, page_size: 20 });
      return reply([], req.method() === "GET" ? 200 : 405);
    });
    const page = await context.newPage(), errors = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.goto(base + "/workspace/1");
    await page.getByRole("button", { name: "+ Thêm thành viên" }).click();
    await page.getByLabel("Email của người dùng cần thêm").fill("demo@example.invalid");
    await page.getByRole("button", { name: "Tìm", exact: true }).click();
    await page.getByLabel("Vai trò đề nghị cho Demo Experiencer").selectOption("ENGINEER");
    await page.getByRole("button", { name: "Gửi yêu cầu" }).click();
    await page.getByText(/Đã gửi yêu cầu cấp vai trò/).waitFor();
    assert.deepEqual(writes, [{ user_id: 8, role: "ENGINEER" }]);
    await page.screenshot();
    role = "ADMIN";
    await page.goto(base + "/admin/workspaces");
    await page.getByRole("heading", { name: "Yêu cầu cấp vai trò" }).waitFor();
    await page.getByText("demo@example.invalid", { exact: true }).waitFor();
    page.once("dialog", dialog => dialog.accept());
    await page.getByRole("button", { name: "Duyệt", exact: true }).click();
    await page.getByText("Đã duyệt và thêm thành viên.").waitFor();
    assert.deepEqual(writes[1], { approve: true });
    assert.deepEqual(errors, []);
    await page.screenshot();
    await context.close();
    console.log(`PASS ${width}px: manager requests role and admin approves`);
  }
} finally { await browser.close(); }
