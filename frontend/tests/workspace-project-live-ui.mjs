/** Real browser and demo backend only; all API requests are redirected to the disposable loopback server. */
import assert from "node:assert/strict";
import { chromium } from "playwright";
import { browserOptions } from "./admin-test-utils.mjs";

const backend = new URL(process.env.VSOS_PROJECT_UI_BACKEND);
const { VSOS_PROJECT_UI_WORKSPACE: workspace, VSOS_PROJECT_UI_INDEX: index, VSOS_PROJECT_UI_WIDTH: width } = process.env;
assert.equal(backend.hostname, "127.0.0.1");
assert.equal(backend.protocol, "http:");
assert(Number(backend.port) > 0 && Number(backend.port) !== 8001);
for (const value of [workspace, index, width]) assert(/^\d+$/.test(value));
const frontend = "http://localhost:3000", password = "Engineer-demo-only-2026!";
const engineerEmail = `live-engineer-${index}@example.invalid`, projectName = `UI project ${index}`;
const browser = await chromium.launch(browserOptions());

async function contextFor(email) {
  const context = await browser.newContext({ viewport: { width: Number(width), height: 844 } });
  let closing = false;
  await context.route("**/*", async route => {
    try {
      const url = new URL(route.request().url());
      if (url.pathname.startsWith("/api/v1/") && ["localhost", "127.0.0.1"].includes(url.hostname))
        return await route.fulfill({ response: await route.fetch({ url: `${backend.origin}${url.pathname}${url.search}` }) });
      if (url.origin === frontend) return await route.continue();
      return await route.abort();
    } catch {
      if (!closing) {
        try { await route.abort("failed"); } catch { /* Request ended while aborting. */ }
      }
    }
  });
  const page = await context.newPage(), errors = [];
  page.on("pageerror", error => errors.push(error.message));
  page.on("dialog", dialog => dialog.accept());
  await page.goto(frontend + "/login");
  await page.locator("#login-email").fill(email);
  await page.locator("#login-password").fill(password);
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await page.waitForURL(url => !url.pathname.startsWith("/login"));
  return { page, errors, close: async () => { closing = true; await context.close(); } };
}

