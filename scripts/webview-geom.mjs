import { connect } from "node:net";
import { createHash } from "node:crypto";
const port = Number(process.argv[2] ?? 9333);
const list = await fetch(`http://127.0.0.1:${port}/json`).then(r=>r.json());
const page = list.find(t=>t.type==="page");
const u = new URL(page.webSocketDebuggerUrl);
const key = createHash("sha1").update(String(Math.random())).digest("base64");
const sock = connect(Number(u.port), u.hostname);
let buf = Buffer.alloc(0), done = false;
const expr = `(() => {
  const stage = document.querySelector('.circle-stage') || document.querySelector('#stage') || document.body;
  const grid = document.querySelector('.circle-grid') || document.querySelector('#tileGrid') || document.body;
  const tiles = Array.from(document.querySelectorAll('.circle-tile')).map(t => {
    const r = t.getBoundingClientRect();
    const v = t.querySelector('video');
    const vr = v ? v.getBoundingClientRect() : null;
    return { id: t.dataset.id, x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height),
      video: v ? {w: Math.round(vr.width), h: Math.round(vr.height), size: v.videoWidth+'x'+v.videoHeight, paused: v.paused, readyState: v.readyState, currentTime: Math.round(v.currentTime*10)/10} : null };
  });
  const gr = grid.getBoundingClientRect();
  return JSON.stringify({ viewport: {w: innerWidth, h: innerHeight}, scrollY: scrollY,
    grid: {x:Math.round(gr.x), y:Math.round(gr.y), w:Math.round(gr.width), h:Math.round(gr.height), scrollH: grid.scrollHeight, clientH: grid.clientHeight, overflow: getComputedStyle(grid).overflow, display: getComputedStyle(grid).display, cols: getComputedStyle(grid).gridTemplateColumns},
    tiles }, null, 1);
})()`;
sock.on("connect", () => sock.write(`GET ${u.pathname}${u.search} HTTP/1.1\r\nHost: ${u.host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: ${key}\r\nSec-WebSocket-Version: 13\r\n\r\n`));
sock.on("data", chunk => {
  buf = Buffer.concat([buf, chunk]);
  if (!done) {
    const i = buf.indexOf("\r\n\r\n");
    if (i === -1) return;
    done = true;
    buf = buf.subarray(i+4);
    const payload = Buffer.from(JSON.stringify({id:1,method:"Runtime.evaluate",params:{expression:expr,returnByValue:true}}));
    const mask = Buffer.from([9,8,7,6]); const m = Buffer.from(payload);
    for (let j=0;j<m.length;j++) m[j]^=mask[j%4];
    let h; const len=m.length;
    if (len<126){h=Buffer.alloc(2);h[1]=0x80|len;} else {h=Buffer.alloc(4);h[1]=0x80|126;h.writeUInt16BE(len,2);}
    h[0]=0x81; sock.write(Buffer.concat([h,mask,m]));
  }
  while (buf.length>=2) {
    const b1=buf[1]; let off=2,len=b1&0x7f;
    if(len===126){if(buf.length<4)return;len=buf.readUInt16BE(2);off=4;}
    else if(len===127){if(buf.length<10)return;len=Number(buf.readBigUInt64BE(2));off=10;}
    if(buf.length<off+len)return;
    const p=buf.subarray(off,off+len); buf=buf.subarray(off+len);
    try{const m=JSON.parse(p.toString()); if(m.id===1){console.log(m.result?.result?.value ?? JSON.stringify(m)); sock.end(); process.exit(0);}}catch{}
  }
});
sock.on("error", e=>{console.error(e.message);process.exit(1);});
setTimeout(()=>{console.error("timeout");process.exit(1);},15000);
