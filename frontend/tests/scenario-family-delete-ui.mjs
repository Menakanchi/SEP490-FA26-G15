/** Kiểm tra tương tác xóa họ với HTTP fixture; không gọi backend hoặc sửa dữ liệu thật. */
import assert from "node:assert/strict";
import { chromium } from "playwright";

const base = process.env.SCENARIO_UI_URL || "http://localhost:3130";
const browser = await chromium.launch({ headless: true, executablePath: process.env.BROWSER_EXECUTABLE || "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe" });
const actor = role => ({ id: 999901, email: "scenario@example.invalid", full_name: "Fixture", role });
const family = (id, name) => ({ id, code: `CP-${id}`, name, description: null, category: "CP_CROSSING",
  version: 1, version_count: 1, parameter_space: {}, variants: 1, runs: {}, failures: 0, created_at: "2026-11-27T10:00:00" });
const malicious = '<img src=x onerror="window.__injected=1">';
let families = [family(41, malicious), family(42, "Có dữ liệu")];
const writes = [];
const requests = [];
let unblockDelete;
let deleteStarted;

async function session(role, { writable = true, reviewerCanDecide = role !== "EXPERIENCER" && writable === true, contextFailure = false, selectedProject = true } = {}) {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  await context.route("**/api/v1/**", async route => {
    const p = new URL(route.request().url()).pathname.replace("/api/v1", "");
    const method = route.request().method();
    requests.push({ path: p, project: route.request().headers()["x-vehicsim-project"] });
    const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization,content-type,x-vehicsim-project", "Access-Control-Allow-Methods": "GET,POST,DELETE,OPTIONS" };
    const reply = (body, status = 200) => route.fulfill({ status, contentType: "application/json", body: JSON.stringify(body), headers });
    if (method === "OPTIONS") return route.fulfill({ status: 204, headers });
    if (p === "/auth/login") return reply({ access_token: "scenario-fixture", token_type: "bearer", expires_in: 3600, user: actor(role) });
    if (p === "/auth/me") return reply(actor(role));
    if (p === "/vehicsim/reviewer/projects") return reply([{ id: 77, name: "Workspace fixture", workspace_name: "Fixture", can_decide: true }]);
    if (p === "/vehicsim/context") {
      if (contextFailure) return reply({ detail: "Context unavailable" }, 503);
      return reply({ project: { id: Number(route.request().headers()["x-vehicsim-project"]) || 1, name: "Fixture" }, workspace: role === "EXPERIENCER" ? null : { id: 1, name: "Fixture" }, vehicle: { id: 1, name: "Fixture" },
        system: { id: 1, baseline: null }, versions: [], families: families.map(({ id, code, name }) => ({ id, code, name })), parameters: [], reviewer_projects: [],
        reviewer_can_decide: reviewerCanDecide, project_writable: writable });
    }
    if (p === "/vehicsim/families" && method === "GET") return reply(families);
    if (p === "/vehicsim/regression") return reply({ items: [], kpis: { total: 0, passed: 0, failed: 0, running: 0 } });
    if (p === "/vehicsim/decisions") return reply({ decisions: [], baselines: [] });
    if (p === "/vehicsim/my/work") return reply({ tasks: [], reports: [] });
    if (p === "/vehicsim/analysis/runs") return reply({ total: 0, page: 1, page_size: 10, counts: {}, items: [], objective_groups: [], evaluation_version: "adr040-stored-aggregation/1" });
    if (p === "/vehicsim/analysis/v3/sources") return reply({ items: [], limit: 20, offset: 0 });
    if (p === "/vehicsim/analysis/v3/explorer/scenarios/42/runs") return reply({ project_id: 77, items: [], total: 0, limit: 20, offset: 0 });
    if (p === "/vehicsim/analysis/v3/explorer/scenarios") return reply({ project_id: 77, items: [], total: 0, limit: 20, offset: 0 });
    if (p === "/vehicsim/families/42" && method === "DELETE") {
      writes.push(p);
      return reply({ detail: "This scenario family has runs or related analysis, optimization or regression data and cannot be deleted" }, 409);
    }
    if (p === "/vehicsim/families/41" && method === "DELETE") {
      writes.push(p);
      deleteStarted();
      await new Promise(resolve => { unblockDelete = resolve; });
      families = families.filter(item => item.id !== 41);
      return route.fulfill({ status: 204, headers });
    }
    if (p === "/vehicsim/notifications") return reply({ items: [], unread_count: 0 });
    return reply([]);
  });
  const page = await context.newPage();
  const errors = [];
  page.on("pageerror", error => errors.push(error.message));
  page.setDefaultTimeout(15000);
  await page.goto(base + "/login");
  const resetLink = page.getByRole("link", { name: "Quên mật khẩu?", exact: true });
  // "Quên mật khẩu?" nằm dưới nút Đăng nhập như Facebook: nhận ra nhờ màu link (không gạch chân thường trực).
  const resetAppearance = await resetLink.evaluate(element => ({ decoration: getComputedStyle(element).textDecorationLine, text: element.textContent || "",
    colored: !!element.parentElement && getComputedStyle(element).color !== getComputedStyle(element.parentElement).color }));
  assert(resetAppearance.decoration.includes("underline") || /[←→↗›]/.test(resetAppearance.text) || resetAppearance.colored, "Liên kết khôi phục mật khẩu cần nhận ra được là link");
  await page.getByLabel("Email", { exact: true }).fill(actor(role).email);
  await page.getByLabel("Mật khẩu", { exact: true }).fill("Fixture-password-15");
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await page.waitForURL(url => url.pathname !== "/login");
  if (role === "EXPERIENCER" && selectedProject) await page.evaluate(() => localStorage.setItem("vehicsim_project", "1"));
  await page.goto(base + "/scenarios");
  if (role === "EXPERIENCER" && !selectedProject) await page.waitForURL(url => url.pathname === "/projects");
  else await page.locator("#family-41").waitFor();
  return { context, page, errors };
}

