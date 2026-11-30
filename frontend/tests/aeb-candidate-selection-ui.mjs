/** Browser fixture: no requests reach a real API and no data is persisted. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.AEB_UI_URL || "http://localhost:3000";
if (new URL(base).origin !== "http://localhost:3000") throw new Error("Use the local frontend");
const browser = await chromium.launch(browserOptions());
try {
  for (const width of [320, 1440]) {
    let selected = false, writes = 0;
    const context = await browser.newContext({ viewport: { width, height: 844 } });
    await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-only"));
    await context.route("**/*", async route => {
      const request = route.request(), url = new URL(request.url());
      if (!url.pathname.startsWith("/api/v1/")) return url.origin === base ? route.continue() : route.abort();
      const path = url.pathname.replace("/api/v1", "");
      const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" };
      if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
      const reply = (body, status = 200) => route.fulfill({ status, headers, json: body });
      const params = { TTC_THRESHOLD: 1.8, BRAKE_ACTIVATION_DELAY: 0.15, MAX_DECELERATION: 8, BRAKE_BUILDUP_RATE: 20 };
      const versions = [
        { id: 10, label: "Baseline", version_number: 1, source: "MANUAL", status: "BASELINE", parameters: params },
        { id: 20, label: "Trial-Demo", version_number: 2, source: "OPTIMIZATION", status: selected ? "CANDIDATE" : "DRAFT", parameters: params },
      ];
      const run = { id: 1, name: "Demo", scenario_id: 5, status: "COMPLETED", completed_trials: 1, max_trials: 1, pareto_count: 1 };
      const trial = { id: 101, trial_number: 1, candidate_aeb_version_id: 20, status: "COMPLETED", is_pareto_optimal: true,
        constraint_violated: false, rms_jerk_mps3: 1, impact_speed_mps: 0, stopping_distance_m: 10, parameters: params };
      if (path === "/auth/me") return reply({ id: 7, email: "fixture@example.invalid", full_name: "Demo", role: "ENGINEER", is_active: true });
      if (path === "/vehicsim/context") return reply({ project: { id: 1, name: "Demo" }, workspace: { id: 1, name: "Demo" }, vehicle: { id: 1, name: "Xe" }, system: { id: 1, baseline: { id: 10, label: "Baseline" } }, versions, families: [{ id: 5, code: "PX", name: "Demo" }], parameters: [], reviewer_projects: [], reviewer_can_decide: true, project_writable: true });
      if (path === "/vehicsim/aeb/versions") return reply(versions);
      if (path === "/vehicsim/regression") return reply({ items: selected ? [{ id: 30, candidate_version_id: 20 }] : [] });
      if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
      if (path === "/vehicsim/optimizations") return reply([run]);
      if (path === "/vehicsim/optimizations/1") return reply(run);
      if (path === "/vehicsim/optimizations/1/pareto") return reply([trial]);
      if (path === "/vehicsim/optimizations/1/select/101" && request.method() === "POST") {
        writes++;
        selected = true;
        return reply({ candidate_aeb_version_id: 20, regression_test_id: 30, status: "VERIFICATION_CREATED" });
      }
      return reply([], request.method() === "GET" ? 200 : 405);
    });
    const page = await context.newPage(), errors = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.goto(`${base}/aeb/versions`);
    // Bộ lọc cột giữ danh sách giá trị (có "bản thử") trong popover ẩn ở tiêu đề: chỉ chờ nhãn đang hiện trong bảng / thẻ.
    await page.getByText("bản thử", { exact: true }).filter({ visible: true }).first().waitFor();
    await page.goto(`${base}/aeb/candidates`);
    await page.getByText("Chưa có ứng viên AEB nào đang chờ", { exact: true }).waitFor();
    assert.equal(writes, 0);
    await page.goto(`${base}/aeb/mobo/pareto?run_id=1`);
    await page.getByRole("button", { name: "Chọn làm ứng viên", exact: true }).click();
    await page.getByText("Đã chọn", { exact: true }).waitFor();
    assert.equal(writes, 1);
    await page.goto(`${base}/aeb/candidates`);
    const candidate = page.getByText("AEB Trial-Demo", { exact: true }).filter({ visible: true });
    await (width < 640 ? candidate.first() : candidate.last()).waitFor();
    assert.deepEqual(errors, []);
    await page.screenshot();
    await context.close();
    console.log(`PASS ${width}px: draft stays out of candidates until selected`);
  }
} finally { await browser.close(); }
