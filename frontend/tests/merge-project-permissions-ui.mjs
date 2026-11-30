/** UI permission checks use intercepted API fixtures; no writes or real accounts. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.PROJECT_UI_URL || "http://127.0.0.1:3219";
if (!["127.0.0.1", "localhost", "[::1]"].includes(new URL(base).hostname)) throw new Error("Use a local fixture server");
const browser = await chromium.launch(browserOptions());
const cases = [
  ["ENGINEER", false, true, true], ["ENGINEER", false, false, false],
  ["REVIEWER", false, true, false], ["REVIEWER", false, false, false], ["REVIEWER", true, true, true],
  ["REVIEWER", true, false, false], ["EXPERIENCER", true, true, true],
  ["EXPERIENCER", true, false, false],
];
try {
  for (const [role, personal, writable, expected] of cases) {
    const context = await browser.newContext({ viewport: { width: 320, height: 844 } });
    await context.addInitScript(() => { localStorage.setItem("vehicsim_access_token", "fixture-only"); localStorage.setItem("vehicsim_project", "1"); });
    await context.route("**/api/v1/**", async route => {
      const req = route.request(), path = new URL(req.url()).pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,OPTIONS" };
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      if (req.method() !== "GET") return route.abort();
      const reply = json => route.fulfill({ status: 200, headers, json });
      if (path === "/auth/me") return reply({ id: 1, email: "fixture@example.invalid", full_name: "Fixture", role, is_active: true });
      if (path === "/vehicsim/context") return reply({ project: { id: 1, name: "Fixture" }, workspace: personal ? null : { id: 1, name: "Nhóm" }, vehicle: { id: 1, name: "Xe" }, system: { id: 1, baseline: null }, versions: [], families: [], parameters: [], reviewer_projects: [], reviewer_can_decide: role === "REVIEWER" && !personal && writable, project_writable: writable });
      if (path === "/vehicsim/projects") return reply({ items: [], total: 0, page: 1, page_size: 9, active_count: 0, archived_count: 0 });
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (/^\/avatars\/\d+$/.test(path)) return route.fulfill({ status: 404, headers });
      return reply([]);
    });
    const page = await context.newPage();
    const errors = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.goto(`${base}/scenarios`);
    await page.getByText("Chưa có họ kịch bản nào", { exact: true }).waitFor();
    if (expected) await page.getByRole("link", { name: "+ Nhập tham số", exact: true }).waitFor();
    else assert.equal(await page.getByRole("link", { name: "+ Nhập tham số", exact: true }).count(), 0);
    assert.deepEqual(errors, [], `${role}: no page errors`);
    await context.close();
    console.log(`PASS ${role} ${personal ? "personal" : "team"} writable=${writable}`);
  }
} finally { await browser.close(); }
