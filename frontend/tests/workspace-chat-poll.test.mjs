// Browser regression with isolated HTTP fixtures; no real accounts or database are touched.
import { chromium } from "playwright";
import assert from "node:assert/strict";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.CHAT_TEST_URL || "http://127.0.0.1:3198";
const user = { id: 901, email: "chat-fixture@example.invalid", full_name: "Kỹ sư thử", role: "ENGINEER" };
const workspaces = Array.from({ length: 5 }, (_, i) => ({ id: i + 1, name: `Workspace ${i + 1}`, status: "ACTIVE", manager: { id: 903, full_name: "Quản lý", email: "manager@example.invalid" }, member_count: 1, project_count: 0, pending_report_count: 0, created_date: "2026-11-29T10:00:00" }));
const message = { id: 42, workspace_id: 1, message_text: "Tin đầu tiên", sender: { id: 902, full_name: "Đồng nghiệp", email: "sender@example.invalid" }, created_date: "2026-11-29T10:00:00" };
const initial = new Set();
let sent = false;
let streams = 0;
const browser = await chromium.launch(browserOptions());
try {
  const context = await browser.newContext({ viewport: { width: 390, height: 844 } });
  await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-token"));
  await context.route("**/api/v1/**", async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const path = url.pathname.replace("/api/v1", "");
    const reply = (body) => route.fulfill({ status: 200, contentType: "application/json", headers: { "Access-Control-Allow-Origin": "*" }, body: JSON.stringify(body) });
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
    if (path === "/auth/me") return reply(user);
    if (path === "/vehicsim/my-workspaces") return reply(workspaces);
    if (path === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
    if (path === "/vehicsim/context") return reply({ project: null, workspace: null, vehicle: null, system: null, versions: [], families: [], parameters: [] });
    const match = path.match(/^\/vehicsim\/workspaces\/(\d+)\/messages(\/stream)?$/);
    if (match) {
      const id = Number(match[1]);
      if (match[2]) {
        streams++;
        return route.fulfill({ status: 200, contentType: "text/event-stream", headers: { "Access-Control-Allow-Origin": "*" }, body: "event: ready\ndata: ok\n\n" });
      }
      if (!url.searchParams.has("after") && url.searchParams.get("limit") === "1") initial.add(id);
      return reply(id === 1 && sent ? [message] : []);
    }
    return reply([]);
  });
  const page = await context.newPage();
  page.on("pageerror", (error) => console.error("Browser error:", error.message));
  await page.goto(`${base}/workspace`);
  await page.waitForFunction(() => !!document.querySelector('button[aria-label="Trao đổi workspace"]'), null, { timeout: 10000 }).catch(async (error) => { console.error("URL:", page.url(), "Body:", (await page.locator("body").innerText()).slice(0, 1200)); throw error; });
  await page.waitForTimeout(1000);
  assert.equal(initial.size, 5, "all five background histories were checked");
  assert.equal(streams, 0, "background checks must not consume SSE connections");
  sent = true;
  await page.getByRole("button", { name: /Trao đổi workspace: có tin mới/ }).waitFor({ timeout: 20000 });
  await page.getByRole("button", { name: /Trao đổi workspace: có tin mới/ }).click();
  await page.getByText("Tin đầu tiên").waitFor();
  await page.waitForTimeout(500);
  assert(streams >= 1, "the open chat establishes an SSE connection");
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
  await context.close();
  console.log("PASS: five background workspaces, first message after empty history, chat SSE request at mobile width (HTTP fixtures)");
} finally {
  await browser.close();
}
