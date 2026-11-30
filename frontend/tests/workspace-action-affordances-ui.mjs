/** HTTP fixtures only: no production account, data or backend changes. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.WORKSPACE_UI_URL || "http://127.0.0.1:3159";
const browser = await chromium.launch(browserOptions());
const members = [{ user_id: 9, full_name: "Thành viên thử nghiệm", email: "member@example.invalid", role: "ENGINEER", is_active: true, joined_at: "2026-11-30T00:00:00", added_by: null, project_count: 0, owned_project_count: 0, open_task_count: 0 }];
const workspace = { id: 8, name: "Workspace thử nghiệm", status: "ACTIVE", manager: { id: 1, full_name: "Quản lý thử nghiệm" }, member_count: 1, project_count: 0, pending_report_count: 0, created_date: "2026-11-30T00:00:00" };
try {
  for (const role of ["ADMIN", "MANAGER", "ENGINEER", "REVIEWER", "EXPERIENCER"]) {
    const context = await browser.newContext({ viewport: { width: 1366, height: 768 } });
    await context.addInitScript(() => { localStorage.setItem("vehicsim_access_token", "workspace-actions-fixture"); localStorage.setItem("vehicsim_project", "1"); });
    let unread = true, writes = 0;
    await context.route("**/api/v1/**", async route => {
      const req = route.request(), p = new URL(req.url()).pathname.replace("/api/v1", "");
      const reply = (body, status = 200) => route.fulfill({ status, json: body, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
      if (p === "/auth/me") return reply({ id: 1, email: "fixture@example.invalid", full_name: "Người dùng thử nghiệm", role, is_active: true });
      if (p === "/vehicsim/notifications" && req.method() === "GET") return reply({ unread_count: unread ? 1 : 0, items: [
        { id: 1, type: "SYSTEM", title: "Thông báo chưa đọc", content: "Nội dung thử nghiệm", is_read: !unread, created_date: "2026-11-30T00:00:00" },
        { id: 2, type: "SYSTEM", title: "Thông báo đã đọc", content: "Nội dung thử nghiệm", is_read: true, created_date: "2026-11-30T00:00:00" },
      ] });
      if (p === "/vehicsim/notifications/1/read" && req.method() === "POST") { writes++; unread = false; return reply({ unread_count: 0 }); }
      if (req.method() !== "GET") throw new Error(`Unexpected write in fixture: ${req.method()} ${p}`);
      if (p === "/vehicsim/workspaces/8") return reply({ workspace, projects: [] });
      if (p === "/vehicsim/workspaces/8/members") return reply(members);
      if (p === "/vehicsim/workspaces/8/members/9") return reply({ ...members[0], projects: [], recent_tasks: [], task_counts: { TODO: 0, IN_PROGRESS: 0, REVIEW: 0, DONE: 0 }, report_counts: { SUBMITTED: 0, APPROVED: 0, REJECTED: 0 } });
      if (p === "/vehicsim/my-workspaces") return reply([]);
      if (p === "/vehicsim/context") return reply({ project: { id: 1, name: "Fixture" }, workspace: null, vehicle: null, system: { id: 1, name: "AEB", baseline: null }, versions: [], families: [], parameters: [], reviewer_projects: [], reviewer_can_decide: false, project_writable: true });
      if (p === "/vehicsim/my/work") return reply({ tasks: [], reports: [], projects: [] });
      if (p === "/vehicsim/projects") return reply({ items: [], total: 0, page: 1, page_size: 20, active_count: 0, archived_count: 0 });
      if (p === "/vehicsim/regression") return reply({ items: [], kpis: { total: 0, passed: 0, failed: 0, running: 0 } });
      return reply([]);
    });
    const page = await context.newPage();
    const pageErrors = [];
    page.on("pageerror", error => pageErrors.push(error.message));
    await page.goto(base + (role === "ADMIN" || role === "MANAGER" ? "/workspace/8/members" : "/my-work"));
    if (role === "ADMIN" || role === "MANAGER") {
      const name = page.getByRole("link", { name: "Thành viên thử nghiệm", exact: true });
      try { await name.waitFor({ timeout: 12000 }); }
      catch (error) { throw new Error(`${role}: member link unavailable at ${page.url()}: ${(await page.locator("body").innerText()).slice(0, 600)}; errors: ${pageErrors.join("; ")}`, { cause: error }); }
      assert.equal(await name.getAttribute("href"), "/workspace/8/members/9");
      // Tên thành viên là link: nhận ra nhờ màu link khác chữ trong bảng (gạch chân chỉ khi rê chuột).
      assert(await name.evaluate(el => getComputedStyle(el).textDecorationLine.includes("underline")
        || (!!el.parentElement && getComputedStyle(el).color !== getComputedStyle(el.parentElement).color)), `${role}: member navigation is recognizable`);
      const row = name.locator("xpath=ancestor::tr");
      await row.locator("td").nth(3).click();
      assert.equal(new URL(page.url()).pathname, "/workspace/8/members", `${role}: non-link cells do not navigate`);
      await name.focus(); await page.keyboard.press("Enter");
      await page.waitForURL(url => url.pathname === "/workspace/8/members/9");
    }
    const bell = page.getByRole("button", { name: /Thông báo/ }).first();
    await bell.waitFor(); await bell.click();
    const dialog = page.getByRole("dialog", { name: "Thông báo" });
    const old = dialog.getByRole("button", { name: /Thông báo đã đọc/ });
    const fresh = dialog.getByRole("button", { name: /Thông báo chưa đọc/ });
    assert.equal(await old.isDisabled(), true, `${role}: already-read notification has no action`);
    assert.equal(await fresh.isEnabled(), true, `${role}: unread notification can be marked read`);
    assert((await fresh.innerText()).includes("Đánh dấu đã đọc"));
    assert(await fresh.evaluate(el => parseFloat(getComputedStyle(el).borderTopWidth) > 0 && getComputedStyle(el).borderTopStyle === "solid"));
    await fresh.click();
    await page.waitForFunction(() => Array.from(document.querySelectorAll("button:disabled")).some(el => el.textContent?.includes("Thông báo chưa đọc")));
    assert.equal(writes, 1, `${role}: marking read makes exactly one request`);
    await context.close();
  }
  console.log("PASS workspace navigation and notification action affordances for five roles; HTTP fixtures only.");
} finally {
  await browser.close();
}
