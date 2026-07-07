// Kids Aquarium — server
// REST API + WebSocket broadcast + static aquarium UI (see ../SPEC.md sections 3 & 4).

import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { randomUUID } from 'node:crypto';
import fs from 'node:fs';
import fsp from 'node:fs/promises';

import express from 'express';
import { WebSocketServer, WebSocket } from 'ws';
import QRCode from 'qrcode';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const PORT = Number(process.env.PORT) || 4000;
const SERVER_NAME = process.env.AQUARIUM_NAME || 'Kids Aquarium';
const DATA_DIR = path.join(__dirname, 'data');
const INDEX_FILE = path.join(DATA_DIR, 'animals.json');
const PUBLIC_DIR = path.join(__dirname, 'public');

const ANIMAL_TYPES = ['fish', 'dolphin', 'starfish', 'octopus'];
const PNG_MAGIC = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

// ---------------------------------------------------------------------------
// Persistence: PNGs + JSON index in server/data/
// ---------------------------------------------------------------------------

fs.mkdirSync(DATA_DIR, { recursive: true });

/** @type {Array<{id:string,type:string,name:string,createdAt:string}>} */
let animals = [];

function loadIndex() {
  try {
    const raw = fs.readFileSync(INDEX_FILE, 'utf8');
    const parsed = JSON.parse(raw);
    if (Array.isArray(parsed)) {
      // Keep only entries whose PNG still exists on disk.
      animals = parsed.filter(
        (a) => a && typeof a.id === 'string' && fs.existsSync(imagePath(a.id))
      );
    }
  } catch {
    animals = [];
  }
  // Remove orphan PNGs (e.g. leftovers of failed/rolled-back writes) so no
  // ghost images survive on disk.
  const known = new Set(animals.map((a) => a.id));
  for (const f of fs.readdirSync(DATA_DIR)) {
    if (f.endsWith('.png') && !known.has(f.slice(0, -4))) {
      try { fs.unlinkSync(path.join(DATA_DIR, f)); } catch { /* ignore */ }
    }
    if (f.endsWith('.tmp')) {
      try { fs.unlinkSync(path.join(DATA_DIR, f)); } catch { /* ignore */ }
    }
  }
}

let saveSeq = 0;
async function saveIndex() {
  // unique tmp name per write: concurrent saves must not rename each other away
  const tmp = `${INDEX_FILE}.${process.pid}.${saveSeq++}.tmp`;
  await fsp.writeFile(tmp, JSON.stringify(animals, null, 2));
  await fsp.rename(tmp, INDEX_FILE);
}

function imagePath(id) {
  // ids are server-generated UUIDs; sanitize anyway so a crafted id can't escape data/
  return path.join(DATA_DIR, id.replace(/[^a-zA-Z0-9-]/g, '') + '.png');
}

loadIndex();

// ---------------------------------------------------------------------------
// Express app
// ---------------------------------------------------------------------------

const app = express();
app.disable('x-powered-by');
app.use(express.json({ limit: '20mb' }));

// JSON parse errors -> 400 instead of default 500/html
app.use((err, req, res, next) => {
  if (err?.type === 'entity.too.large') {
    return res.status(413).json({ error: 'body too large (max 20 MB)' });
  }
  if (err) return res.status(400).json({ error: 'invalid JSON body' });
  next();
});

app.get('/api/info', (req, res) => {
  res.json({ app: 'kids-aquarium', version: 1, name: SERVER_NAME });
});

app.get('/api/animals', (req, res) => {
  res.json({ animals });
});

