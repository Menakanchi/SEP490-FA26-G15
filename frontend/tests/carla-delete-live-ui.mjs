/** Real browser + real HTTP backend. All API traffic is confined to the disposable demo backend. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const frontend = new URL(process.env.VSOS_ENGINEER_UI_URL);
const backend = new URL(process.env.VSOS_ENGINEER_UI_BACKEND);
const { VSOS_ENGINEER_UI_TOKEN: token, VSOS_ENGINEER_UI_PROJECT: project, VSOS_ENGINEER_UI_FAMILY: family,
  VSOS_ENGINEER_UI_RUN: run, VSOS_ENGINEER_UI_WIDTH: width, VSOS_ENGINEER_UI_SCREENSHOTS: screenshots } = process.env;
assert.equal(frontend.origin, "http://localhost:3000");
assert.equal(backend.hostname, "127.0.0.1");
assert.equal(backend.protocol, "http:");
assert(Number(backend.port) > 0 && Number(backend.port) !== 8001);
for (const value of [project, family, run, width]) assert(/^\d+$/.test(value));
assert(token);
const first = Number(run), second = first + 1, colleague = first + 2, referenced = first + 4;
const browser = await chromium.launch(browserOptions());
try {
  const context = await browser.newContext({ viewport: { width: Number(width), height: 844 } });
  await context.addInitScript(({ token, project }) => {
    localStorage.setItem("vehicsim_access_token", token);
    localStorage.setItem("vehicsim_project", project);
  }, { token, project });
  await context.route("**/*", async route => {
    const url = new URL(route.request().url());
    if (url.pathname.startsWith("/api/v1/") && ["localhost", "127.0.0.1"].includes(url.hostname)) {
      const response = await route.fetch({ url: `${backend.origin}${url.pathname}${url.search}` });
      return route.fulfill({ response });
    }
    if (url.origin === frontend.origin) return route.continue();
    return route.abort();
  });
  const page = await context.newPage(), errors = [];
  page.on("pageerror", error => errors.push(error.message));
  page.on("dialog", dialog => dialog.accept());
  await page.goto(`${frontend.origin}/analysis/carla?family=${family}`);
  await page.getByRole("tab", { name: "Lượt chạy", exact: true }).click();
  await page.getByText(`#${referenced}`, { exact: true }).waitFor();
  const otherFamilyRun = first === 91100 ? 91112 : 91102;
  assert.equal(await page.getByText(`#${otherFamilyRun}`, { exact: true }).count(), 0);
  await page.getByLabel("Hiển thị tất cả họ").check();
  await page.getByText(`#${otherFamilyRun}`, { exact: true }).waitFor();
  await page.getByText("Hủy và xóa theo họ vẫn chỉ áp dụng cho", { exact: false }).waitFor();
  await page.getByLabel("Hiển thị tất cả họ").uncheck();
  assert.equal(await page.getByText(`#${otherFamilyRun}`, { exact: true }).count(), 0);
  await page.getByText("Quản lý họ kịch bản", { exact: true }).click();
  const bulk = page.getByRole("button", { name: "Xóa lượt baseline lỗi / đã hủy", exact: true });
  await page.getByText("Có 2 lượt baseline đủ điều kiện xóa", { exact: false }).waitFor();
  assert(await bulk.isEnabled());
  assert.equal(await page.getByRole("button", { name: `Xóa kết quả lượt #${colleague}` }).count(), 0);
  assert.equal(await page.getByRole("button", { name: `Xóa kết quả lượt #${referenced}` }).count(), 0);
  assert((await page.getByText("Đang được tham chiếu, không thể xóa", { exact: true }).count()) > 0);
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth), true);
  if (screenshots) await page.screenshot({ path: `${screenshots}/carla-before-${width}.png`, fullPage: true });
  const singleResponse = page.waitForResponse(r => r.request().method() === "DELETE" && new URL(r.url()).pathname.endsWith(`/runs/${first}`));
  await page.getByRole("button", { name: `Xóa kết quả lượt #${first}` }).click();
  assert.equal((await singleResponse).status(), 200);
  await page.getByText("Có 1 lượt baseline đủ điều kiện xóa", { exact: false }).waitFor();
  assert.equal(await page.getByText(`#${first}`, { exact: true }).count(), 0);
  assert.equal(await page.getByRole("button", { name: `Xóa kết quả lượt #${second}` }).count(), 1);
  const bulkResponse = page.waitForResponse(r => r.request().method() === "DELETE" && new URL(r.url()).pathname.endsWith(`/families/${family}/baseline-runs`));
  await bulk.click();
  assert.equal((await bulkResponse).status(), 200);
  await page.getByText("Không có lượt baseline nào đủ điều kiện xóa", { exact: false }).waitFor();
  assert(await bulk.isDisabled());
  await page.getByText("Đã xóa 1 lượt baseline.", { exact: false }).waitFor();
  assert.equal(await page.getByText(`#${second}`, { exact: true }).count(), 0);
  assert.equal(await page.getByText(`#${colleague}`, { exact: true }).count(), 1);
  assert.equal(await page.getByText(`#${referenced}`, { exact: true }).count(), 1);
  assert.deepEqual(errors, []);
  if (screenshots) await page.screenshot({ path: `${screenshots}/carla-after-${width}.png`, fullPage: true });
  await context.close();
  console.log(`PASS real browser + backend ${width}px: single and family deletion`);
} finally { await browser.close(); }
