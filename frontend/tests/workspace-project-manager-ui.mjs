/** Browser-only fixture: all API requests are intercepted; no real data is changed. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = "http://localhost:3000";
const browser = await chromium.launch(browserOptions());
try {
  for (const width of [320, 1440]) {
    let role = "MANAGER", projectName = "Project cũ";
    const writes = [];
    const context = await browser.newContext({ viewport: { width, height: 844 } });
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-only"));
    await context.route("**/*", async route => {
      const req = route.request(), url = new URL(req.url());
      if (!url.pathname.startsWith("/api/v1/")) return url.origin === base ? route.continue() : route.abort();
      const path = url.pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,POST,PATCH,OPTIONS" };
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      const reply = (body, status = 200) => route.fulfill({ status, headers, json: body });
      const vehicle = { id: 1, name: "Xe demo", is_default: true };
      if (path === "/auth/me") return reply({ id: role === "MANAGER" ? 7 : 8, email: "fixture@example.invalid", full_name: "Demo", role, is_active: true });
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (path === "/vehicsim/my-workspaces") return reply([]);
      if (path === "/vehicsim/context") return reply({ project: { id: 10, name: projectName }, workspace: { id: 1, name: "Demo" }, vehicle, system: { id: 1, baseline: null }, versions: [], families: [], parameters: [], reviewer_projects: [], project_writable: true });
      if (path === "/vehicsim/workspaces/1") return reply({ workspace: { id: 1, name: "Demo", status: "ACTIVE", manager: { id: 7, full_name: "Quản lý", email: "manager@example.invalid" }, member_count: 1, project_count: 1 }, projects: [{ id: 10, name: projectName, status: "ACTIVE", owner: { id: 8, full_name: "Kỹ sư cũ", email: "engineer@example.invalid" }, member_count: 1, created_date: "2026-11-30T00:00:00" }] });
      if (path === "/vehicsim/workspaces/1/members") return reply([{ user_id: 8, full_name: "Kỹ sư cũ", email: "engineer@example.invalid", role: "ENGINEER", is_active: true, project_count: 0, open_task_count: 0 }]);
      if (path === "/vehicsim/workspaces/1/projects/vehicle-options") return reply([vehicle]);
      if (path === "/vehicsim/workspaces/1/projects" && req.method() === "POST") {
        writes.push({ method: "POST", body: req.postDataJSON() });
        return reply({ id: 11, name: "Project mới" }, 201);
      }
      if (path === "/vehicsim/workspaces/1/projects/10" && req.method() === "GET")
        return reply({ id: 10, name: projectName, status: "ACTIVE", description: "Mô tả", vehicle_id: 1, run_count: 0 });
      if (path === "/vehicsim/workspaces/1/projects/10" && req.method() === "PATCH") {
        writes.push({ method: "PATCH", body: req.postDataJSON() }); projectName = req.postDataJSON().name; return reply({ id: 10 });
      }
      return reply([], req.method() === "GET" ? 200 : 405);
    });
    const page = await context.newPage(), errors = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.goto(base + "/workspace/1");
    await page.getByRole("button", { name: "+ Tạo project" }).click();
    await page.getByLabel("Tên project", { exact: true }).fill("Project mới");
    await page.getByRole("button", { name: "Tạo project", exact: true }).click();
    await page.getByText("Đã tạo project “Project mới” trong workspace.").waitFor();
    assert.equal(writes[0].method, "POST");
    await page.getByRole("link", { name: "Xem chi tiết project Project cũ" }).waitFor();
    await page.getByRole("button", { name: "Sửa project Project cũ" }).click();
    await page.getByLabel("Tên project", { exact: true }).fill("Project sửa");
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
    await page.getByRole("button", { name: "Lưu thay đổi" }).click();
    await page.getByText("Đã cập nhật project.").waitFor();
    assert.equal(writes[1].body.name, "Project sửa");
    assert.ok(await page.getByRole("link", { name: "Task của workspace" }).count());
    await page.screenshot();
    role = "ENGINEER";
    await page.goto(base + "/workspace/1");
    await page.getByText("Project sửa", { exact: true }).filter({ visible: true }).first().waitFor();
    assert.equal(await page.getByRole("button", { name: "+ Tạo project" }).count(), 0);
    assert.equal(await page.getByRole("button", { name: "Project sửa" }).count(), 0);
    assert.equal(await page.getByRole("button", { name: /^(Sửa|Xóa) project/ }).count(), 0);
    assert.equal(await page.getByRole("link", { name: /^Xem chi tiết project/ }).count(), 0);
    await page.goto(base + "/projects/new");
    await page.getByText("Không có quyền tạo project", { exact: true }).waitFor();
    assert.deepEqual(errors, []);
    await page.screenshot();
    await context.close();
    console.log(`PASS ${width}px: manager creates and edits; engineer cannot create`);
  }
} finally { await browser.close(); }
