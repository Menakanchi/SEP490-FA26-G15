/** Regression for report details in the workspace UI, using local HTTP fixtures. */
import assert from "node:assert/strict";
import { chromium } from "playwright";

const base = process.env.WORKSPACE_UI_URL || "http://localhost:3000";
const workspace = { id: 9, name: "Workspace thử nghiệm", status: "ACTIVE" };
const reports = [
  {
    id: 11, title: "Báo cáo đang chờ", content: "Nội dung dòng đầu\nNội dung dòng cuối",
    status: "SUBMITTED", attachment_url: "https://example.com/report.pdf", created_date: "2026-11-30T10:00:00",
    project: { id: 4, name: "Project có tên đầy đủ" }, task: { id: 8, title: "Task có tên đầy đủ" },
    submitted_by: { id: 21, full_name: "Người gửi báo cáo", email: "sender@example.test" },
    reviewed_by: null, reviewed_at: null, review_note: null,
  },
  {
    id: 12, title: "Báo cáo đã duyệt", content: "Nội dung đã duyệt", status: "APPROVED",
    attachment_url: "javascript:alert(1)", created_date: "2026-11-29T10:00:00",
    project: { id: 4, name: "Project có tên đầy đủ" }, task: null,
    submitted_by: { id: 22, full_name: "Người gửi khác", email: "other@example.test" },
    reviewed_by: { id: 5, full_name: "Quản lý", email: "manager@example.test" },
    reviewed_at: "2026-11-30T10:00:00", review_note: "Nhận xét dòng đầu\nNhận xét dòng cuối",
  },
  {
    id: 13, title: "Báo cáo bị từ chối", content: "Nội dung bị từ chối", status: "REJECTED",
    attachment_url: null, created_date: "2026-11-28T10:00:00",
    project: { id: 4, name: "Project có tên đầy đủ" }, task: null,
    submitted_by: { id: 21, full_name: "Người gửi báo cáo", email: "sender@example.test" },
    reviewed_by: { id: 5, full_name: "Quản lý", email: "manager@example.test" },
    reviewed_at: "2026-11-30T10:00:00", review_note: "Cần bổ sung",
  },
];

const browser = await chromium.launch({ headless: true, executablePath: process.env.BROWSER_EXECUTABLE || "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe" });
try {
  for (const role of ["MANAGER", "ENGINEER"]) {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "workspace-reports-fixture"));
    await context.route("**/api/v1/**", async (route) => {
      const request = route.request();
      const path = new URL(request.url()).pathname.replace("/api/v1", "");
      const reply = (body, status = 200) => route.fulfill({ status, contentType: "application/json", body: JSON.stringify(body) });
      if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type,x-vehicsim-project", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
      if (request.method() !== "GET") return reply({ detail: "Fixture is read-only" }, 405);
      if (path === "/auth/me") return reply({ id: role === "MANAGER" ? 5 : 21, full_name: "Người kiểm thử", email: "fixture@example.test", role });
      if (path === "/vehicsim/workspaces/9") return reply({ workspace, projects: [{ id: 4, name: "Project có tên đầy đủ", status: "ACTIVE" }] });
      if (path === "/vehicsim/workspaces/9/reports") return reply(role === "MANAGER" ? reports : reports.filter((report) => report.submitted_by.id === 21));
      if (path === "/vehicsim/workspaces/9/tasks") return reply([]);
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (path === "/vehicsim/context") return reply({ project: { id: 4, name: "Project có tên đầy đủ" }, workspace, vehicle: null, system: { baseline: null }, parameters: [], versions: [], families: [], reviewer_projects: [], reviewer_can_decide: false });
      return reply({ detail: "Outside workspace reports fixture" }, 404);
    });
    const page = await context.newPage();
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    page.setDefaultTimeout(15000);
    await page.goto(`${base}/workspace/9/reports`);
    const pending = page.locator("article").filter({ hasText: "Báo cáo đang chờ" });
    try {
      await pending.waitFor();
    } catch (error) {
      console.error("Workspace reports page:", page.url(), await page.locator("body").innerText());
      throw error;
    }
    if (role === "MANAGER") {
      assert.equal(await page.locator("article").count(), 3, "Manager sees all report statuses initially");
      const approved = page.locator("article").filter({ hasText: "Báo cáo đã duyệt" });
      await pending.getByRole("button", { name: /Báo cáo đang chờ/ }).click();
      await approved.getByRole("button", { name: /Báo cáo đã duyệt/ }).click();
      assert.equal(await pending.getByText("Nội dung dòng đầu\nNội dung dòng cuối").count(), 1);
      assert.equal(await pending.getByText("Người gửi báo cáo · sender@example.test").count(), 1);
      assert.equal(await pending.getByText("#8 · Task có tên đầy đủ").count(), 1);
      assert.match(await pending.locator("dt").filter({ hasText: "Thời gian gửi" }).locator("..").locator("dd").innerText(), /\d{2}:\d{2}:\d{2}/);
      assert.equal(await pending.getByRole("link", { name: "https://example.com/report.pdf" }).count(), 1);
      assert.equal(await pending.getByRole("button", { name: "Duyệt", exact: true }).count(), 1);
      assert.equal(await approved.getByText("Không gắn task").count(), 1);
      assert.equal(await approved.getByText("Nhận xét: Nhận xét dòng đầu\nNhận xét dòng cuối").count(), 1);
      assert.equal(await approved.getByRole("link", { name: /javascript:/ }).count(), 0);
      assert.equal(await approved.getByRole("button", { name: "Duyệt", exact: true }).count(), 0);
      await pending.getByRole("button", { name: "Từ chối", exact: true }).click();
      assert.equal(await page.getByText("Từ chối báo cáo phải ghi nhận xét để người nộp biết cần sửa gì.").count(), 1);
      await page.getByRole("button", { name: "Trạng thái", exact: true }).click();
      await page.getByRole("option", { name: "Trạng thái: Đã duyệt" }).click();
      assert.equal(await page.locator("article").count(), 1);
      assert.equal(await page.locator("article").filter({ hasText: "Báo cáo đã duyệt" }).count(), 1);
      await page.getByRole("button", { name: "Trạng thái", exact: true }).click();
      await page.getByRole("option", { name: "Trạng thái: Tất cả" }).click();
      assert.equal(await page.locator("article").count(), 3);
      if (process.env.WORKSPACE_UI_SCREENSHOT) await page.screenshot({ path: process.env.WORKSPACE_UI_SCREENSHOT, fullPage: true });
      await page.setViewportSize({ width: 375, height: 900 });
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), "Report details fit mobile viewport");
    } else {
      assert.equal(await page.locator("article").count(), 1, "Member retains pending-status default");
      assert.equal(await pending.getByRole("button", { name: /Báo cáo đang chờ/ }).count(), 1);
      await pending.getByRole("button", { name: /Báo cáo đang chờ/ }).click();
      assert.equal(await pending.getByRole("button", { name: "Duyệt", exact: true }).count(), 0);
    }
    assert.deepEqual(errors, []);
    await context.close();
  }
  console.log("Workspace report details and role behavior passed.");
} finally {
  await browser.close();
}
