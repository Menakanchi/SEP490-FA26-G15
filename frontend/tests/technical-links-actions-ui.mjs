/** Technical navigation and action styling with HTTP fixtures only; no live writes. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.TECHNICAL_UI_URL || "http://127.0.0.1:3156";
const parsed = new URL(base);
if (!["localhost", "127.0.0.1", "[::1]"].includes(parsed.hostname)) throw new Error("Use an isolated local frontend.");
const vehicle = { id: 8, name: "Xe kiểm thử", carla_blueprint_id: "vehicle.fixture", length_m: 4.8, width_m: 2, height_m: 1.5, num_wheels: 4, mass_kg: 2000, max_brake_decel_mps2: 8, carla_full_brake_decel_mps2: null, is_supported: true, in_use: false, run_count: 0 };
const regression = { id: 5, code: "TEST-QA", name: "Kiểm thử", baseline: "v1", candidate: "v2", status: "PASSED", scenarios: 1, progress: { done: 1, total: 1 }, fixed: 0, regressed: 0, created_by: "Kiểm thử", created_at: "2026-01-01" };
const recommendation = { id: 19, code: "REC-QA", regression_code: "TEST-QA", baseline: "v1", candidate: "v2", status: "PENDING", rates: {}, counts: {}, created_at: "2026-01-01" };
const family = { id: 42, code: "PX-QA", name: "Họ kiểm thử", version: 1, variants: 2, parameter_space: {}, baseline_progress: {}, runs: {}, failures: 0, baseline: "v1" };
const browser = await chromium.launch(browserOptions());

try {
  for (const role of ["ADMIN", "ENGINEER", "REVIEWER", "EXPERIENCER", "MANAGER"]) {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    await context.addInitScript(() => { localStorage.setItem("vehicsim_access_token", "fixture-only"); localStorage.setItem("vehicsim_project", "1"); });
    await context.route("**/api/v1/**", async route => {
      const req = route.request(), p = new URL(req.url()).pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,OPTIONS" };
      if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      if (req.method() !== "GET") return route.abort();
      const reply = body => route.fulfill({ status: 200, headers, json: body });
      if (p === "/auth/me") return reply({ id: 1, email: "technical@example.invalid", full_name: "Fixture", role });
      if (p === "/vehicsim/context") return reply({ project: { id: 1, name: "Fixture" }, workspace: role === "EXPERIENCER" ? null : { id: 1, name: "Fixture" }, vehicle: { id: 8, name: vehicle.name }, simulator: "vehicsim-kinematic-1.4", system: { id: 1, baseline: { id: 7, label: "v1" } }, versions: [], families: [{ id: 42, code: family.code, name: family.name }], parameters: [], reviewer_projects: [{ id: 1, name: "Fixture", can_decide: true }], reviewer_can_decide: true, project_writable: true });
      if (p === "/vehicsim/vehicles") return reply([vehicle]);
      if (p === "/vehicsim/vehicles/8") return reply({ ...vehicle, physics: {}, sensors: [], usage: [] });
      if (p === "/vehicsim/regression") return reply({ items: [regression], kpis: { total: 1, passed: 1, failed: 0, running: 0 } });
      if (p === "/vehicsim/regression/5") return reply({ id: 5, code: "TEST-QA", name: "Kiểm thử", status: "PASSED", review_decision: "PENDING", family: family.name, scenario_id: 42, baseline: { id: 7, label: "v1", status: "BASELINE" }, candidate: { id: 8, label: "v2", status: "CANDIDATE" }, key_parameters: [], parameter_diff: [], pass_criteria: { scenario_set: { variant_count: 1, mode: "all" } }, simulator: "vehicsim-kinematic-1.4", simulator_caveat: { carla: false, calibrated: false }, candidate_source: null, progress: { done: 1, total: 1 }, created_by: "Kiểm thử", created_at: "2026-01-01", summary: { counts: { scenarios: 1, fixed: 0, regressed: 0, unchanged: 1, new_collisions: 0 }, rates: { collision_baseline_pct: 0, collision_candidate_pct: 0, false_activation_baseline_pct: 0, false_activation_candidate_pct: 0 }, families: [], criteria: [], pairs: [] } });
      if (p === "/vehicsim/recommendations") return reply([recommendation]);
      if (p === "/vehicsim/decisions") return reply({ decisions: [], baselines: [] });
      if (p === "/vehicsim/families") return reply([family]);
      if (p === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      return reply([]);
    });
    const page = await context.newPage();
    const verifyLink = async (name, href) => {
      const link = page.getByRole("link", { name, exact: true }).filter({ visible: true });
      await link.waitFor();
      assert.equal(await link.getAttribute("href"), href);
      // Link đứng riêng không cần gạch chân thường trực: đủ khi có màu link khác chữ xung quanh, mũi tên hoặc gạch chân.
      assert(await link.evaluate(el => getComputedStyle(el).textDecorationLine.includes("underline") || /[←→↗›]/.test(el.textContent || "")
        || (!!el.parentElement && getComputedStyle(el).color !== getComputedStyle(el.parentElement).color)), `${role}: ${name} is recognizable as a link`);
      const row = link.locator("xpath=../..");
      const nonLink = row.locator("span").first();
      assert.notEqual(await nonLink.evaluate(el => getComputedStyle(el).userSelect), "none", `${role}: row text remains selectable`);
      const before = page.url();
      await nonLink.click();
      assert.equal(page.url(), before, `${role}: text outside a link does not navigate`);
      await link.focus();
      assert.equal(await link.evaluate(el => document.activeElement === el), true, `${role}: link is keyboard-focusable`);
      await page.keyboard.press("Enter");
      await page.waitForURL(url => url.pathname === href);
    };
    await page.goto(`${base}/vehicles`);
    await page.getByRole("link", { name: "Xe kiểm thử", exact: true }).waitFor();
    assert.equal(await page.getByRole("link", { name: "Chi tiết", exact: true }).getAttribute("href"), "/vehicles/8");
    await verifyLink("Xe kiểm thử", "/vehicles/8");
    if (role !== "MANAGER") {
      await page.goto(`${base}/validation/regression`);
      await page.getByRole("link", { name: "TEST-QA", exact: true }).filter({ visible: true }).waitFor();
      assert.equal(await page.getByRole("link", { name: "Chi tiết", exact: true }).filter({ visible: true }).getAttribute("href"), "/validation/regression/5");
      const secondary = role === "EXPERIENCER" ? "Kết luận" : "Khuyến nghị";
      const secondaryHref = role === "EXPERIENCER" ? "/projects/1/rounds/5" : "/validation/recommendations/5";
      assert.equal(await page.getByRole("region", { name: "Bảng kiểm thử hồi quy" }).getByRole("link", { name: secondary, exact: true }).getAttribute("href"), secondaryHref);
      const regressionErrors = [];
      const recordRegressionError = error => regressionErrors.push(error.message);
      page.on("pageerror", recordRegressionError);
      await verifyLink("TEST-QA", "/validation/regression/5");
      await page.getByRole("heading", { name: "Báo cáo kiểm thử hồi quy TEST-QA" }).waitFor();
      await page.getByText("Khác biệt theo kịch bản", { exact: true }).waitFor();
      await page.setViewportSize({ width: 320, height: 844 });
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth), true, `${role}: regression detail fits 320px`);
      await page.setViewportSize({ width: 1440, height: 900 });
      assert.deepEqual(regressionErrors, [], `${role}: regression detail must render without JavaScript errors`);
      page.off("pageerror", recordRegressionError);
      if (role !== "EXPERIENCER") {
        await page.goto(`${base}/validation/recommendations`);
        await page.getByRole("link", { name: "REC-QA", exact: true }).waitFor();
        assert.equal(await page.getByRole("link", { name: "Chi tiết", exact: true }).getAttribute("href"), "/validation/recommendations/19");
        await verifyLink("REC-QA", "/validation/recommendations/19");
      }
      await page.goto(`${base}/scenarios/run`);
      const refresh = page.getByRole("button", { name: "Làm mới", exact: true });
      await refresh.waitFor();
      const style = await refresh.evaluate(el => ({ width: parseFloat(getComputedStyle(el).borderTopWidth), style: getComputedStyle(el).borderTopStyle }));
      assert(style.width > 0 && style.style === "solid", `${role}: Làm mới has an outlined button`);
    }
    await context.close();
    console.log(`PASS technical links and actions: ${role}`);
  }
} finally { await browser.close(); }
