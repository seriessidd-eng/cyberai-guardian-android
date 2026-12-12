// Read the live state of the Circle Room page inside the Android WebView via
// the WebView devtools socket forwarded over adb (no npm dependencies).
import { connect } from "node:net";
import { createHash } from "node:crypto";

const port = Number(process.argv[2] ?? 9333);

const list = await fetch(`http://127.0.0.1:${port}/json`).then((r) => r.json());
const page = list.find((t) => t.type === "page");
if (!page) { console.error("no page target"); process.exit(1); }

const u = new URL(page.webSocketDebuggerUrl);
const key = createHash("sha1").update(Math.random().toString()).digest("base64");

const sock = connect(Number(u.port), u.hostname);
const frames = [];
let buf = Buffer.alloc(0);
let handshakeDone = false;
const pending = new Map();
let nextId = 0;

sock.on("data", (chunk) => {
  buf = Buffer.concat([buf, chunk]);
  if (!handshakeDone) {
    const idx = buf.indexOf("\r\n\r\n");
    if (idx === -1) return;
    handshakeDone = true;
    buf = buf.subarray(idx + 4);
    // client -> server masked frame
    const payload = Buffer.from(JSON.stringify({ id: ++nextId, method: "Runtime.evaluate", params: {
      expression: `(() => {
        const s = window.__circle ? {joined: window.__circle.joined, participants: window.__circle.participants, tracks: window.__circle.tracks, status: window.__circle.status} : null;
        const tiles = Array.from(document.querySelectorAll('.circle-tile')).map(t => ({
          id: t.dataset.id,
          label: (t.querySelector('.circle-name')||{}).textContent || '',
          badge: (t.querySelector('.circle-badge')||{}).textContent || '',
          hasVideo: !!t.querySelector('video'),
          videoSize: (() => { const v=t.querySelector('video'); return v ? v.videoWidth+'x'+v.videoHeight : null; })(),
          videoPaused: (() => { const v=t.querySelector('video'); return v ? v.paused : null; })(),
        }));
        const logLines = Array.from(document.querySelectorAll('#log div, .log-line')).map(n=>n.textContent.trim()).filter(Boolean).slice(-12);
        return JSON.stringify({ summary: s, tiles, logLines, status: (document.querySelector('#status')||{}).textContent || '' });
      })()`,
      returnByValue: true, awaitPromise: true } }));
    const mask = Buffer.from([1,2,3,4]);
    const masked = Buffer.from(payload);
    for (let i = 0; i < masked.length; i++) masked[i] ^= mask[i % 4];
    const len = masked.length;
    let header;
    if (len < 126) { header = Buffer.alloc(2); header[1] = 0x80 | len; }
    else if (len < 65536) { header = Buffer.alloc(4); header[1] = 0x80 | 126; header.writeUInt16BE(len, 2); }
    else { header = Buffer.alloc(10); header[1] = 0x80 | 127; header.writeBigUInt64BE(BigInt(len), 2); }
    header[0] = 0x81;
    sock.write(Buffer.concat([header, mask, masked]));
  }
  while (buf.length >= 2) {
    const b0 = buf[0], b1 = buf[1];
    let off = 2, len = b1 & 0x7f;
    if (len === 126) { if (buf.length < 4) return; len = buf.readUInt16BE(2); off = 4; }
    else if (len === 127) { if (buf.length < 10) return; len = Number(buf.readBigUInt64BE(2)); off = 10; }
    if (buf.length < off + len) return;
    const payload = buf.subarray(off, off + len);
    buf = buf.subarray(off + len);
    try {
      const msg = JSON.parse(payload.toString());
      if (msg.id === nextId) { console.log(msg.result?.result?.value ?? JSON.stringify(msg)); sock.end(); process.exit(0); }
    } catch {}
  }
});

sock.on("connect", () => {
  sock.write(
    `GET ${u.pathname}${u.search} HTTP/1.1\r\n` +
    `Host: ${u.host}\r\n` +
    "Upgrade: websocket\r\nConnection: Upgrade\r\n" +
    `Sec-WebSocket-Key: ${key}\r\nSec-WebSocket-Version: 13\r\n\r\n`
  );
});
sock.on("error", (e) => { console.error("socket error", e.message); process.exit(1); });
setTimeout(() => { console.error("timeout"); process.exit(1); }, 15000);
