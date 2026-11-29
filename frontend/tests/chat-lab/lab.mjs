// Tiện ích dùng chung cho bộ lab chat (xem scripts/chat-lab.ps1). Chỉ chạy với backend demo trên loopback.
export const PW = "Chat-demo-only-2026!";
export const A = process.env.VSOS_CHAT_LAB_A ?? "http://127.0.0.1:8201";
export const B = process.env.VSOS_CHAT_LAB_B ?? "http://127.0.0.1:8202";
export const PROXY = process.env.VSOS_CHAT_LAB_PROXY ?? "http://127.0.0.1:8301";
export const CTL = process.env.VSOS_CHAT_LAB_CTL ?? "http://127.0.0.1:8399/";

for (const url of [A, B, PROXY, CTL]) {
  if (!/^http:\/\/127\.0\.0\.1:\d+\/?$/.test(url)) throw new Error("Bộ lab chat chỉ chạy với địa chỉ loopback: " + url);
}

export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const headers = (token, extra = {}) => ({ Authorization: "Bearer " + token, ...extra });

export async function login(base, email) {
  const r = await fetch(base + "/api/v1/auth/login", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password: PW }) });
  if (r.status !== 200) throw new Error(`login ${email} -> ${r.status} ${(await r.text()).slice(0, 120)}`);
  return (await r.json()).access_token;
}

export async function post(base, token, workspace, text, clientMessageId) {
  const r = await fetch(`${base}/api/v1/vehicsim/workspaces/${workspace}/messages`, {
    method: "POST", headers: headers(token, { "Content-Type": "application/json" }),
    body: JSON.stringify(clientMessageId ? { message: text, client_message_id: clientMessageId } : { message: text }),
  });
  return { status: r.status, body: await r.text() };
}

export async function list(base, token, workspace, query = "limit=200") {
  const r = await fetch(`${base}/api/v1/vehicsim/workspaces/${workspace}/messages?${query}`, { headers: headers(token) });
  const body = await r.text();
  let json = null;
  try { json = JSON.parse(body); } catch { /* không phải JSON */ }
  return { status: r.status, messages: Array.isArray(json) ? json : [], body };
}

/** Mở kênh SSE như frontend (cùng header Accept); `events` gom lại, `closed` = server đóng hoặc đứt. */
export async function openStream(base, token, workspace) {
  const ctrl = new AbortController();
  const s = { status: 0, events: [], closed: false, error: null, close: () => ctrl.abort() };
  const res = await fetch(`${base}/api/v1/vehicsim/workspaces/${workspace}/messages/stream`, {
    headers: headers(token, { Accept: "text/event-stream, application/json" }), signal: ctrl.signal,
  });
  s.status = res.status;
  if (!res.ok) { s.body = await res.text(); s.closed = true; return s; }
  (async () => {
    const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
    let buffer = "";
    try {
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        buffer += value.replace(/\r\n?/g, "\n");
        let end;
        while ((end = buffer.indexOf("\n\n")) >= 0) {
          const frame = buffer.slice(0, end);
          buffer = buffer.slice(end + 2);
          s.events.push({ event: (frame.match(/^event:\s*(.*)$/m) || [])[1] ?? "comment", data: (frame.match(/^data:\s*(.*)$/m) || [])[1] ?? "" });
        }
      }
    } catch (e) { s.error = String(e.message || e); }
    s.closed = true;
  })();
  await sleep(300);
  return s;
}

export const got = (stream, text) => stream.events.some((e) => e.event === "message" && e.data.includes(text));

export async function admin(base, token, method, path, body) {
  const r = await fetch(base + "/api/v1/vehicsim/admin" + path, { method, headers: headers(token, { "Content-Type": "application/json" }), body: body ? JSON.stringify(body) : undefined });
  return { status: r.status, body: (await r.text()).slice(0, 200) };
}

/**
 * Ghi kết quả kiểm: `desired` là hành vi đúng mong muốn, `actual` là hành vi đo được.
 * PASS khi khớp; GAP = khoảng trống đã biết (xem nợ kỹ thuật TD-70…TD-75 và TD-55). Chạy với LAB_STRICT=1 thì GAP làm lỗi thoát.
 */
export const results = [];
export function check(id, description, desired, actual) {
  const pass = JSON.stringify(desired) === JSON.stringify(actual);
  results.push({ id, description, desired, actual, pass });
  console.log(`${pass ? "PASS" : "GAP "} ${id.padEnd(5)} ${description} | mong muốn=${JSON.stringify(desired)} đo được=${JSON.stringify(actual)}`);
}
export function finish() {
  const gaps = results.filter((r) => !r.pass);
  console.log(`\nTổng: ${results.length - gaps.length} PASS, ${gaps.length} GAP`);
  if (gaps.length && process.env.LAB_STRICT === "1") process.exit(1);
}