app.post('/api/animals', async (req, res) => {
  const body = req.body;
  if (!body || typeof body !== 'object') {
    return res.status(400).json({ error: 'invalid body' });
  }

  const { type, name, image } = body;

  if (!ANIMAL_TYPES.includes(type)) {
    return res
      .status(400)
      .json({ error: `invalid type; must be one of: ${ANIMAL_TYPES.join(', ')}` });
  }
  if (typeof image !== 'string' || image.length === 0) {
    return res.status(400).json({ error: 'missing image (base64 PNG)' });
  }
  if (name !== undefined && typeof name !== 'string') {
    return res.status(400).json({ error: 'name must be a string' });
  }

  // Accept raw base64 or a data URL.
  let b64 = image.trim();
  const dataUrlMatch = b64.match(/^data:image\/png;base64,(.*)$/s);
  if (dataUrlMatch) b64 = dataUrlMatch[1];
  b64 = b64.replace(/\s+/g, '');

  let buf;
  try {
    buf = Buffer.from(b64, 'base64');
  } catch {
    return res.status(400).json({ error: 'image is not valid base64' });
  }
  if (buf.length < PNG_MAGIC.length || !buf.subarray(0, 8).equals(PNG_MAGIC)) {
    return res.status(400).json({ error: 'image is not a PNG' });
  }

  const animal = {
    id: randomUUID(),
    type,
    name: (name || '').trim().slice(0, 60),
    createdAt: new Date().toISOString(),
  };

  try {
    await fsp.writeFile(imagePath(animal.id), buf);
    animals.push(animal);
    await saveIndex();
  } catch (e) {
    console.error('failed to store animal:', e);
    // roll back so a persistence failure can't leave a half-added animal
    animals = animals.filter((a) => a.id !== animal.id);
    await fsp.unlink(imagePath(animal.id)).catch(() => {});
    return res.status(500).json({ error: 'failed to store animal' });
  }

  broadcast({ event: 'added', animal });
  res.status(201).json({ id: animal.id });
});

app.delete('/api/animals', async (req, res) => {
  const cleared = animals.length;
  const old = animals;
  animals = [];
  await saveIndex();
  for (const a of old) {
    fsp.unlink(imagePath(a.id)).catch(() => {});
  }
  broadcast({ event: 'cleared' });
  res.json({ cleared });
});

app.delete('/api/animals/:id', async (req, res) => {
  const idx = animals.findIndex((a) => a.id === req.params.id);
  if (idx === -1) return res.status(404).json({ error: 'not found' });
  const [removed] = animals.splice(idx, 1);
  await saveIndex();
  fsp.unlink(imagePath(removed.id)).catch(() => {});
  broadcast({ event: 'removed', id: removed.id });
  res.json({});
});

app.get('/api/animals/:id/image', (req, res) => {
  const animal = animals.find((a) => a.id === req.params.id);
  if (!animal) return res.status(404).json({ error: 'not found' });
  res.sendFile(imagePath(animal.id), {
    headers: { 'Content-Type': 'image/png', 'Cache-Control': 'no-store' },
  });
});

app.get('/api/qr', async (req, res) => {
  try {
    const png = await QRCode.toBuffer(baseUrl(), {
      type: 'png',
      width: 512,
      margin: 1,
      color: { dark: '#0b2a4a', light: '#ffffff' },
    });
    res.type('image/png').send(png);
  } catch (e) {
    console.error('QR generation failed:', e);
    res.status(500).json({ error: 'QR generation failed' });
  }
});

// Static aquarium UI
app.use(express.static(PUBLIC_DIR));

// ---------------------------------------------------------------------------
// HTTP server + WebSocket at /ws
// ---------------------------------------------------------------------------

const server = http.createServer(app);
const wss = new WebSocketServer({ server, path: '/ws' });

wss.on('connection', (ws) => {
  ws.isAlive = true;
  ws.on('pong', () => (ws.isAlive = true));
  ws.on('error', () => {});
});

// Drop dead connections (projector reconnects on its own).
const pingTimer = setInterval(() => {
  for (const ws of wss.clients) {
    if (ws.isAlive === false) {
      ws.terminate();
      continue;
    }
    ws.isAlive = false;
    ws.ping();
  }
}, 30000);
pingTimer.unref();

function broadcast(obj) {
  const msg = JSON.stringify(obj);
  for (const client of wss.clients) {
    if (client.readyState === WebSocket.OPEN) client.send(msg);
  }
}

// ---------------------------------------------------------------------------
// Startup
// ---------------------------------------------------------------------------

function lanIp() {
  const ifaces = os.networkInterfaces();
  for (const name of Object.keys(ifaces)) {
    for (const iface of ifaces[name] || []) {
      if (iface.family === 'IPv4' && !iface.internal) return iface.address;
    }
  }
  return '127.0.0.1';
}

function baseUrl() {
  return `http://${lanIp()}:${PORT}`;
}

server.listen(PORT, () => {
  const url = baseUrl();
  const line = '═'.repeat(url.length + 28);
  console.log(`
${line}
   🐠  Aquarium running → ${url}
${line}
  Projector UI : ${url}
  Pairing QR   : ${url}/api/qr
  Animals      : ${animals.length} loaded from data/
`);
});
