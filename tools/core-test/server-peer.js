'use strict';
// A pretend laptop for the Android handshake test: the REAL laptop server with one trusted phone (dev1 / secret1).
// Prints "PORT <n>". Reads lines on stdin: "OPEN" = start adding a new device. Ends when stdin closes.
const path = require('path'), readline = require('readline');
const { start } = require(path.resolve(process.argv[2], 'server.js'));
const WebSocket = require(path.resolve(process.argv[2], 'node_modules', 'ws'));
(async () => {
  const s = await start({ port: 0, trust: { lookup: (id) => (id === 'dev1' ? 'secret1' : null), name: () => 'Test phone' }, info: () => ({ name: 'Test laptop', hid: 'aaaaaaaaaaaaaaaa' }) });
  const host = new WebSocket('ws://127.0.0.1:' + s.port + '/ws');
  host.on('open', () => { host.send(JSON.stringify({ type: 'hello', role: 'host', hostKey: s.hostKey })); setTimeout(() => console.log('PORT ' + s.port), 300); });
  const rl = readline.createInterface({ input: process.stdin });
  rl.on('line', (l) => { if (l === 'OPEN') { s.newPairing(); console.log('OPENED'); } });
  rl.on('close', () => { s.close().finally(() => process.exit(0)); });
})();
