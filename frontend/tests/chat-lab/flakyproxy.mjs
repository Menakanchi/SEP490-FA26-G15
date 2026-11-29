// Proxy TCP giả lập lỗi mạng cho bộ lab chat: node flakyproxy.mjs <cổng nghe> <cổng backend> <cổng điều khiển>
//   /drop     nuốt dữ liệu hai chiều nhưng giữ socket (mất mạng ngầm, nửa mở)
//   /pass     chuyển tiếp bình thường
//   /kill     đóng mọi socket đang giữ
//   /cutresp  yêu cầu POST kế tiếp được chuyển tới backend nhưng phản hồi bị cắt (client nhận lỗi mạng)
// Chỉ nghe trên 127.0.0.1.
import net from "node:net";
import http from "node:http";

const [listen, target, control] = process.argv.slice(2).map(Number);
if (![listen, target, control].every(Number.isInteger)) throw new Error("usage: flakyproxy.mjs <listen> <target> <control>");
const state = { mode: "pass", sockets: new Set(), cutResponseNext: false, log: [] };

net.createServer((client) => {
  const upstream = net.connect(target, "127.0.0.1");
  state.sockets.add(client); state.sockets.add(upstream);
  const connection = { post: false };
  client.on("data", (chunk) => {
    if (state.mode === "drop") return;
    if (state.cutResponseNext && /^POST /.test(chunk.toString("latin1", 0, 5))) { connection.post = true; state.cutResponseNext = false; }
    upstream.write(chunk);
  });
  upstream.on("data", (chunk) => {
    if (state.mode === "drop") return;
    if (connection.post) { client.destroy(); upstream.destroy(); state.log.push("response cut"); return; }
    client.write(chunk);
  });
  const end = () => { state.sockets.delete(client); state.sockets.delete(upstream); client.destroy(); upstream.destroy(); };
  client.on("close", end); upstream.on("close", end); client.on("error", () => {}); upstream.on("error", () => {});
}).listen(listen, "127.0.0.1");

http.createServer((req, res) => {
  const command = req.url.slice(1);
  if (command === "drop" || command === "pass") state.mode = command;
  else if (command === "cutresp") state.cutResponseNext = true;
  else if (command === "kill") { state.sockets.forEach((s) => s.destroy()); state.sockets.clear(); }
  res.end(JSON.stringify({ mode: state.mode, sockets: state.sockets.size, log: state.log }));
}).listen(control, "127.0.0.1");
