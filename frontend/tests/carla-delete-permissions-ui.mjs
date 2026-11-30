/** Isolated browser fixtures only: no backend data or accounts are changed. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.CARLA_UI_URL || "http://127.0.0.1:3219";
if (!["localhost", "127.0.0.1", "[::1]"].includes(new URL(base).hostname)) throw new Error("Use a local frontend");
const browser = await chromium.launch(browserOptions());
const cases = [
  { role: "ENGINEER", writable: true, count: 1, own: true, foreign: false, referenced: true },
  { role: "ENGINEER", writable: true, count: 0, own: false, foreign: false, referenced: true },
  { role: "ENGINEER", writable: true, count: 1, own: false, foreign: false, referenced: true, offscreen: true },
  { role: "ENGINEER", writable: false, count: 0, own: false, foreign: false },
  { role: "REVIEWER", writable: true, count: 0, own: false, foreign: false },
  { role: "ADMIN", writable: true, count: 2, own: true, foreign: true, referenced: true },
  { role: "ENGINEER", writable: true, count: 1, own: true, foreign: false, referenced: true, failPreview: true },
];
try {
  for (const width of [320, 1440]) for (const item of cases) {
    const context = await browser.newContext({ viewport: { width, height: 844 } });
    await context.addInitScript(() => { localStorage.setItem("vehicsim_access_token", "fixture-only"); localStorage.setItem("vehicsim_project", "1"); });
    let fail = item.failPreview;
    const writes = [], errors = [];
    const ownReferenced = item.count === 0 || Boolean(item.offscreen);
    const runs = [
      { id: 101, project_id: 1, scenario_id: 12, status: "FAILED", purpose: "BASELINE", regression_test_id: null, optimization_trial_id: null, created_by_user_id: 8, has_references: false },
      { id: 102, project_id: 1, scenario_id: 12, status: "STOPPED", purpose: "BASELINE", regression_test_id: null, optimization_trial_id: null, created_by_user_id: 7, has_references: ownReferenced },
      { id: 103, project_id: 1, scenario_id: 12, status: "FAILED", purpose: "BASELINE", regression_test_id: null, optimization_trial_id: null, created_by_user_id: 7, has_references: true },
      { id: 104, project_id: 1, scenario_id: 12, status: "COMPLETED", purpose: "BASELINE", regression_test_id: null, optimization_trial_id: null, created_by_user_id: 7, has_references: false },
    ];
    await context.route("**/api/v1/**", async route => {
      const req = route.request(), path = new URL(req.url()).pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,POST,DELETE,OPTIONS" };
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      const reply = (body, status = 200) => route.fulfill({ status, headers, json: body });
      if (path === "/auth/me") return reply({ id: 7, email: "fixture@example.invalid", full_name: "Fixture", role: item.role, is_active: true });
      if (path === "/vehicsim/context") return reply({ project: { id: 1, name: "Demo" }, workspace: { id: 1, name: "Nhóm" }, vehicle: { id: 1, name: "Xe" }, system: { id: 1, baseline: null }, versions: [], families: [{ id: 12, code: "PX", name: "Họ thử" }], parameters: [], reviewer_projects: [], reviewer_can_decide: item.writable, project_writable: item.writable });
      if (path === "/vehicsim/carla/runs") return reply(runs);
      if (path === "/vehicsim/carla/status") return reply({ connected: false, configured: true, scenario_runner: true });
      if (path === "/vehicsim/carla/run-projects") return reply([{ id: 1, name: "Demo", run_count: 4 }]);
      if (path === "/vehicsim/families/12/carla-baselines/deletable") {
        if (fail) { fail = false; return reply({ detail: "Không khả dụng" }, 503); }
        return reply({ scenario_id: 12, deletable_count: item.count });
      }
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (req.method() !== "GET") { writes.push(`${req.method()} ${path}`); return reply({}, 405); }
      return reply([]);
    });
    const page = await context.newPage();
    page.on("pageerror", error => errors.push(error.message));
    await page.goto(`${base}/analysis/carla`);
    await page.getByRole("tab", { name: "Lượt chạy", exact: true }).click();
    await page.getByText("#0103", { exact: true }).waitFor();
    await page.getByText("Quản lý họ kịch bản", { exact: true }).click();
    const bulk = page.getByRole("button", { name: "Xóa lượt baseline lỗi / đã hủy", exact: true });
    if (item.role === "REVIEWER" || !item.writable) assert.equal(await bulk.count(), 0);
    else {
      if (item.failPreview) {
        await page.getByText("Không kiểm tra được lượt có thể xóa.", { exact: false }).waitFor();
        assert(await bulk.isDisabled());
        await page.getByRole("button", { name: "Thử lại", exact: true }).click();
      }
      await page.getByText(item.count ? `Có ${item.count} lượt baseline đủ điều kiện xóa` : "Không có lượt baseline nào đủ điều kiện xóa", { exact: false }).waitFor();
      assert.equal(await bulk.isEnabled(), item.count > 0);
    }
    assert.equal(await page.getByRole("button", { name: "Xóa kết quả lượt #0102" }).count(), item.own ? 1 : 0);
    assert.equal(await page.getByRole("button", { name: "Xóa kết quả lượt #0101" }).count(), item.foreign ? 1 : 0);
    assert.equal(await page.getByRole("button", { name: "Xóa kết quả lượt #0103" }).count(), 0);
    assert.equal(await page.getByRole("button", { name: "Xóa kết quả lượt #0104" }).count(), 0);
    if (item.referenced) assert((await page.getByText("Đang được tham chiếu, không thể xóa", { exact: true }).count()) > 0);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth), true);
    assert.deepEqual(writes, []); assert.deepEqual(errors, []);
    if (process.env.CARLA_UI_SCREENSHOT_DIR && item.role === "ENGINEER" && item.own && !item.failPreview) {
      await page.screenshot({ path: `${process.env.CARLA_UI_SCREENSHOT_DIR}/carla-delete-${width}.png`, fullPage: true });
    }
    await context.close();
    console.log(`PASS ${width}px ${item.role} writable=${item.writable} count=${item.count}${item.offscreen ? " offscreen" : ""}${item.failPreview ? " retry" : ""}`);
  }
} finally { await browser.close(); }