/** Mở hộp thoại chi tiết của một dòng họ kịch bản (nơi chứa Sửa / Xóa). */
async function openDetail(page, row) {
  await row.getByRole("button", { name: /^Xem chi tiết họ kịch bản/ }).click();
  const modal = page.getByRole("dialog");
  await modal.waitFor();
  return modal;
}

/**
 * Số nút ghi (Xóa, Sửa v…) trong hộp thoại chi tiết của họ 41; đóng hộp thoại trước khi trả về.
 * `expectWrite` chờ nút Xóa xuất hiện (context nạp xong) trước khi đếm.
 */
async function writeActions(page, expectWrite = false) {
  const row = page.locator("#family-41");
  if (await row.getByRole("button", { name: /^Xem chi tiết họ kịch bản/ }).count() === 0) return 0;
  const modal = await openDetail(page, row);
  if (expectWrite) await modal.getByRole("button", { name: "Xóa", exact: true }).waitFor();
  const count = await modal.getByRole("button", { name: /^(Xóa|Sửa v\d+)$/ }).count();
  await modal.getByRole("button", { name: "Đóng", exact: true }).last().click();
  await modal.waitFor({ state: "hidden" });
  return count;
}

try {
  const { context, page, errors } = await session("ENGINEER");
  const first = page.locator("#family-41");
  const blocked = page.locator("#family-42");
  assert.equal(await first.locator("img").count(), 0, "Tên do người dùng đặt phải hiển thị dưới dạng văn bản");
  assert.equal(await page.evaluate(() => window.__injected), undefined);
  // Sửa / Xóa nằm trong hộp thoại chi tiết họ kịch bản, không đặt ở từng dòng.
  assert.equal(await first.getByRole("button", { name: /^(Xóa|Sửa v)/ }).count(), 0);
  let modal = await openDetail(page, first);
  assert.equal(await modal.getByRole("button", { name: "Sửa v2" }).count(), 1);

  page.once("dialog", dialog => dialog.dismiss());
  await modal.getByRole("button", { name: "Xóa", exact: true }).click();
  assert.equal(writes.length, 0, "Hủy xác nhận không được gửi DELETE");
  assert.equal(await first.count(), 1);

  page.once("dialog", dialog => dialog.accept());
  modal = await openDetail(page, blocked);
  await modal.getByRole("button", { name: "Xóa", exact: true }).click();
  await page.getByText(/Không thể xóa họ kịch bản vì đã có lượt chạy/).waitFor();
  assert.equal(await blocked.count(), 1, "Họ phải được giữ khi backend trả 409");

  const started = new Promise(resolve => { deleteStarted = resolve; });
  page.once("dialog", dialog => dialog.accept());
  modal = await openDetail(page, first);
  await modal.getByRole("button", { name: "Xóa", exact: true }).click();
  await started;
  modal = await openDetail(page, blocked);
  assert.equal(await modal.getByRole("button", { name: "Xóa", exact: true }).isDisabled(), true, "Không gửi xóa hai lần khi đang chờ");
  assert.equal(await modal.getByRole("button", { name: "Sửa v2" }).isDisabled(), true);
  await modal.getByRole("button", { name: "Đóng", exact: true }).last().click();
  await modal.waitFor({ state: "hidden" });
  unblockDelete();
  await first.waitFor({ state: "detached" });
  await page.getByText(/Đã xóa họ kịch bản CP-41/).waitFor();
  assert.equal(writes.filter(p => p.endsWith("/41")).length, 1);
  assert.deepEqual(errors, [], "Không có lỗi JavaScript khi thao tác");
  const selectedContext = page.waitForResponse(response => response.url().includes("/vehicsim/context") && response.request().headers()["x-vehicsim-project"] === "77");
  await page.goto(base + "/projects/77");
  await page.waitForURL(url => url.pathname === "/");
  await selectedContext;
  assert(requests.some(r => r.path === "/vehicsim/context" && r.project === "77"), "Workspace project phải được chọn đúng context");
  assert(!requests.some(r => r.path === "/vehicsim/projects/77"), "Không gọi API project cá nhân cho project workspace");
  const familyRuns = page.waitForResponse(response => new URL(response.url()).pathname.endsWith("/vehicsim/analysis/v3/explorer/scenarios/42/runs"));
  await page.goto(base + "/analysis/failures?scenario_id=42");
  await page.getByRole("heading", { name: "Biến thể và lượt chạy", exact: true }).waitFor();
  await familyRuns;
  assert(requests.some(r => r.path === "/vehicsim/analysis/v3/explorer/scenarios/42/runs"), "Mở đúng họ từ scenario_id");
  await page.getByRole("link", { name: "← Các họ kịch bản", exact: true }).click();
  await page.getByRole("heading", { name: "Họ kịch bản", exact: true }).waitFor();
  assert.equal(new URL(page.url()).searchParams.has("scenario_id"), false);
  await context.close();

  // REVIEWER chỉ xem: không hiện thao tác ghi, cả khi mở đường dẫn tạo trực tiếp.
  families = [family(41, malicious)];
  const readonly = await session("REVIEWER");
  const readonlyModal = await openDetail(readonly.page, readonly.page.locator("#family-41"));
  assert.equal(await readonlyModal.getByRole("button", { name: "Xóa", exact: true }).count(), 0);
  assert.equal(await readonlyModal.getByRole("button", { name: "Sửa v2" }).count(), 0);
  await readonlyModal.getByRole("button", { name: "Đóng", exact: true }).last().click();
  assert.equal(await readonly.page.locator("#family-41").getByRole("link", { name: "Chạy", exact: true }).count(), 0);
  await readonly.page.goto(base + "/scenarios/new");
  await readonly.page.getByText(/chỉ có quyền xem kịch bản/).waitFor();
  assert.equal(await readonly.page.getByRole("textbox").count(), 0);
  await readonly.page.goto(base + "/scenarios?new=1");
  await readonly.page.getByText(/chỉ có quyền xem kịch bản/).waitFor();
  const nav = readonly.page.getByRole("navigation", { name: "Điều hướng VehicSim" });
  assert.equal(await nav.getByRole("link", { name: "Chỉnh tay tham số", exact: true }).count(), 0);
  await readonly.page.goto(base + "/aeb");
  await readonly.page.getByText("Quản lý phiên bản & Đối chiếu").waitFor();
  assert.equal(await readonly.page.getByRole("link", { name: "Bắt đầu", exact: true }).count(), 0);
  assert.equal(await readonly.page.getByRole("link", { name: "Chỉnh tay", exact: true }).count(), 0);
  await readonly.page.goto(base + "/aeb/candidates");
  await readonly.page.getByText(/Tất cả ứng viên/).waitFor();
  assert.equal(await readonly.page.getByRole("link", { name: /Tối ưu MOBO mới|Chỉnh tay tham số/ }).count(), 0);
  await readonly.page.goto(base + "/aeb/mobo");
  await readonly.page.getByText("Tối ưu tự động MOBO", { exact: true }).first().waitFor();
  assert.equal(await readonly.page.getByRole("link", { name: /Khởi tạo đợt mới/ }).count(), 0);
  await readonly.page.goto(base + "/aeb/manual");
  await readonly.page.getByText("Tài khoản của bạn chỉ có quyền xem, không thể chỉnh tay tham số.").waitFor();
  assert.equal(await readonly.page.getByText(/chỉ có quyền xem hoặc dữ liệu tham số/).count(), 0);
  await readonly.page.goto(base + "/aeb/mobo/new");
  await readonly.page.getByText("Tài khoản của bạn chỉ có quyền xem, không thể tạo đợt tối ưu.").waitFor();
  assert.equal(await readonly.page.getByRole("button", { name: /Bắt đầu tối ưu/ }).count(), 0);
  assert.deepEqual(readonly.errors, []);
  await readonly.context.close();

  // Quyền ghi và banner phụ thuộc trạng thái project, kể cả Admin và project cá nhân.
  for (const role of ["ADMIN", "ENGINEER", "EXPERIENCER", "REVIEWER"]) {
    const archived = await session(role, { writable: false });
    await archived.page.getByText("Project hoặc workspace đã lưu trữ. Bạn có thể xem lịch sử.").waitFor();
    assert.equal(await writeActions(archived.page), 0, `${role}: archived không được sửa / xóa`);
    assert.equal(await archived.page.locator("#family-41").getByRole("link", { name: "Chạy", exact: true }).count(), 0, `${role}: archived không được chạy`);
    await archived.context.close();
  }
  for (const role of ["ADMIN", "EXPERIENCER"]) {
    const active = await session(role);
    assert.equal(await writeActions(active.page, true), 2, `${role}: project đang hoạt động phải có Sửa và Xóa`);
    assert.equal(await active.page.getByText("Project hoặc workspace đã lưu trữ. Bạn có thể xem lịch sử.").count(), 0);
    await active.context.close();
  }
  const failedContext = await session("ADMIN", { contextFailure: true });
  await failedContext.page.getByText("Context unavailable").waitFor();
  assert.equal(await writeActions(failedContext.page), 0, "Lỗi context không được bật ghi");
  await failedContext.context.close();
  for (const role of ["ADMIN", "ENGINEER", "EXPERIENCER"]) {
    const missingState = await session(role, { writable: null, reviewerCanDecide: true });
    await missingState.page.getByText("Dự án:").waitFor();
    assert.equal(await writeActions(missingState.page), 0, `${role}: thiếu project_writable không được bật ghi dù reviewer_can_decide là true`);
    await missingState.context.close();
  }
  const noProject = await session("EXPERIENCER", { selectedProject: false });
  assert.equal(await writeActions(noProject.page), 0, "Chưa chọn project không được bật ghi");
  await noProject.context.close();
  console.log("PASS: cancel, 409, busy, success, readonly and text escaping");
} finally {
  await browser.close();
}
