/** Browser HTTP fixtures only; no live accounts, production DB or CARLA. */
import assert from "node:assert/strict";
import path from "node:path";
import { chromium } from "playwright";

const base = process.env.SCENARIO_UI_URL || "http://127.0.0.1:3119";
const person = { id: 1, email: "scenario-fixture@example.invalid", full_name: "Kiểm thử", role: "ADMIN" };
const initial = Array.from({ length: 4 }, (_, index) => ({
  scenario_version_id: 101 + index, version_no: index + 2, summary: "fixture",
  ego_speed_kmh: index < 2 ? 40 : 50, trigger_distance_m: 20, pedestrian_speed_mps: 1.5,
  stops_at_curb: false, weather: "CLEAR", time_of_day: index % 2 ? "NIGHT" : "DAY",
  risk_label: "DANGEROUS", auto_label: "DANGEROUS", manual: false,
}));
const currentVariants = initial.map(row => ({ ...row }));
const writes = [];
const family = () => ({
  id: 42, code: "PX3", name: "Người đi bộ băng ngang", description: null,
  category: "CP_CROSSING", variants: 4, parameter_space: {}, runs: { PENDING: 3, RUNNING: 1 },
  baseline_progress: {}, failures: 0, baseline: "v1.0", created_at: "2026-11-29T00:00:00",
  version: 2, version_count: 2, base_version_id: 99,
  risk_counts: { DANGEROUS: currentVariants.filter(v => v.risk_label === "DANGEROUS").length,
    SAFE: currentVariants.filter(v => v.risk_label === "SAFE").length },
});
const browser = await chromium.launch({ headless: true, ...(process.env.BROWSER_EXECUTABLE ? { executablePath: process.env.BROWSER_EXECUTABLE } : {}) });
try {
  const context = await browser.newContext({ viewport: { width: 1366, height: 768 } });
  await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-token"));
  await context.route("**/api/v1/**", async route => {
    const request = route.request(), url = new URL(request.url());
    const p = url.pathname.replace("/api/v1", "");
    const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "*" };
    const reply = (body, status = 200) => route.fulfill({ status, headers, json: body });
    if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    if (p === "/auth/me") return reply(person);
    if (p === "/vehicsim/context") return reply({ project: { id: 1, name: "Fixture" }, workspace: null,
      vehicle: { id: 1, name: "Fixture" }, simulator: "vehicsim-kinematic-1.4",
      system: { id: 1, baseline: { id: 1, label: "v1.0" } }, versions: [], families: [{ id: 42, name: "Fixture", code: "PX3" }], parameters: [], reviewer_projects: [], project_writable: true });
    if (p === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
    if (p === "/vehicsim/projects/1") return reply({ id: 1, name: "Fixture", status: "ACTIVE", workspace: null });
    if (p === "/vehicsim/failures") return reply({ items: [], total: 0, page: 1, page_size: 100, pages: 1 });
    if (p === "/vehicsim/analysis/dataset") {
      const variants = initial.map((row, index) => ({ ...row, status: index % 2 ? "NOT_RUN" : "COMPLETED",
        run_id: index % 2 ? null : 200 + index, seed: index % 2 ? null : 48000 + index,
        metrics: index % 2 ? null : { outcome: index === 0 ? "SAFE" : "COLLISION", classification_status: "CLASSIFIED",
          verdict: index === 0 ? "PASS" : "FAIL", collision_occurred: index !== 0, impact_speed_mps: index === 0 ? null : 3,
          min_ttc_s: 1, min_distance_m: 1, false_activation: false, missed_activation: false } }));
      return reply({ scenario: { id: 42, code: "PX3", name: "Fixture", category: "CP_CROSSING" },
        baseline: { id: 1, label: "v1.0" }, reference: { vehicle_id: 1, simulator: "vehicsim-kinematic-1.4" },
        counts: { total: 4, completed: 2, not_run: 2, classified: 2, unclassified: 0, failures: 1, safe: 1 }, variants });
    }
    if (p === "/vehicsim/families") return reply([family()]);
    if (p === "/vehicsim/families/42/versions") return reply([
      { version: 1, base_version_id: 98, current: false, parameter_space: {}, variants: 4, risk_counts: { DANGEROUS: 4, SAFE: 0 }, runs: {}, created_at: "2026-11-28T00:00:00" },
      { version: 2, base_version_id: 99, current: true, parameter_space: {}, variants: 4, risk_counts: family().risk_counts, runs: family().runs, created_at: "2026-11-29T00:00:00" },
    ]);
    if (p === "/vehicsim/families/42/variants" && request.method() === "GET") {
      const old = url.searchParams.get("base_version_id") === "98";
      return reply({ scenario_id: 42, code: "PX3", version: old ? 1 : 2, base_version_id: old ? 98 : 99,
        current: !old, risk_counts: family().risk_counts, variants: old ? initial : currentVariants });
    }
    const match = p.match(/^\/vehicsim\/families\/42\/variants\/(\d+)\/risk-label$/);
    if (match && request.method() === "PUT") {
      const variant = currentVariants.find(v => v.scenario_version_id === Number(match[1]));
      const label = request.postDataJSON().label;
      writes.push({ id: Number(match[1]), label });
      variant.manual = label !== "AUTO";
      variant.risk_label = label === "AUTO" ? variant.auto_label : label;
      return reply(variant);
    }
    return reply([]);
  });
  const page = await context.newPage();
  await page.goto(`${base}/scenarios`);
  const familyRow = page.locator("#family-42");
  const variantAction = familyRow.getByRole("button", { name: /4 biến thể/ });
  await variantAction.waitFor();
  const appearance = locator => locator.evaluate(element => {
    const style = getComputedStyle(element);
    return { borderWidth: parseFloat(style.borderTopWidth), borderStyle: style.borderTopStyle,
      textDecoration: style.textDecorationLine, text: element.textContent || "",
      colored: !!element.parentElement && style.color !== getComputedStyle(element.parentElement).color };
  });
  const isOutlined = async locator => { const s = await appearance(locator); return s.borderWidth > 0 && s.borderStyle !== "none"; };
  assert(await isOutlined(variantAction), "Mở danh sách biến thể phải có hình nút");
  assert(await isOutlined(familyRow.getByRole("button", { name: /đang chạy/ })), "Xem run đang chạy phải có hình nút");
  // Sửa / Xóa nằm trong hộp thoại chi tiết; nút mở chi tiết và nút Xóa bên trong đều phải có hình nút.
  const detailAction = familyRow.getByRole("button", { name: /^Xem chi tiết họ kịch bản/ });
  assert(await isOutlined(detailAction), "Mở chi tiết họ kịch bản phải có hình nút");
  await detailAction.click();
  const detailModal = page.getByRole("dialog");
  assert(await isOutlined(detailModal.getByRole("button", { name: "Xóa", exact: true })), "Xóa phải có hình nút");
  await detailModal.getByRole("button", { name: "Đóng", exact: true }).last().click();
  await detailModal.waitFor({ state: "hidden" });
  const navigation = familyRow.locator('a[href^="/analysis/failures?"]');
  const navStyle = await appearance(navigation);
  assert(navStyle.textDecoration.includes("underline") || /[←→↗›]/.test(navStyle.text) || navStyle.colored, "Chuyển trang phải nhận ra được là link");
  await variantAction.click();
  await page.getByLabel("Nhãn biến thể #4").waitFor();
  await variantAction.focus();
  await page.keyboard.press("Enter");
  assert.equal(await variantAction.getAttribute("aria-expanded"), "false");
  await page.keyboard.press("Enter");
  await page.getByLabel("Nhãn biến thể #4").waitFor();
  assert.equal(await variantAction.getAttribute("aria-expanded"), "true");
  for (const width of [1366, 390]) {
    await page.setViewportSize({ width, height: width === 390 ? 844 : 768 });
    for (let index = 1; index <= 4; index++) {
      const select = page.getByLabel(`Nhãn biến thể #${index}`);
      await select.scrollIntoViewIfNeeded();
      assert.deepEqual(await select.locator("option").evaluateAll(nodes => nodes.map(node => node.value)), ["AUTO", "DANGEROUS", "SAFE"]);
      assert.equal(await select.isEnabled(), true);
    }
    if (process.env.SCENARIO_UI_SCREENSHOT_DIR) {
      await page.screenshot({ path: path.join(process.env.SCENARIO_UI_SCREENSHOT_DIR, `scenario-labels-${width}.png`) });
    }
  }
  const last = page.getByLabel("Nhãn biến thể #4");
  await last.selectOption("SAFE");
  await page.locator('[data-variant="104"]').getByText("An toàn · sửa tay").waitFor();
  assert.deepEqual(writes.at(-1), { id: 104, label: "SAFE" });
  assert.equal(currentVariants.length, 4);
  assert.deepEqual(currentVariants.slice(0, 3), initial.slice(0, 3));
  await last.selectOption("AUTO");
  await page.locator('[data-variant="104"] span.inline-flex').filter({ hasText: "Nguy hiểm" }).waitFor();
  assert.deepEqual(writes.at(-1), { id: 104, label: "AUTO" });
  await last.focus();
  await page.keyboard.press("End");
  await page.locator('[data-variant="104"]').getByText("An toàn · sửa tay").waitFor();
  assert.deepEqual(writes.at(-1), { id: 104, label: "SAFE" });
  await page.setViewportSize({ width: 1366, height: 768 });
  await page.locator("#family-42 select").selectOption("1");
  await page.getByText("Đang xem bản cũ v1.").waitFor();
  assert.equal(await page.getByLabel("Nhãn biến thể #4").isDisabled(), true);
  assert.equal(writes.length, 3);

  await page.goto(`${base}/projects/1/results?scenario_id=42`);
  await page.getByText("2 tình huống chưa có kết quả baseline hoàn tất phù hợp với nhóm xe và bộ mô phỏng này.", { exact: false }).waitFor();
  const row = page.getByRole("row", { name: /20 m/ });
  const cells = row.locator("td");
  assert.match(await cells.nth(0).innerText(), /Chưa đủ dữ liệu/);
  assert.match(await cells.nth(0).innerText(), /1 ca chưa có run phù hợp/);
  assert.match(await cells.nth(1).innerText(), /Va chạm/);
  assert.match(await cells.nth(1).innerText(), /1 ca chưa có run phù hợp/);
  if (process.env.SCENARIO_UI_SCREENSHOT_DIR) {
    await page.screenshot({ path: path.join(process.env.SCENARIO_UI_SCREENSHOT_DIR, "baseline-grid-incomplete.png") });
  }
  console.log("Scenario label browser fixture: PASS");
} finally {
  await browser.close();
}