try {
  const admin = await contextFor("live-admin@example.invalid");
  await admin.page.goto(frontend + "/admin/users");
  await admin.page.getByRole("button", { name: "Thêm mới", exact: true }).click();
  const editor = admin.page.getByRole("dialog");
  await editor.getByLabel("Email *", { exact: true }).fill(engineerEmail);
  await editor.getByLabel("Họ *", { exact: true }).fill("Demo");
  await editor.getByLabel("Tên *", { exact: true }).fill(`User${index}`);
  await editor.getByLabel("Mật khẩu ban đầu *", { exact: true }).fill(password);
  await editor.getByLabel("Vai trò *", { exact: true }).selectOption("ENGINEER");
  await editor.getByRole("button", { name: "Tạo mới", exact: true }).click();
  await editor.getByRole("heading", { name: "Xác nhận tạo tài khoản" }).waitFor();
  const createdUser = admin.page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/v1/vehicsim/admin/users");
  await editor.getByRole("button", { name: "Xác nhận tạo" }).click();
  assert.equal((await createdUser).status(), 201);
  await editor.waitFor({ state: "hidden" });
  await admin.page.getByRole("button", { name: "Thêm mới", exact: true }).click();
  await editor.getByLabel("Email *", { exact: true }).fill(`live-created-admin-${index}@example.invalid`);
  await editor.getByLabel("Họ *", { exact: true }).fill("Demo");
  await editor.getByLabel("Tên *", { exact: true }).fill(`Admin${index}`);
  await editor.getByLabel("Mật khẩu ban đầu *", { exact: true }).fill(password);
  await editor.getByLabel("Vai trò *", { exact: true }).selectOption("ADMIN");
  await editor.getByRole("button", { name: "Tạo mới", exact: true }).click();
  const createdAdmin = admin.page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname === "/api/v1/vehicsim/admin/users");
  await editor.getByRole("button", { name: "Xác nhận tạo" }).click();
  assert.equal((await createdAdmin).status(), 201);
  await editor.waitFor({ state: "hidden" });
  assert.deepEqual(admin.errors, []);
  await admin.close();
  const newAdmin = await contextFor(`live-created-admin-${index}@example.invalid`);
  await newAdmin.page.goto(frontend + "/admin/users");
  await newAdmin.page.getByRole("heading", { name: "Danh sách tài khoản" }).waitFor();
  assert.deepEqual(newAdmin.errors, []);
  await newAdmin.close();

  const manager = await contextFor("live-manager@example.invalid");
  await manager.page.goto(`${frontend}/workspace/${workspace}`);
  await manager.page.getByRole("button", { name: "+ Thêm thành viên" }).click();
  await manager.page.getByLabel("Email của người dùng cần thêm").fill(engineerEmail);
  await manager.page.getByRole("button", { name: "Tìm", exact: true }).click();
  const candidate = manager.page.getByText(engineerEmail, { exact: true });
  await candidate.waitFor();
  const memberResponse = manager.page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname.endsWith(`/workspaces/${workspace}/members`));
  await candidate.locator("xpath=../..").getByRole("button", { name: "Thêm", exact: true }).click();
  assert.equal((await memberResponse).status(), 201);
  await manager.page.getByText(`Đã thêm Demo User${index} vào workspace với vai trò Kỹ sư.`, { exact: true }).waitFor();

  await manager.page.getByRole("button", { name: "+ Tạo project" }).click();
  await manager.page.getByLabel("Tên project", { exact: true }).fill(projectName);
  const projectResponse = manager.page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname.endsWith(`/workspaces/${workspace}/projects`));
  await manager.page.getByRole("button", { name: "Tạo project", exact: true }).click();
  const creation = await projectResponse;
  assert.equal(creation.status(), 201);
  const projectId = (await creation.json()).id;
  await manager.page.getByText(`Đã tạo project “${projectName}” trong workspace.`).waitFor();
  await manager.page.getByRole("button", { name: projectName, exact: true }).click();
  await manager.page.getByLabel("Tên project", { exact: true }).fill(projectName + " sửa");
  const updated = manager.page.waitForResponse(r => r.request().method() === "PATCH" && new URL(r.url()).pathname.endsWith(`/projects/${projectId}`));
  await manager.page.getByRole("button", { name: "Lưu thay đổi" }).click();
  assert.equal((await updated).status(), 200);
  await manager.page.getByText("Đã cập nhật project.").waitFor();
  assert(await manager.page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth));
  await manager.page.screenshot();

  await manager.page.goto(`${frontend}/workspace/${workspace}/tasks`);
  await manager.page.getByRole("tab", { name: "Giao task" }).click();
  await manager.page.getByLabel("Tên task *", { exact: true }).fill(`Task UI ${index}`);
  await manager.page.locator("label").filter({ has: manager.page.getByText("Người nhận", { exact: true }) })
    .locator("select").selectOption({ label: `Demo User${index} (Kỹ sư)` });
  await manager.page.locator("label").filter({ has: manager.page.getByText("Project", { exact: true }) })
    .locator("select").selectOption(String(projectId));
  const assigned = manager.page.waitForResponse(r => r.request().method() === "POST" && new URL(r.url()).pathname.endsWith(`/workspaces/${workspace}/tasks`));
  await manager.page.getByRole("button", { name: "Giao task", exact: true }).click();
  assert.equal((await assigned).status(), 201);
  assert.deepEqual(manager.errors, []);
  await manager.close();

  const engineer = await contextFor(engineerEmail);
  await engineer.page.goto(`${frontend}/workspace/${workspace}`);
  await engineer.page.getByText(projectName + " sửa", { exact: true }).filter({ visible: true }).first().waitFor();
  assert.equal(await engineer.page.getByRole("button", { name: "+ Tạo project" }).count(), 0);
  assert.equal(await engineer.page.getByRole("button", { name: projectName + " sửa" }).count(), 0);
  await engineer.page.goto(frontend + "/projects/new");
  await engineer.page.getByText("Không có quyền tạo project", { exact: true }).waitFor();
  const denied = await engineer.page.evaluate(async ({ workspace, projectId }) => {
    const token = localStorage.getItem("vehicsim_access_token");
    const headers = { Authorization: `Bearer ${token}`, "Content-Type": "application/json" };
    const create = await fetch("http://localhost:8001/api/v1/vehicsim/projects", { method: "POST", headers, body: JSON.stringify({ name: "Denied", workspace_id: Number(workspace) }) });
    const edit = await fetch(`http://localhost:8001/api/v1/vehicsim/workspaces/${workspace}/projects/${projectId}`, { method: "PATCH", headers, body: JSON.stringify({ name: "Denied" }) });
    return [create.status, edit.status];
  }, { workspace, projectId });
  assert.deepEqual(denied, [403, 403]);
  assert.deepEqual(engineer.errors, []);
  await engineer.close();
  console.log(`PASS ${width}px: admin creates engineer and admin accounts; manager adds, creates, edits, assigns; engineer denied`);
} finally { await browser.close(); }
