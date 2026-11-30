/** Kiểm thử Manager UI bằng HTTP fixture, không gọi backend thật. */
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const base = process.env.ACCOUNT_UI_URL || "http://localhost:3158";
const shots = process.env.ACCOUNT_UI_SHOTS;
const ticket = { id: 7, title: "Cấp tài khoản mới", description: "Nhân sự mới", file_name: "nhansu.xlsx", status: "PENDING", created_date: "2026-12-01", decided_at: null, decided_by_user_id: null, rejection_reason: null };
const detail = { ...ticket, created_count: 0, email_counts: { sent: 0, failed: 0, pending: 1 }, items: [{ id: 11, row_number: 2, last_name: "Nguyễn", middle_name: "Văn", first_name: "An", personal_email: "an@example.invalid", requested_role: "ENGINEER", generated_email: null, email_status: "PENDING" }] };
let previews = 0, creates = 0;
const browser = await chromium.launch(browserOptions());
try {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, reducedMotion: "reduce" });
  await context.addInitScript(() => { localStorage.setItem("vehicsim_access_token", "fixture-token"); });
  await context.route("**/api/v1/**", async route => {
    const req = route.request(), url = new URL(req.url()), p = url.pathname.replace("/api/v1", "");
    const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" };
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    const reply = (json, status = 200) => route.fulfill({ status, headers, json });
    if (p === "/auth/me") return reply({ id: 1, email: "manager@example.invalid", full_name: "Quản lý", role: "MANAGER", is_active: true });
    if (p === "/vehicsim/context") return reply({ detail: "Chưa có project" }, 404);
    if (p === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
    if (p === "/auth/mfa/status") return reply({ enabled: false });
    if (p === "/vehicsim/account-requests/template" || p === "/vehicsim/account-requests/7/attachment") {
      assert.equal(req.headers().authorization, "Bearer fixture-token");
      return route.fulfill({ status: 200, headers: { ...headers, "Content-Type": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" }, body: "file fixture" });
    }
    if (p === "/vehicsim/account-requests/preview") {
      previews++;
      assert.match(req.headers()["content-type"], /multipart\/form-data; boundary=/);
      if (previews === 1) return reply({ detail: "File Excel không hợp lệ", errors: [{ rowNumber: 2, column: "personal_email", message: "Email không hợp lệ" }] }, 400);
      return reply({ items: [{ rowNumber: 2, lastName: "Nguyễn", middleName: "Văn", firstName: "An", personalEmail: "an@example.invalid", requestedRole: "ENGINEER" }] });
    }
    if (p === "/vehicsim/account-requests" && req.method() === "POST") {
      creates++;
      const body = req.postData();
      assert.match(body, /name="title"/); assert.match(body, /name="description"/); assert.match(body, /name="file"/);
      assert.doesNotMatch(body, /name="(?:workspace_id|project_id|requested_by_user_id)"/);
      return reply({ id: 7 });
    }
    if (p === "/vehicsim/account-requests" && req.method() === "GET") {
      const status = url.searchParams.get("status");
      return reply({ items: !status || status === "PENDING" ? [ticket] : [], page: Number(url.searchParams.get("page")), size: 10, total: !status || status === "PENDING" ? 1 : 0 });
    }
    if (p === "/vehicsim/account-requests/7") return reply(detail);
    return reply([]);
  });
  const page = await context.newPage();
  await page.goto(`${base}/account-requests?request_id=7`);
  const details = page.getByRole("dialog", { name: "Yêu cầu #7" });
  await details.getByText("an@example.invalid").waitFor({ timeout: 15000 });
  assert.equal(await details.getByText("—", { exact: true }).count() > 0, true);
  const attachment = page.waitForEvent("download");
  await details.getByRole("button", { name: "Tải file nhansu.xlsx" }).click();
  assert.equal((await attachment).suggestedFilename(), "nhansu.xlsx");
  await details.getByRole("button", { name: "Đóng", exact: true }).click();
  await page.getByRole("button", { name: "Tạo yêu cầu" }).click();
  const create = page.getByRole("dialog", { name: "Tạo yêu cầu cấp tài khoản" });
  const template = page.waitForEvent("download");
  await create.getByRole("button", { name: "Tải file mẫu" }).click();
  assert.equal((await template).suggestedFilename(), "mau-yeu-cau-tai-khoan.xlsx");
  await create.getByLabel("Tiêu đề").fill("Yêu cầu mới");
  await create.getByLabel("Mô tả").fill("Nhân sự mới");
  const chooser = create.locator('input[type="file"]');
  await chooser.setInputFiles({ name: "loi.xlsx", mimeType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buffer: Buffer.from("fixture") });
  await create.getByText("Dòng 2 · personal_email: Email không hợp lệ").waitFor();
  assert.equal(await create.getByRole("button", { name: "Gửi yêu cầu" }).isDisabled(), true);
  await chooser.setInputFiles({ name: "hop-le.xlsx", mimeType: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buffer: Buffer.from("fixture") });
  await create.getByText("1 dòng hợp lệ").waitFor();
  assert.equal(await create.getByText("Nguyễn Văn An").count(), 1);
  await create.getByRole("button", { name: "Gửi yêu cầu" }).click();
  await page.getByText("Đã gửi yêu cầu cấp tài khoản.").waitFor();
  assert.equal(creates, 1);
  if (shots) { await fs.mkdir(shots, { recursive: true }); await page.screenshot({ path: path.join(shots, "manager-desktop.png"), fullPage: true }); }
  await page.setViewportSize({ width: 375, height: 812 });
  await page.getByRole("button", { name: "Xem chi tiết" }).click();
  await details.getByText("an@example.invalid").waitFor();
  assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true, "mobile page overflow");
  if (shots) await page.screenshot({ path: path.join(shots, "manager-mobile-detail.png"), fullPage: true });
  await context.close();
  const other = await browser.newContext();
  await other.addInitScript(() => localStorage.setItem("vehicsim_access_token", "fixture-token"));
  let accountCalls = 0;
  await other.route("**/api/v1/**", route => {
    const p = new URL(route.request().url()).pathname.replace("/api/v1", "");
    const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*", "Access-Control-Allow-Methods": "GET,OPTIONS" };
    if (route.request().method() === "OPTIONS") return route.fulfill({ status: 204, headers });
    if (p.startsWith("/vehicsim/account-requests")) accountCalls++;
    if (p === "/auth/me") return route.fulfill({ headers, json: { id: 2, email: "reviewer@example.invalid", full_name: "Người duyệt", role: "REVIEWER", is_active: true } });
    if (p === "/vehicsim/context") return route.fulfill({ status: 404, headers, json: { detail: "Chưa có project" } });
    return route.fulfill({ headers, json: p === "/vehicsim/notifications" ? { items: [], unread_count: 0 } : [] });
  });
  const denied = await other.newPage();
  await denied.goto(`${base}/account-requests`);
  await denied.getByText("Trang này yêu cầu quyền truy cập").waitFor();
  assert.equal(accountCalls, 0);
  await other.close();
  console.log("PASS Manager UI: preview lỗi/hợp lệ, gửi, deep link, download xác thực, phân quyền, desktop/mobile (HTTP fixture)");
} finally { await browser.close(); }
