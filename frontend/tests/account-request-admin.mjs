/** Admin workflow against browser HTTP fixtures; never contacts SMTP or a real database. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";
import fs from "node:fs/promises";
import path from "node:path";

const base = process.env.ADMIN_UI_URL || "http://localhost:3158";
const actor = { id: 1, email: "admin@example.invalid", full_name: "Admin", role: "ADMIN" };
let ticket = { id: 44, title: "Tuyển kỹ sư", description: "Nhân sự mới", requested_by_user_id: 9,
  file_name: "nhan-su.xlsx", status: "PENDING", decided_by_user_id: null, rejection_reason: null,
  created_date: "2026-12-01T10:00:00", decided_at: null, created_count: 0,
  email_counts: { pending: 1, sent: 0, failed: 0 }, items: [{ id: 77, row_number: 2,
    last_name: "Nguyễn", middle_name: null, first_name: "An", personal_email: "an@example.invalid",
    generated_email: "anna@vehicsim.com", requested_role: "ENGINEER", email_status: "PENDING", email_sent_at: null }] };
let reads = 0, approvals = 0, retries = 0, rejects = 0, failList = false;
const browser = await chromium.launch(browserOptions());
try {
  const context = await browser.newContext({ viewport: { width: 1366, height: 768 } });
  await context.addInitScript(() => localStorage.setItem("vehicsim_access_token", "browser-fixture-token"));
  await context.route("**/api/v1/**", async route => {
    const req = route.request(), url = new URL(req.url()), p = url.pathname.replace("/api/v1", "");
    const reply = (body, status = 200) => route.fulfill({ status, contentType: "application/json", body: JSON.stringify(body), headers: { "Access-Control-Allow-Origin": "*" } });
    if (req.method() === "OPTIONS") return route.fulfill({ status: 204, headers: { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type", "Access-Control-Allow-Methods": "GET,POST,OPTIONS" } });
    if (p === "/auth/me") return reply(actor);
    if (p === "/auth/mfa/status") return reply({ enabled: false });
    if (p === "/vehicsim/my-workspaces") return reply([]);
    if (p === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
    if (p === "/vehicsim/admin/users") return reply({ items: [], total: 0, page: 1, page_size: 20 });
    if (p === "/vehicsim/admin/account-requests") {
      if (failList && url.searchParams.get("status") === "APPROVED") return reply({ detail: "unavailable" }, 503);
      const match = !url.searchParams.get("status") || url.searchParams.get("status") === ticket.status;
      return reply({ items: match ? [ticket] : [], total: match ? 1 : 0, page: 0, size: Number(url.searchParams.get("size")) });
    }
    if (p === "/vehicsim/admin/account-requests/44" && req.method() === "GET") { reads++; return reply(ticket); }
    if (p === "/vehicsim/admin/account-requests/44/approve") {
      approvals++; ticket = { ...ticket, status: "APPROVED", created_count: 1 }; return reply({ id: 44 });
    }
    if (p === "/vehicsim/admin/account-requests/items/77/resend-email") {
      retries++; ticket = { ...ticket, email_counts: { pending: 1, sent: 0, failed: 0 }, items: [{ ...ticket.items[0], email_status: "PENDING" }] };
      return route.fulfill({ status: 202, headers: { "Access-Control-Allow-Origin": "*" }, body: "" });
    }
    if (p === "/vehicsim/admin/account-requests/44/reject") {
      rejects++; ticket = { ...ticket, status: "REJECTED", rejection_reason: req.postDataJSON().reason }; return reply({ id: 44 });
    }
    if (p.startsWith("/avatars/")) return reply({}, 404);
    if (p === "/vehicsim/context") return reply({ project: null, workspace: null, vehicle: null, system: null, versions: [], families: [], parameters: [], reviewer_projects: [], reviewer_can_decide: false, project_writable: false });
    return reply({ items: [], total: 0 });
  });
  const page = await context.newPage(); page.setDefaultTimeout(15000);
  const errors = []; page.on("pageerror", error => errors.push(error.message));
  await page.goto(`${base}/admin/users?tab=requests&request_id=44`);
  const dialog = page.getByRole("dialog", { name: "Yêu cầu #44" });
  try { await dialog.getByText("anna@vehicsim.com").waitFor(); }
  catch (error) { console.error("URL:", page.url(), "BODY:", await page.locator("body").innerText()); throw error; }
  const screenshots = path.resolve("../target/account-phase03-screenshots");
  await fs.mkdir(screenshots, { recursive: true });
  await page.screenshot({ path: path.join(screenshots, "admin-request-desktop.png"), fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({ path: path.join(screenshots, "admin-request-mobile.png"), fullPage: true });
  await page.setViewportSize({ width: 1366, height: 768 });
  assert.equal(new URL(page.url()).searchParams.get("tab"), "requests");
  await dialog.getByRole("button", { name: "Duyệt và tạo tài khoản" }).click();
  await dialog.getByText(/Hệ thống sẽ tự động tạo 1 tài khoản/).waitFor();
  await dialog.getByRole("button", { name: "Xác nhận duyệt" }).click();
  await dialog.getByText(/Email đang được xử lý/).waitFor();
  assert.equal(approvals, 1);
  assert.equal(await dialog.getByRole("button", { name: "Duyệt và tạo tài khoản" }).count(), 0);
  const previousReads = reads;
  await page.waitForTimeout(4500);
  assert(reads > previousReads, "pending delivery must poll while the dialog is open");
  ticket = { ...ticket, email_counts: { pending: 0, sent: 0, failed: 1 }, items: [{ ...ticket.items[0], email_status: "FAILED" }] };
  await dialog.getByRole("button", { name: "Làm mới" }).click();
  await dialog.getByRole("button", { name: "Gửi lại" }).click();
  await dialog.getByText(/đã được xếp lại/).waitFor(); assert.equal(retries, 1);
  await dialog.getByRole("button", { name: "Đóng", exact: true }).last().click();
  assert.equal(new URL(page.url()).searchParams.has("request_id"), false);
  await page.getByRole("button", { name: "Danh sách tài khoản" }).click();
  await page.getByRole("heading", { name: "Danh sách tài khoản" }).waitFor();
  assert.equal(new URL(page.url()).searchParams.has("tab"), false);
  ticket = { ...ticket, status: "PENDING", created_count: 0 };
  await page.goto(`${base}/admin/users?tab=requests&request_id=44`);
  await dialog.getByRole("button", { name: "Từ chối", exact: true }).click();
  await dialog.getByLabel("Lý do từ chối").fill("Cần bổ sung thông tin");
  await dialog.getByRole("button", { name: "Xác nhận từ chối" }).click();
  await dialog.getByText("Cần bổ sung thông tin").waitFor(); assert.equal(rejects, 1);
  await dialog.getByRole("button", { name: "Đóng", exact: true }).last().click();
  failList = true;
  await page.getByRole("combobox").first().selectOption("APPROVED");
  await page.getByRole("alert").filter({ hasText: "Không tải được yêu cầu" }).waitFor();
  assert.equal(await page.getByRole("region", { name: "Danh sách yêu cầu cấp tài khoản" }).count(), 0, "failed refresh must hide stale rows");
  await page.setViewportSize({ width: 390, height: 844 });
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  assert.deepEqual(errors, []);
  console.log("PASS account request admin: deep link, approval, polling, 202 retry, reject, tabs, mobile; HTTP fixtures only.");
} finally { await browser.close(); }
