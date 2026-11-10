'use strict';
// A pretend laptop for the Android interop test: speaks the real laptop transfer engine over stdin/stdout lines.
//   "T <json>"   a text message on the files lane      "B <base64>"  a binary crate
// It prints "R <sha256> <bytes>" for each file it receives and "S <state>" when one of ITS files finishes.
const path = require('path'), crypto = require('crypto'), readline = require('readline');
const UltraTransfer = require(path.resolve(process.argv[2], 'renderer', 'transfer.js'));
let parts = [], len = 0;
const tx = UltraTransfer.create({
  prefix: 'L',
  send: (d) => { process.stdout.write(typeof d === 'string' ? 'T ' + d + '\n' : 'B ' + Buffer.from(d.buffer, d.byteOffset, d.byteLength).toString('base64') + '\n'); return Promise.resolve(); },
  api: {
    offer: async (name) => { parts = []; len = 0; return { ok: true, name }; },
    chunk: (b) => { parts.push(Buffer.from(b)); len += b.byteLength; },
    end: async () => { const h = crypto.createHash('sha256'); parts.forEach((p) => h.update(p)); process.stdout.write('R ' + h.digest('hex') + ' ' + len + '\n'); return { ok: true, path: 'memory' }; },
    abort: () => {}
  },
  confirmLarge: () => true,
  onChange: (list) => { const e = list[0]; if (e && e.dir === 'out' && ['done', 'failed', 'rejected', 'cancelled'].includes(e.state)) process.stdout.write('S ' + e.state + '\n'); }
});
const rl = readline.createInterface({ input: process.stdin });
rl.on('line', (line) => {
  if (line.startsWith('T ')) tx.onMessage(line.slice(2));
  else if (line.startsWith('B ')) { const b = Buffer.from(line.slice(2), 'base64'); tx.onMessage(new Uint8Array(b)); }
  else if (line.startsWith('SEND ')) {
    const n = parseInt(line.slice(5), 10); const data = Buffer.alloc(n); for (let i = 0; i < n; i++) data[i] = (i * 31) % 251;
    tx.sendFiles([{ name: 'from-laptop.bin', size: n, slice: (a, b) => ({ arrayBuffer: async () => data.buffer.slice(data.byteOffset + a, data.byteOffset + b) }) }]);
  }
});
