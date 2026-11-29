// Kịch bản API của bộ lab chat (nhiều backend, đổi quyền, thu hồi phiên, kênh ma, mất phản hồi). Chạy bằng: .\scripts\chat-lab.ps1 run
// Cần môi trường do scripts/chat-lab.ps1 dựng và seed. Dữ liệu chỉ nằm trong MySQL demo tạm.
import { A, B, PW, PROXY, CTL, admin, check, finish, got, list, login, openStream, post, sleep } from "./lab.mjs";

const tag = "L" + Date.now();
const ctl = async (command) => (await fetch(CTL + command)).text();
const auth = (token) => ({ Authorization: "Bearer " + token, "Content-Type": "application/json" });
// Mỗi lần đăng nhập thu hồi token cũ của cùng tài khoản (một phiên): mỗi người dùng đăng nhập có chủ ý, Manager/Admin chỉ một lần.
const mgr = await login(A, "chat-manager@example.invalid");
const adm = await login(A, "chat-admin@example.invalid");
const addMember = (workspace, userId) => fetch(`${A}/api/v1/vehicsim/workspaces/${workspace}/members`, { method: "POST", headers: auth(mgr), body: JSON.stringify({ user_id: userId, role: "ENGINEER" }) });
const removeMember = (workspace, userId) => fetch(`${A}/api/v1/vehicsim/workspaces/${workspace}/members/${userId}`, { method: "DELETE", headers: auth(mgr) });

// ---- S1: hai backend dùng chung DB (hub kênh nằm trong bộ nhớ từng tiến trình)
{
  const eng1 = await login(A, "chat-eng1@example.invalid");
  const onA = await openStream(A, eng1, 1), onB = await openStream(B, eng1, 1);
  await post(A, mgr, 1, tag + "-via-A"); await post(B, mgr, 1, tag + "-via-B"); await sleep(3000);
  check("S1.1", "kênh cùng backend nhận tin gửi qua backend đó", [true, true], [got(onA, tag + "-via-A"), got(onB, tag + "-via-B")]);
  check("S1.2", "kênh nhận tin gửi qua backend KHÁC", [true, true], [got(onB, tag + "-via-A"), got(onA, tag + "-via-B")]);
  const stored = (await list(B, eng1, 1)).messages.map((m) => m.message_text);
  check("S1.3", "DB giữ đủ tin của cả hai backend (tải bù lấy được)", true, stored.includes(tag + "-via-A") && stored.includes(tag + "-via-B"));
  onA.close(); onB.close();
}

// ---- S3: kênh ma sau khi đóng tab và khi đổi workspace liên tục (giới hạn 5 kênh/người)
{
  const eng1 = await login(A, "chat-eng1@example.invalid");
  const tabs = []; for (let i = 0; i < 5; i++) tabs.push(await openStream(A, eng1, 1));
  check("S3.1", "kênh thứ 6 khi đang mở 5 kênh bị giới hạn 429", 429, (await openStream(A, eng1, 1)).status);
  tabs.forEach((s) => s.close()); await sleep(300);
  const t0 = Date.now(); let status = 0;
  while (Date.now() - t0 < 60000) { const s = await openStream(A, eng1, 1); status = s.status; if (status === 200) { s.close(); break; } await sleep(2000); }
  check("S3.2", "đóng cả 5 tab (client) rồi mở lại: được nhận trong 10 s", true, status === 200 && Date.now() - t0 <= 10000);
  console.log(`     (chờ ${((Date.now() - t0) / 1000).toFixed(1)} s)`);
  await sleep(60000); // chờ mọi kênh ma bị dọn trước phép thử tiếp theo
  let ok = 0, prev = null;
  for (let i = 0; i < 12; i++) { const s = await openStream(A, eng1, i % 2 ? 1 : 2); if (prev) prev.close(); if (s.status === 200) { ok++; prev = s; } await sleep(200); }
  prev?.close();
  check("S3.3", "đổi workspace 12 lần liên tiếp (mỗi lần đóng kênh cũ): cả 12 lần được nhận", 12, ok);
  await sleep(60000);
}

