/** Project controls in a browser with intercepted API fixtures; no real account or data. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.PROJECT_UI_URL || "http://127.0.0.1:3219";
if (!["localhost", "127.0.0.1", "[::1]"].includes(new URL(base).hostname)) throw new Error("Use a local fixture server");
const browser = await chromium.launch(browserOptions());
const journey = id => ({ project_id: id, round: 1, steps: [], next: "SCENARIO", baseline_label: "v1",
  counts: { families: 0, variants: 0, families_baseline_pending: 0, last_regression_id: null }, last_activity_at: null });
const project = id => ({ id, name: `Project QA ${id}`, status: "ACTIVE", workspace_id: null, description: "",
  vehicle_id: 1, vehicle_name: "Xe fixture", family_count: 0, run_count: 0, regression_count: 0,
  has_running_work: false, created_date: "2026-11-30T00:00:00Z", journey: journey(id) });
const projects = [project(991), project(992)];
const list = { items: projects, total: 2, page: 1, page_size: 9, active_count: 2, archived_count: 0 };
const writes = [], errors = [];
const outlined = async locator => locator.evaluate(element => { const style = getComputedStyle(element); return parseFloat(style.borderTopWidth) > 0 && style.borderTopStyle === "solid"; });
const buttonlike = async locator => locator.evaluate(element => { const style = getComputedStyle(element); return element.tagName === "BUTTON" && ((parseFloat(style.borderTopWidth) > 0 && style.borderTopStyle === "solid") || style.backgroundColor !== "rgba(0, 0, 0, 0)"); });
// Link nhận ra được nhờ gạch chân, mũi tên, hoặc màu link khác màu chữ xung quanh (không bắt buộc gạch chân mọi link).
const navigable = async locator => locator.evaluate(element => getComputedStyle(element).textDecorationLine.includes("underline") || /[←→↗›]/.test(element.textContent || "")
  || (!!element.parentElement && getComputedStyle(element).color !== getComputedStyle(element.parentElement).color));
try {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  await context.addInitScript(() => { localStorage.setItem("vehicsim_access_token", "fixture-only"); localStorage.setItem("vehicsim_project", "991"); });
  await context.route("**/api/v1/**", async route => {
    const req = route.request(), pathname = new URL(req.url()).pathname.replace("/api/v1", "");
    const reply = (body, status = 200) => route.fulfill({ status, contentType: "application/json", headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "*" }, body: JSON.stringify(body) });
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "*" } });
    if (req.method() !== "GET") { writes.push(`${req.method()} ${pathname}`); return reply({}, 405); }
    if (pathname === "/auth/me") return reply({ id: 41, email: "fixture@example.invalid", full_name: "Fixture", role: "EXPERIENCER", is_active: true });
    if (pathname === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
    if (pathname === "/vehicsim/my-workspaces") return reply([]);
    if (pathname === "/vehicsim/projects") return reply(list);
    if (pathname === "/vehicsim/context") {
      const selected = Number(req.headers()["x-vehicsim-project"]) || 991;
      return reply({ project: { id: selected, name: `Project QA ${selected}` }, workspace: null, vehicle: { id: 1, name: "Xe fixture" },
        system: { id: 1, baseline: null }, versions: [], families: [], parameters: [], reviewer_projects: [], project_writable: true });
    }
    const match = pathname.match(/^\/vehicsim\/projects\/(991|992)(\/journey)?$/);
    if (match) return reply(match[2] ? journey(Number(match[1])) : project(Number(match[1])));
    return reply([]);
  });
  const page = await context.newPage();
  page.on("pageerror", error => errors.push(error.message));
  await page.goto(`${base}/projects`);
  const a = page.getByRole("link", { name: "Project QA 991", exact: true }).locator("xpath=ancestor::section[1]");
  const b = page.getByRole("link", { name: "Project QA 992", exact: true }).locator("xpath=ancestor::section[1]");
  await a.waitFor(); await b.waitFor();
  const aContinue = a.getByRole("link", { name: /Tiếp tục: Thiết kế kịch bản/ });
  assert.equal(await aContinue.getAttribute("href"), "/projects/991/start"); assert(await navigable(aContinue));
  const bContinue = b.getByRole("button", { name: /Tiếp tục: Thiết kế kịch bản/ });
  assert(await buttonlike(bContinue), "Chọn project trước khi tiếp tục phải là nút");
  await a.getByRole("button", { name: "Thao tác với project" }).click();
  const settings = page.getByRole("menuitem", { name: "Cài đặt project" });
  assert.equal(await settings.getAttribute("href"), "/projects/991/settings"); assert(await navigable(settings));
  for (const label of ["Lưu trữ", "Xoá vĩnh viễn"]) {
    const action = page.getByRole("menuitem", { name: label, exact: true });
    assert.equal(await action.evaluate(element => element.tagName), "BUTTON"); assert(await outlined(action), `${label} có viền`);
  }
  await page.getByRole("menuitem", { name: "Lưu trữ", exact: true }).click();
  await page.getByRole("heading", { name: "Lưu trữ project?" }).waitFor();
  await page.getByRole("button", { name: "Huỷ", exact: true }).click();
  await page.goto(`${base}/projects/991`);
  const direct = page.locator('section[aria-labelledby="next-step-title"]').getByRole("link", { name: "Thiết kế kịch bản", exact: true });
  await direct.waitFor(); assert.equal(await direct.getAttribute("href"), "/projects/991/start"); assert(await navigable(direct));
  const timeline = page.getByRole("link", { name: "Mở bước chạy carla", exact: true });
  assert.equal(await timeline.getAttribute("href"), "/scenarios/run"); assert(await navigable(timeline));
  await page.goto(`${base}/projects/992`);
  const choose = page.getByRole("button", { name: "Mở project và tiếp tục", exact: true });
  await choose.waitFor(); assert(await buttonlike(choose));
  await choose.click(); await page.waitForURL(url => url.pathname === "/projects/992/start");
  assert.equal(await page.evaluate(() => localStorage.getItem("vehicsim_project")), "992");
  assert.deepEqual(writes, []); assert.deepEqual(errors, []);
  console.log("Project controls and navigation: PASS (HTTP fixtures only)");
  await context.close();
} finally { await browser.close(); }
