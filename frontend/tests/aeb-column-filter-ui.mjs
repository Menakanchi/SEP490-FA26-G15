/** Browser regression for the shared column filter with fixture data. */
import assert from "node:assert/strict";
import { chromium } from "playwright";

const base = process.env.AEB_FILTER_UI_URL || "http://127.0.0.1:3107";
const parameters = { TTC_THRESHOLD: 1.5, BRAKE_ACTIVATION_DELAY: 0.15, MAX_DECELERATION: 8, BRAKE_BUILDUP_RATE: 20 };
const versions = ["BASELINE", "DRAFT", "ARCHIVED", "CANDIDATE"].map((status, index) => ({
  id: index + 1, label: `test-${index + 1}`, status, source: "MANUAL",
  created_at: "2026-12-01T00:00:00", notes: null,
  parameters: { ...parameters, TTC_THRESHOLD: index === 3 ? 2 : 1.5 },
}));
const browser = await chromium.launch({
  headless: true,
  executablePath: process.env.BROWSER_EXECUTABLE || "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
});
try {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  await context.addInitScript(() => {
    localStorage.setItem("vehicsim_access_token", "column-filter-fixture");
    sessionStorage.setItem("vehicsim_project", "1");
  });
  await context.route("**/api/v1/**", async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.replace("/api/v1", "");
    const reply = (body, status = 200) => route.fulfill({ status, contentType: "application/json", body: JSON.stringify(body) });
    if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type,x-vehicsim-project", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
    if (request.method() !== "GET") return reply({ detail: "Fixture is read-only" }, 405);
    if (path === "/auth/me") return reply({ id: 1, full_name: "Người kiểm thử", email: "fixture@example.test", role: "EXPERIENCER" });
    if (path === "/vehicsim/context") return reply({
      project: { id: 1, name: "Project kiểm thử" }, workspace: null, vehicle: null,
      system: { id: 1, name: "AEB", baseline: versions[0] }, project_writable: true,
      reviewer_projects: [], reviewer_can_decide: false, parameters: [], families: [], versions,
    });
    if (path === "/vehicsim/aeb/versions") return reply(versions);
    if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
    return reply({ detail: "Outside column filter fixture" }, 404);
  });
  const page = await context.newPage();
  page.setDefaultTimeout(15000);
  const errors = [];
  page.on("pageerror", (error) => errors.push(error.message));
  await page.goto(`${base}/aeb/versions`);
  const rows = page.locator("table tbody tr");
  await rows.first().getByText("AEB test-1").waitFor();
  assert.equal(await rows.count(), 4);
  const popup = page.locator("form:popover-open");
  const open = (label) => page.getByRole("button", { name: `Lọc cột ${label}`, exact: true }).click();
  const apply = () => popup.getByRole("button", { name: "Áp dụng", exact: true }).click();
  const clear = async (label) => {
    await open(label);
    await popup.getByRole("button", { name: "Xóa lọc", exact: true }).click();
  };

  await open("Trạng thái");
  await popup.getByRole("searchbox").fill("bản thử");
  await popup.getByRole("checkbox", { name: "bản thử", exact: true }).uncheck();
  await apply();
  assert.equal(await rows.count(), 3, "Unchecking a searched value preserves hidden selections");
  assert.ok((await rows.allInnerTexts()).every((text) => !text.includes("bản thử")));
  await clear("Trạng thái");

  await open("Trạng thái");
  await popup.getByRole("checkbox", { name: "Chọn tất cả", exact: true }).uncheck();
  await popup.getByRole("checkbox", { name: "bản thử", exact: true }).check();
  await apply();
  assert.equal(await rows.count(), 1, "Explicit checkbox selections continue to work");
  await clear("Trạng thái");

  await open("Phiên bản");
  await popup.getByRole("searchbox").fill("1 tham so khac ban co so");
  assert.equal(await popup.getByRole("checkbox", { name: /AEB test-4 1 tham số khác bản cơ sở/ }).count(), 1);
  await apply();
  assert.equal(await rows.count(), 1, "Search matches the secondary text displayed in the column");
  assert.match(await rows.first().innerText(), /AEB test-4/);
  assert.match(await rows.first().innerText(), /1 tham số khác bản cơ sở/);
  await clear("Phiên bản");
  assert.equal(await rows.count(), 4);

  for (let index = 5; index <= 12; index++) {
    versions.push({ id: index, label: `test-${index}`, status: "CANDIDATE", source: "MANUAL", created_at: "2026-12-01T00:00:00", notes: null, parameters: { ...parameters } });
  }
  await page.reload();
  await rows.first().getByText("AEB test-1").waitFor();
  assert.equal(await rows.count(), 8);
  await page.getByRole("button", { name: "Trang 2", exact: true }).click();
  assert.equal(await rows.count(), 4);
  await open("Trạng thái");
  await popup.getByRole("searchbox").fill("ứng viên");
  await popup.getByRole("checkbox", { name: "ứng viên", exact: true }).uncheck();
  await apply();
  assert.equal(await rows.count(), 3, "Filtering resets pagination and retains other statuses");
  await clear("Trạng thái");

  await page.setViewportSize({ width: 390, height: 760 });
  await open("Phiên bản");
  await popup.getByRole("searchbox").fill("1 tham số khác");
  const box = await popup.boundingBox();
  assert.ok(box && box.x >= 0 && box.x + box.width <= 390, "Popup fits the mobile viewport");
  await apply();
  assert.equal(await rows.count(), 1);
  assert.deepEqual(errors, []);
  console.log("AEB column filter regressions passed.");
  await context.close();
} finally {
  await browser.close();
}