// ---- S4: thu hồi phiên không đóng kênh SSE đang mở
{
  const eng2 = await login(A, "chat-eng2@example.invalid");
  const stream = await openStream(A, eng2, 1);
  await login(A, "chat-eng2@example.invalid");                       // đăng nhập lần nữa (cùng backend) -> token cũ bị thu hồi
  check("S4.0", "REST với token đã thu hồi bị 401", 401, (await list(A, eng2, 1, "limit=1")).status);
  await post(A, mgr, 1, tag + "-after-relogin"); await sleep(1500);
  check("S4.1", "kênh SSE mở bằng token đã thu hồi (đăng nhập lại cùng backend) bị đóng, không nhận tin", [true, false], [stream.closed, got(stream, tag + "-after-relogin")]);
  stream.close();
  const remote = await login(A, "chat-eng2@example.invalid");
  const remoteStream = await openStream(A, remote, 1);
  await login(B, "chat-eng2@example.invalid");                       // đăng nhập ở backend KHÁC: sự kiện thu hồi chỉ tới hub của backend đó
  await post(A, mgr, 1, tag + "-after-relogin-remote"); await sleep(1500);
  check("S4.1b", "kênh SSE bị thu hồi bởi đăng nhập ở backend khác cũng bị đóng, không nhận tin", [true, false], [remoteStream.closed, got(remoteStream, tag + "-after-relogin-remote")]);
  remoteStream.close();
  const eng2b = await login(A, "chat-eng2@example.invalid");
  const s2 = await openStream(A, eng2b, 1);
  await fetch(A + "/api/v1/auth/logout", { method: "POST", headers: { Authorization: "Bearer " + eng2b } });
  await post(A, mgr, 1, tag + "-after-logout"); await sleep(1500);
  check("S4.2", "sau khi đăng xuất kênh SSE bị đóng, không nhận tin", [true, false], [s2.closed, got(s2, tag + "-after-logout")]);
  s2.close();
  const eng6 = await login(A, "chat-eng6@example.invalid");
  const s3 = await openStream(A, eng6, 1);
  const change = await fetch(A + "/api/v1/auth/password/change", { method: "POST", headers: auth(eng6), body: JSON.stringify({ old_password: PW, new_password: PW + "x", oldPassword: PW, newPassword: PW + "x" }) });
  await post(A, mgr, 1, tag + "-after-pwchange"); await sleep(1500);
  check("S4.3", "sau khi đổi mật khẩu (token thu hồi) kênh SSE bị đóng, không nhận tin", [200, true, false], [change.status, s3.closed, got(s3, tag + "-after-pwchange")]);
  s3.close();
}

// ---- S5: bớt thành viên (cùng backend và backend khác)
{
  console.log("     thêm eng3 vào WS1:", (await addMember(1, 6)).status);
  let eng3 = await login(A, "chat-eng3@example.invalid");
  const same = await openStream(A, eng3, 1);
  await removeMember(1, 6); await sleep(1500); await post(A, mgr, 1, tag + "-removed-A"); await sleep(1000);
  check("S5.1", "bớt thành viên: kênh cùng backend bị đóng và không nhận tin sau đó", [true, false], [same.closed, got(same, tag + "-removed-A")]);
  await addMember(1, 6); eng3 = await login(A, "chat-eng3@example.invalid");
  const other = await openStream(B, eng3, 1);
  await removeMember(1, 6); await sleep(1500); await post(B, mgr, 1, tag + "-removed-B"); await sleep(1500);
  check("S5.2", "bớt thành viên xử lý ở backend A: kênh ở backend B cũng bị đóng, không nhận tin", [true, false], [other.closed, got(other, tag + "-removed-B")]);
  other.close();
}

