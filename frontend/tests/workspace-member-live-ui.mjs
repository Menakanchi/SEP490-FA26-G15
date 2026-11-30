/** Opt-in browser test: API requests can only reach the disposable local backend. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const backend = new URL(process.env.VSOS_MEMBER_UI_BACKEND);
const { VSOS_MEMBER_UI_WORKSPACE: workspace, VSOS_MEMBER_UI_INDEX: index, VSOS_MEMBER_UI_WIDTH: width,
  VSOS_MEMBER_UI_SCREENSHOTS: screenshots } = process.env;
assert.equal(backend.hostname, "127.0.0.1");
assert.equal(backend.protocol, "http:");
assert(Number(backend.port) > 0 && Number(backend.port) !== 8001);
for (const value of [workspace, index, width]) assert(/^\d+$/.test(value));
const frontend = "http://localhost:3000";
const browser = await chromium.launch(browserOptions());
try {
  const context = await browser.newContext({ viewport: { width: Number(width), height: 844 } });
  await context.route("**/*", async route => {
    const url = new URL(route.request().url());
    if (url.pathname.startsWith("/api/v1/") && ["localhost", "127.0.0.1"].includes(url.hostname)) {
      // A request still in flight when the context closes must not crash the run after every check has passed.
      return route.fetch({ url: `${backend.origin}${url.pathname}${url.search}` })
        .then(response => route.fulfill({ response }), () => route.abort().catch(() => {}));
    }
    if (url.origin === frontend) return route.continue();
    return route.abort();
  });
  const page = await context.newPage(), errors = [];
  page.on("pageerror", error => errors.push(error.message));
  page.on("dialog", dialog => dialog.accept());
  await page.goto(`${frontend}/login`);
  await page.locator("#login-email").fill("member-manager@example.invalid");
  await page.locator("#login-password").fill("Engineer-demo-only-2026!");
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await page.waitForURL("**/workspace");
  await page.goto(`${frontend}/workspace/${workspace}`);
  await page.getByRole("button", { name: "+ Thêm thành viên" }).click();
  // Opening the form focuses the email field and may scroll; measure both boxes in one frame so they share a scroll offset.
  const heading = page.getByRole("heading", { name: "Thành viên", exact: true }), link = page.getByRole("link", { name: "Quản lý thành viên" });
  await link.waitFor();
  const [title, manage] = await Promise.all([heading.elementHandle(), link.elementHandle()]).then(([h, l]) => page.evaluate(([h, l]) => {
    const box = el => { const r = el.getBoundingClientRect(); return { x: r.x, y: r.y, width: r.width, height: r.height }; };
    return [box(h), box(l)];
  }, [h, l]));
  assert(title.x + title.width <= manage.x || title.y + title.height <= manage.y, JSON.stringify({ title, manage }));
  for (const [role, label] of [["engineer", "Kỹ sư"], ["reviewer", "Người duyệt"]]) {
    const email = `member-${role}-${index}@example.invalid`;
    await page.getByLabel("Email của người dùng cần thêm").fill(email);
    await page.getByRole("button", { name: "Tìm", exact: true }).click();
    const candidate = page.getByText(email, { exact: true });
    await candidate.waitFor();
    const card = candidate.locator("xpath=../..");
    assert.equal(await card.getByText(label, { exact: true }).count(), 1);
    assert.equal(await card.locator("select").count(), 0);
    const response = page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname.endsWith(`/workspaces/${workspace}/members`));
    await card.getByRole("button", { name: "Thêm", exact: true }).click();
    assert.equal((await response).status(), 201);
    await page.getByText(`Đã thêm Demo User vào workspace với vai trò ${label}.`, { exact: true }).waitFor();
    const row = page.getByText(email, { exact: true }).locator("xpath=ancestor::div[.//button[normalize-space()='Bớt']][1]");
    await row.getByText(label, { exact: true }).waitFor();
    if (screenshots) await page.screenshot({ path: `${screenshots}/member-${role}-${width}.png`, fullPage: true });
    const removed = page.waitForResponse(r => r.request().method() === "DELETE" && new URL(r.url()).pathname.includes(`/workspaces/${workspace}/members/`));
    await row.getByRole("button", { name: "Bớt", exact: true }).click();
    const result = await removed;
    assert.equal(result.status(), 200);
    assert.equal((await result.json()).role_reverted, false);
    await page.getByText("Đã bớt Demo User khỏi workspace.", { exact: true }).waitFor();
  }
  assert.deepEqual(errors, []);
  await context.close();
  console.log(`PASS ${width}px: login, add and remove existing engineer and reviewer`);
} finally { await browser.close(); }
