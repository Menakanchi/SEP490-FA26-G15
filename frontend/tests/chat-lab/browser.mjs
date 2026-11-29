// Kịch bản trình duyệt thật của bộ lab chat: panel chat khi đứt ngầm, đổi workspace liên tục, bị bớt khỏi workspace.
// Cần frontend dev ở http://127.0.0.1:3000 (scripts/chat-lab.ps1 tự bật nếu cổng trống) trỏ API sang backend demo.
import { chromium } from "playwright";
import { browserOptions } from "../admin-test-utils.mjs";
import { A, PROXY, CTL, check, finish, list, login, post, sleep } from "./lab.mjs";

const FRONTEND = "http://127.0.0.1:3000";
const ctl = async (command) => (await fetch(CTL + command)).text();
const mgr = await login(A, "chat-manager@example.invalid");
const eng5 = await login(A, "chat-eng5@example.invalid");   // ENGINEER thuộc cả WS1 và WS2
const tag = "B" + Date.now();
const only = process.env.LAB_ONLY;   // vd. LAB_ONLY=B4 chạy riêng một kịch bản
const wants = (id) => !only || only === id;
const browser = await chromium.launch(browserOptions());

async function openPanel(api) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: "vi-VN" });
  await context.addInitScript(({ api: base, token }) => {
    localStorage.setItem("vehicsim_access_token", token);
    const original = window.fetch.bind(window);
    window.fetch = (input, init) => {
      if (typeof input === "string" && input.includes("/api/v1/")) input = base + input.slice(input.indexOf("/api/v1/"));
      return original(input, init);
    };
  }, { api, token: eng5 });
  const page = await context.newPage();
  await page.goto(FRONTEND + "/workspace", { waitUntil: "domcontentloaded" });
  await page.getByRole("button", { name: /Trao đổi workspace/ }).waitFor({ timeout: 60000 });
  await page.getByRole("button", { name: /Trao đổi workspace/ }).click();
  await page.getByLabel("Chọn workspace").selectOption("1");
  return { context, page };
}
const label = async (page) => ((await page.locator('[aria-label^="Kênh chat:"]').first().getAttribute("aria-label").catch(() => "?")) ?? "?").replace("Kênh chat: ", "");
async function waitLabel(page, want, ms) {
  const start = Date.now();
  while (Date.now() - start < ms) { if ((await label(page)) === want) return (Date.now() - start) / 1000; await sleep(500); }
  return null;
}
async function timeUntilNot(page, state, ms) {
  const start = Date.now();
  while (Date.now() - start < ms) { if ((await label(page)) !== state) return (Date.now() - start) / 1000; await sleep(1000); }
  return null;
}

try {
  // B1: gửi khi không có mạng (yêu cầu mới thất bại), nội dung được giữ lại để gửi lại
  if (wants("B1")) {
    const { context, page } = await openPanel(A);
    await waitLabel(page, "Trực tiếp", 20000);
    await context.setOffline(true);
    await page.getByLabel("Nội dung tin nhắn").fill(tag + "-typed-offline");
    await page.getByRole("button", { name: "Gửi", exact: true }).click(); await sleep(1500);
    const shown = (await page.getByRole("alert").count()) > 0, kept = (await page.getByLabel("Nội dung tin nhắn").inputValue()) === tag + "-typed-offline";
    await context.setOffline(false);
    await page.getByRole("button", { name: "Gửi", exact: true }).click(); await sleep(1500);
    const copies = (await list(A, mgr, 1)).messages.filter((m) => m.message_text === tag + "-typed-offline").length;
    check("B1", "gửi khi offline: báo lỗi, giữ nội dung; gửi lại sau khi có mạng ra đúng 1 tin", [true, true, 1], [shown, kept, copies]);
    await context.close();
  }
  // B2: mất mạng ngầm (socket không đóng) qua proxy; sau đó mạng đứt hẳn rồi nối lại
  if (wants("B2")) {
    const { context, page } = await openPanel(PROXY);
    await waitLabel(page, "Trực tiếp", 20000);
    await ctl("drop");
    await post(A, mgr, 1, tag + "-during-silent");
    const detected = await timeUntilNot(page, "Trực tiếp", 90000);
    check("B2.1", "mất mạng ngầm: giao diện thôi báo 'Trực tiếp' trong 45 s (đồng hồ canh 35 s)", true, detected !== null && detected <= 45);
    console.log(`     (phát hiện sau ${detected === null ? ">90" : detected.toFixed(1)} s)`);
    await ctl("pass"); await ctl("kill");
    // Nhãn vẫn là 'Trực tiếp' (chưa bao giờ rời) nên chỉ có thể đo qua việc tin gửi lúc đứt xuất hiện nhờ tải bù khi nối lại.
    const missed = await page.getByText(tag + "-during-silent").waitFor({ timeout: 20000 }).then(() => true).catch(() => false);
    check("B2.2", "sau khi socket đứt hẳn: nối lại và tải bù tin bị lỡ trong 20 s", true, missed);
    await context.close();
  }
  // B3: đổi workspace liên tục trong popup
  if (wants("B3")) {
    await sleep(60000); // chờ kênh ma của phép thử trước được dọn
    const { context, page } = await openPanel(A);
    await waitLabel(page, "Trực tiếp", 20000);
    const select = page.getByLabel("Chọn workspace");
    for (let i = 0; i < 10; i++) { await select.selectOption(i % 2 ? "1" : "2"); await sleep(250); }
    const live = await waitLabel(page, "Trực tiếp", 90000);
    check("B3", "đổi workspace 10 lần (250 ms/lần) rồi dừng: kênh trực tiếp trở lại trong 15 s", true, live !== null && live <= 15);
    console.log(`     (trở lại sau ${live === null ? ">90" : live.toFixed(1)} s)`);
    await context.close();
  }
  // B4: Manager bớt người dùng khi họ đang mở chat
  if (wants("B4")) {
    await sleep(60000);
    await post(A, mgr, 1, tag + "-history-before-removal");
    const { context, page } = await openPanel(A);
    await waitLabel(page, "Trực tiếp", 20000);
    await page.getByText(tag + "-history-before-removal").waitFor({ timeout: 10000 });
    const removed = await fetch(`${A}/api/v1/vehicsim/workspaces/1/members/8`, { method: "DELETE", headers: { Authorization: "Bearer " + mgr } });
    const start = Date.now();
    const notice = page.getByText("Bạn không còn thuộc workspace này");
    const shown = await notice.waitFor({ timeout: 30000 }).then(() => (Date.now() - start) / 1000).catch(() => null);
    check("B4.1", "bị bớt khỏi workspace: panel báo rõ 'không còn thuộc workspace' trong 15 s", [200, true], [removed.status, shown !== null && shown <= 15]);
    check("B4.2", "bị bớt khỏi workspace: lịch sử tin cũ và ô nhập bị gỡ khỏi màn hình",
      [0, 0], [await page.getByText(tag + "-history-before-removal").count(), await page.getByLabel("Nội dung tin nhắn").count()]);
    await page.getByRole("button", { name: "Chọn workspace khác" }).click();
    await page.getByRole("dialog").getByText("Chat lab WS2").first().waitFor({ timeout: 15000 }).catch(() => undefined);
    const moved = await waitLabel(page, "Trực tiếp", 20000);
    check("B4.3", "bấm 'Chọn workspace khác': chuyển sang workspace còn lại, hết thông báo", [true, 0], [moved !== null, await notice.count()]);
    await context.close();
  }
} finally {
  await browser.close();
}
finish();