// ---- S6: Admin khoá tài khoản
{
  const eng4 = await login(A, "chat-eng4@example.invalid");
  const onA = await openStream(A, eng4, 1), onB = await openStream(B, eng4, 1);
  const lock = await admin(B, adm, "PUT", "/users/7", { email: "chat-eng4@example.invalid", last_name: "Demo", first_name: "eng4", role: "ENGINEER", is_active: false });
  await sleep(1500); await post(A, mgr, 1, tag + "-locked-A"); await post(B, mgr, 1, tag + "-locked-B"); await sleep(1500);
  check("S6.1", "khoá tài khoản (xử lý trên B): kênh trên B đóng, không nhận tin", [200, true, false], [lock.status, onB.closed, got(onB, tag + "-locked-B")]);
  check("S6.2", "khoá tài khoản: kênh trên backend A cũng đóng, không nhận tin", [true, false], [onA.closed, got(onA, tag + "-locked-A")]);
  onA.close(); onB.close();
}

// ---- S7: quyền đọc/ghi và lưu trữ workspace
{
  const eng2 = await login(A, "chat-eng2@example.invalid");
  const outsider = await login(A, "chat-outsider@example.invalid");
  check("S7.1", "người ngoài workspace không mở được kênh", 403, (await openStream(A, outsider, 1)).status);
  const stream = await openStream(A, eng2, 1);
  await admin(A, adm, "POST", "/workspaces/1/archive");
  const sent = await post(A, mgr, 1, tag + "-archived");
  check("S7.2", "workspace lưu trữ: gửi tin bị từ chối, đọc vẫn được, kênh đang mở chỉ đọc", [400, 200, true], [sent.status, (await list(A, eng2, 1)).status, !stream.closed]);
  await admin(A, adm, "POST", "/workspaces/1/restore"); stream.close();
}

// ---- S9: mất phản hồi POST rồi gửi lại (mã chống gửi trùng, TD-73)
{
  const text = tag + "-resend", cid = "lab-" + tag;
  await ctl("cutresp");
  let clientError = null; try { await post(PROXY, mgr, 1, text, cid); } catch (e) { clientError = String(e.cause?.code || e.message); }
  await sleep(500); const again = await post(A, mgr, 1, text, cid); // người dùng bấm Gửi lại (ô nhập giữ nội dung và mã khi lỗi)
  const copies = (await list(A, mgr, 1)).messages.filter((m) => m.message_text === text).length;
  check("S9", "mất phản hồi POST rồi gửi lại cùng mã: chỉ có đúng 1 tin, lần gửi lại nhận lại tin đã lưu", [true, 1, 201], [clientError !== null, copies, again.status]);
  const other = await post(A, mgr, 1, text + "-khac", cid);
  check("S9b", "cùng mã nhưng khác nội dung bị từ chối, không tạo tin", [400, 0], [other.status, (await list(A, mgr, 1)).messages.filter((m) => m.message_text === text + "-khac").length]);
}

// ---- S10: nhiều người gửi đồng thời qua hai backend; thăm dò bằng con trỏ after=<id lớn nhất đã thấy> có bỏ sót tin nào không (TD-74)
{
  const eng2 = await login(A, "chat-eng2@example.invalid");
  const sent = [];
  const seen = new Set();
  let sending = true;
  let cursor = (await list(A, eng2, 1, "limit=1")).messages.at(-1)?.id ?? 0;
  const poller = (async () => {
    while (sending) {
      const page = await list(A, eng2, 1, `limit=200&after=${cursor}`);
      for (const m of page.messages) { seen.add(m.id); cursor = Math.max(cursor, m.id); }
      await sleep(5);
    }
  })();
  for (let wave = 0; wave < 5; wave++) {
    const batch = await Promise.all(Array.from({ length: 12 }, (_, i) => post(i % 2 ? A : B, mgr, 1, `${tag}-race-${wave}-${i}`)));
    batch.forEach((r) => { if (r.status === 201) sent.push(JSON.parse(r.body).id); });
  }
  sending = false;
  await poller;
  (await list(A, eng2, 1, `limit=200&after=${cursor}`)).messages.forEach((m) => seen.add(m.id));
  check("S10", "60 tin gửi đồng thời (hai backend): thăm dò bằng con trỏ after thấy đủ, không bỏ sót tin nào", [60, 0], [sent.length, sent.filter((id) => !seen.has(id)).length]);
}

finish();
