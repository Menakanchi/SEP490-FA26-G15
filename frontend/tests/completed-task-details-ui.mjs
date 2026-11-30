import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.WORKSPACE_UI_URL || "http://localhost:3119";
const workspace = { id: 8, name: "Nhóm thử", status: "ACTIVE", manager: { id: 103, full_name: "Quản lý" } };
const project = { id: 3, name: "Dự án thử", status: "ACTIVE", workspace };
const task = { id: 51, title: "Việc đã xong", description: "Nội dung chi tiết của task", priority: "HIGH", status: "DONE", progress_pct: 100,
  assignee: { id: 101, full_name: "Thành viên" }, project, created_by: { id: 103, full_name: "Quản lý" }, due_date: "2026-12-20", overdue: false, report_count: 1 };
const errors = [], writes = [];
const browser = await chromium.launch(browserOptions());
try {
  for (const role of ["MANAGER", "ENGINEER", "REVIEWER"]) {
    const context = await browser.newContext();
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-only"));
    await context.route("**/api/v1/**", async route => {
      const request = route.request(), path = new URL(request.url()).pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type", "Access-Control-Allow-Methods": "GET,POST,PUT,DELETE,OPTIONS" };
      const reply = (value, status = 200) => route.fulfill({ status, headers, contentType: "application/json", body: JSON.stringify(value) });
      if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      if (request.method() !== "GET") { writes.push(`${request.method()} ${path}`); return reply({}, 400); }
      if (path === "/auth/me") return reply({ id: role === "MANAGER" ? 103 : 101, email: "fixture@example.invalid", full_name: role, role, is_active: true });
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (path === "/vehicsim/my-workspaces") return reply([]);
      if (path.startsWith("/avatars/")) return reply({}, 404);
      if (path === "/vehicsim/projects") return reply({ items: [], total: 0, page: 1, page_size: 20 });
      if (path === "/vehicsim/context") return reply({ project: null, workspace: null, vehicle: null, system: null, versions: [], families: [], parameters: [], reviewer_projects: [], reviewer_can_decide: false });
      if (path === "/vehicsim/my/work") return reply({ tasks: [{ workspace, task }], reports: [], projects: [project] });
      if (path === "/vehicsim/workspaces/8") return reply({ workspace, projects: [project] });
      if (path === "/vehicsim/workspaces/8/members") return reply([]);
      if (path === "/vehicsim/workspaces/8/tasks") return reply([task]);
      errors.push(`${request.method()} ${path}`); return reply({}, 404);
    });
    const page = await context.newPage();
    page.on("pageerror", error => errors.push(error.message));
    await page.goto(role === "MANAGER" ? `${base}/workspace/8/tasks` : `${base}/my-work`);
    await page.getByRole("button", { name: "Chi tiết task Việc đã xong", exact: true }).click();
    const dialog = page.getByRole("dialog", { name: "Task #51" });
    await dialog.getByText("Nội dung chi tiết của task").waitFor();
    assert.equal(await dialog.getByText("Hoàn thành").count(), 1);
    if (role === "MANAGER") assert.equal(await dialog.getByRole("button", { name: "Sửa", exact: true }).isDisabled(), true);
    else assert.equal(await dialog.getByRole("button", { name: /Cập nhật tiến độ/ }).count(), 0);
    await dialog.getByRole("button", { name: "Đóng" }).click();
    assert.equal(await page.getByLabel("Trạng thái của Việc đã xong").count(), 0);
    await context.close();
  }
  assert.deepEqual(writes, []);
  assert.deepEqual(errors, []);
  console.log("Completed task details: Manager, Engineer, Reviewer PASS (HTTP fixture).");
} finally { await browser.close(); }
