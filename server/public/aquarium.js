/* Kids Aquarium — projector UI.
   Procedural underwater scene on <canvas>; animals are scanned transparent PNGs.
   Behaviour per type follows SPEC.md section 4. */

'use strict';

// ---------------------------------------------------------------------------
// Canvas setup
// ---------------------------------------------------------------------------

const canvas = document.getElementById('aquarium');
const ctx = canvas.getContext('2d');
let W = 0, H = 0, DPR = 1;

function resize() {
  DPR = Math.min(window.devicePixelRatio || 1, 2);
  W = window.innerWidth;
  H = window.innerHeight;
  canvas.width = Math.round(W * DPR);
  canvas.height = Math.round(H * DPR);
  ctx.setTransform(DPR, 0, 0, DPR, 0, 0);
}
window.addEventListener('resize', resize);
resize();

const rand = (a, b) => a + Math.random() * (b - a);
const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
const sandY = () => H * 0.9; // top of the sandy bottom

// ---------------------------------------------------------------------------
// Sprites (the scanned animals)
// ---------------------------------------------------------------------------

/** Fraction of screen width per type, plus pixel clamps. */
const SIZE = {
  fish:     { frac: 0.12,  min: 56, max: 272 },
  dolphin:  { frac: 0.152, min: 72, max: 336 },
  starfish: { frac: 0.088, min: 48, max: 208 },
  octopus:  { frac: 0.12,  min: 56, max: 272 },
};

const sprites = new Map(); // id -> sprite

function makeSprite(animal, withEntrance) {
  const type = SIZE[animal.type] ? animal.type : 'fish';
  const s = {
    id: animal.id,
    type,
    name: animal.name || '',
    img: new Image(),
    ready: false,
    // per-animal randomisation so identical drawings never move in sync
    sizeJitter: rand(0.85, 1.15),
    speedJitter: rand(0.75, 1.3),
    phase: rand(0, Math.PI * 2),
    phase2: rand(0, Math.PI * 2),
    dir: Math.random() < 0.5 ? -1 : 1,
    x: 0, y: 0, rot: 0,
    entrance: withEntrance ? 0 : 1, // 0..1 scale-in progress
    // type state
    baseY: 0, bobAmp: 0, bobFreq: 0, speed: 0,
    arcAmp: 0, arcFreq: 0, diveT: -1,
    rotSpeed: 0,
    homeY: 0, dartTimer: rand(5, 12), dartT: -1, dartVX: 0, dartVY: 0,
    aspect: 1,
  };
  initBehaviour(s);
  s.img.onload = () => { s.aspect = s.img.height / Math.max(1, s.img.width); s.ready = true; };
  s.img.onerror = () => { /* keep sprite invisible; harmless */ };
  s.img.src = `/api/animals/${encodeURIComponent(animal.id)}/image`;
  sprites.set(animal.id, s);
  if (withEntrance) bubbleBurst(s.x, s.y);
  updateEmptyCard();
  return s;
}

function spriteWidth(s) {
  const cfg = SIZE[s.type];
  return clamp(W * cfg.frac * s.sizeJitter, cfg.min, cfg.max);
}

function initBehaviour(s) {
  switch (s.type) {
    case 'fish':
      // horizontal swimming + sine bobbing, flips with direction
      s.speed = rand(75, 150) * s.speedJitter;
      s.baseY = rand(H * 0.18, H * 0.68);
      s.bobAmp = rand(14, 32);
      s.bobFreq = rand(1.0, 2.0);
      // new animals scale in just inside the edge so kids see the entrance,
      // preloaded animals start anywhere on screen
      s.x = s.entrance < 1
        ? (s.dir === 1 ? spriteWidth(s) * 0.6 : W - spriteWidth(s) * 0.6)
        : rand(0, W);
      s.y = s.baseY;
      break;
    case 'dolphin':
      // faster, wide arcs across the upper half, occasional surface dive
      s.speed = rand(180, 270) * s.speedJitter;
      s.arcAmp = rand(H * 0.10, H * 0.16);
      s.arcFreq = rand(0.9, 1.3) / 400; // cycles per px travelled (scaled below)
      s.baseY = rand(H * 0.22, H * 0.34);
      s.x = s.entrance < 1
        ? (s.dir === 1 ? spriteWidth(s) * 0.6 : W - spriteWidth(s) * 0.6)
        : rand(0, W);
      s.y = s.baseY;
      break;
    case 'starfish':
      // drift/crawl along the sandy bottom + rotation
      s.speed = rand(14, 32) * s.speedJitter;
      s.rotSpeed = rand(0.10, 0.30) * (Math.random() < 0.5 ? -1 : 1);
      s.x = rand(W * 0.08, W * 0.92);
      s.y = sandY() - spriteWidth(s) * 0.28;
      break;
    case 'octopus':
      // hovers in the lower third, vertical wobble, frequent darts
      s.speed = rand(18, 38) * s.speedJitter;
      s.homeY = rand(H * 0.72, H * 0.84);
      s.bobAmp = rand(18, 36);
      s.bobFreq = rand(0.7, 1.2);
      s.x = rand(W * 0.1, W * 0.9);
      s.y = s.homeY;
      break;
  }
  // entrance position for new animals should be visible-ish
  if (s.entrance < 1 && (s.type === 'starfish' || s.type === 'octopus')) {
    // fine as-is: they spawn on screen
  }
}

function easeOutBack(t) {
  const c1 = 1.70158, c3 = c1 + 1;
  return 1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2);
}

function updateSprite(s, dt, t) {
  if (s.entrance < 1) s.entrance = Math.min(1, s.entrance + dt / 0.9);

  switch (s.type) {
    case 'fish': {
      s.x += s.speed * s.dir * dt;
      const w = spriteWidth(s);
      if (s.x > W - w * 0.4 && s.dir === 1) s.dir = -1;
      if (s.x < w * 0.4 && s.dir === -1) s.dir = 1;
      // occasionally change its mind mid-tank
      if (Math.random() < dt / 14) s.dir *= -1;
      // vertical wander of the swim lane
      s.baseY += Math.sin(t * 0.3 + s.phase2) * 14 * dt;
      s.baseY = clamp(s.baseY, H * 0.12, H * 0.72);
      const bob = Math.sin(t * s.bobFreq * 2 + s.phase);
      s.y = s.baseY + bob * s.bobAmp;
      // gentle rocking following the bob (derivative of the sine)
      s.rot = Math.cos(t * s.bobFreq * 2 + s.phase) * 0.09 * s.dir;
      break;
    }
    case 'dolphin': {
      s.x += s.speed * s.dir * dt;
      const w = spriteWidth(s);
      if (s.x > W - w * 0.35 && s.dir === 1) s.dir = -1;
      if (s.x < w * 0.35 && s.dir === -1) s.dir = 1;
      // occasional surface dive: briefly boost arc amplitude towards the surface
      if (s.diveT < 0 && Math.random() < dt / 6) s.diveT = 0;
      let amp = s.arcAmp;
      if (s.diveT >= 0) {
        s.diveT += dt;
        const k = Math.sin(Math.min(1, s.diveT / 2.5) * Math.PI); // in-and-out
        amp += k * H * 0.10;
        if (s.diveT > 2.5) s.diveT = -1;
      }
      const ph = s.x * s.arcFreq * Math.PI * 2 + s.phase;
      s.y = clamp(s.baseY + Math.sin(ph) * amp, H * 0.06, H * 0.55);
      // rotation follows the slope of the arc
      const slope = Math.cos(ph) * amp * s.arcFreq * Math.PI * 2 * s.dir;
      s.rot = Math.atan(slope) * 0.6;
      break;
    }
    case 'starfish': {
      s.x += s.speed * s.dir * dt;
      const w = spriteWidth(s);
      if (s.x > W - w * 0.5 && s.dir === 1) s.dir = -1;
      if (s.x < w * 0.5 && s.dir === -1) s.dir = 1;
      s.y = sandY() - w * 0.28 + Math.sin(t * 0.4 + s.phase) * 5;
      s.rot += s.rotSpeed * dt;
      break;
    }
    case 'octopus': {
      // hover + wobble
      s.x += Math.sin(t * 0.21 + s.phase2) * s.speed * dt;
      const w = spriteWidth(s);
      s.x = clamp(s.x, w * 0.4, W - w * 0.4);
      let y = s.homeY + Math.sin(t * s.bobFreq * 2 + s.phase) * s.bobAmp;
      // occasional short dart
      s.dartTimer -= dt;
      if (s.dartTimer <= 0 && s.dartT < 0) {
        s.dartT = 0;
        const ang = rand(-Math.PI, Math.PI);
        s.dartVX = Math.cos(ang) * rand(180, 300);
        s.dartVY = Math.sin(ang) * rand(60, 120);
        s.dartTimer = rand(4, 9);
        bubbleBurst(s.x, s.y, 6);
      }
      if (s.dartT >= 0) {
        s.dartT += dt;
        const decay = Math.exp(-s.dartT * 4);
        s.x += s.dartVX * decay * dt;
        s.homeY = clamp(s.homeY + s.dartVY * decay * dt, H * 0.68, H * 0.86);
        if (s.dartT > 1.2) s.dartT = -1;
        s.rot = clamp(s.dartVX * decay * 0.0012, -0.25, 0.25);
      } else {
        s.rot = Math.sin(t * 0.7 + s.phase) * 0.05;
      }
      s.x = clamp(s.x, w * 0.4, W - w * 0.4);
      s.y = clamp(y, H * 0.6, sandY() - w * 0.15);
      break;
    }
  }
}

function drawSprite(s) {
  if (!s.ready) return;
  const w = spriteWidth(s);
  const h = w * s.aspect;
  const scale = s.entrance < 1 ? Math.max(0.01, easeOutBack(s.entrance)) : 1;

  ctx.save();
  ctx.translate(s.x, s.y);
  ctx.rotate(s.rot);
  ctx.scale(scale, scale);
  // fish & dolphins face their swim direction (horizontal sprite flip)
  if ((s.type === 'fish' || s.type === 'dolphin') && s.dir === -1) ctx.scale(-1, 1);
  ctx.drawImage(s.img, -w / 2, -h / 2, w, h);
  ctx.restore();

  if (s.name) drawNameLabel(s, w, h, scale);
}

/** Floating name pill just above the animal (upright, never rotated). */
function drawNameLabel(s, w, h, scale) {
  const fontPx = Math.round(clamp(w * 0.13, 13, 22));
  ctx.save();
  ctx.globalAlpha = clamp(s.entrance * 1.5 - 0.5, 0, 1); // fades in at the end of the entrance
  ctx.font = `600 ${fontPx}px -apple-system, "Segoe UI", Roboto, sans-serif`;
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  const padX = fontPx * 0.7;
  const pillH = fontPx * 1.7;
  const pillW = ctx.measureText(s.name).width + padX * 2;
  const cx = s.x;
  const cy = Math.max(pillH, s.y - (h / 2) * scale - pillH * 0.85);
  ctx.fillStyle = 'rgba(4, 30, 60, 0.45)';
  ctx.beginPath();
  ctx.roundRect(cx - pillW / 2, cy - pillH / 2, pillW, pillH, pillH / 2);
  ctx.fill();
  ctx.fillStyle = '#ffffff';
  ctx.fillText(s.name, cx, cy + 1);
  ctx.restore();
}

// ---------------------------------------------------------------------------
// Procedural scenery: gradient, light rays, bubbles, sand, seaweed, chest
// ---------------------------------------------------------------------------

const ambientBubbles = [];
function seedBubbles() {
  ambientBubbles.length = 0;
  const n = Math.round(W / 55);
  for (let i = 0; i < n; i++) {
    ambientBubbles.push({
      x: rand(0, W), y: rand(0, H),
      r: rand(2, 7), v: rand(18, 55), wob: rand(0, Math.PI * 2),
    });
  }
}
seedBubbles();
window.addEventListener('resize', seedBubbles);

const burstParticles = [];
function bubbleBurst(x, y, n = 22) {
  for (let i = 0; i < n; i++) {
    const ang = rand(0, Math.PI * 2);
    const sp = rand(60, 240);
    burstParticles.push({
      x, y,
      vx: Math.cos(ang) * sp,
      vy: Math.sin(ang) * sp - 60,
      r: rand(3, 9),
      life: rand(0.7, 1.4),
      age: 0,
    });
  }
}

const seaweeds = [];
const rocks = [];
function seedScenery() {
  seaweeds.length = 0;
  rocks.length = 0;
  const n = Math.max(4, Math.round(W / 260));
  for (let i = 0; i < n; i++) {
    seaweeds.push({
      x: rand(0.03, 0.97),
      h: rand(H * 0.12, H * 0.26),
      segs: 6 + Math.floor(rand(0, 3)),
      w: rand(9, 16),
      phase: rand(0, Math.PI * 2),
      speed: rand(0.5, 1.1),
      hue: rand(95, 160),
    });
  }
  const nr = Math.max(3, Math.round(W / 400));
  for (let i = 0; i < nr; i++) {
    rocks.push({ x: rand(0.05, 0.95), r: rand(18, 55), tint: rand(0.75, 1.1) });
  }
}
seedScenery();
window.addEventListener('resize', seedScenery);

function drawBackground(t) {
  // water gradient
  const g = ctx.createLinearGradient(0, 0, 0, H);
  g.addColorStop(0, '#1a7ec2');
  g.addColorStop(0.45, '#0d5a9e');
  g.addColorStop(0.8, '#083d74');
  g.addColorStop(1, '#062c58');
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, W, H);

  // animated light rays
  ctx.save();
  ctx.globalCompositeOperation = 'lighter';
  for (let i = 0; i < 5; i++) {
    const cx = W * (0.12 + i * 0.19) + Math.sin(t * 0.18 + i * 1.7) * W * 0.045;
    const sway = Math.sin(t * 0.25 + i * 2.4) * W * 0.06;
    const topW = W * 0.02, botW = W * (0.09 + 0.02 * Math.sin(t * 0.3 + i));
    const rg = ctx.createLinearGradient(0, 0, 0, H * 0.95);
    rg.addColorStop(0, 'rgba(190,235,255,0.10)');
    rg.addColorStop(1, 'rgba(190,235,255,0)');
    ctx.fillStyle = rg;
    ctx.beginPath();
    ctx.moveTo(cx - topW, -10);
    ctx.lineTo(cx + topW, -10);
    ctx.lineTo(cx + sway + botW, H * 0.95);
    ctx.lineTo(cx + sway - botW, H * 0.95);
    ctx.closePath();
    ctx.fill();
  }
  ctx.restore();
}

function drawSand(t) {
  const sy = sandY();
  const g = ctx.createLinearGradient(0, sy - 20, 0, H);
  g.addColorStop(0, '#e8c87e');
  g.addColorStop(1, '#c9a45c');
  ctx.fillStyle = g;
  ctx.beginPath();
  ctx.moveTo(0, H);
  ctx.lineTo(0, sy + 10);
  // gentle dunes
  for (let x = 0; x <= W; x += 40) {
    ctx.lineTo(x, sy + Math.sin(x * 0.01 + 1.3) * 9 + Math.sin(x * 0.033) * 4);
  }
  ctx.lineTo(W, H);
  ctx.closePath();
  ctx.fill();

  // rocks
  for (const r of rocks) {
    const x = r.x * W, y = sy + 14;
    const rg = ctx.createRadialGradient(x - r.r * 0.3, y - r.r * 0.5, r.r * 0.2, x, y, r.r);
    rg.addColorStop(0, `rgba(${130 * r.tint | 0},${132 * r.tint | 0},${140 * r.tint | 0},1)`);
    rg.addColorStop(1, `rgba(${78 * r.tint | 0},${80 * r.tint | 0},${92 * r.tint | 0},1)`);
    ctx.fillStyle = rg;
    ctx.beginPath();
    ctx.ellipse(x, y, r.r, r.r * 0.62, 0, Math.PI, 0);
    ctx.fill();
  }
}

function drawSeaweed(t) {
  const sy = sandY();
  for (const p of seaweeds) {
    const baseX = p.x * W;
    ctx.strokeStyle = `hsl(${p.hue}, 55%, 34%)`;
    ctx.lineCap = 'round';
    for (let blade = -1; blade <= 1; blade++) {
      ctx.lineWidth = p.w - Math.abs(blade) * 3;
      ctx.beginPath();
      let x = baseX + blade * p.w * 0.9;
      let y = sy + 12;
      ctx.moveTo(x, y);
      const seg = p.h / p.segs;
      for (let i = 1; i <= p.segs; i++) {
        const sway = Math.sin(t * p.speed + p.phase + i * 0.55 + blade) * (i / p.segs) * 14;
        x += sway * 0.35;
        y -= seg;
        ctx.quadraticCurveTo(x - sway * 0.2, y + seg * 0.5, x + sway * 0.4, y);
      }
      ctx.stroke();
    }
  }
}

function drawTreasureChest(t) {
  const sy = sandY();
  const x = W * 0.82, y = sy + 6;
  const cw = clamp(W * 0.055, 60, 110), ch = cw * 0.62;
  const lidLift = (Math.sin(t * 0.5) + 1) * 0.5 * ch * 0.18; // slow breathing lid

  ctx.save();
  ctx.translate(x, y);
  // base
  ctx.fillStyle = '#8a5a2b';
  ctx.strokeStyle = '#5d3a17';
  ctx.lineWidth = 3;
  roundRect(-cw / 2, -ch * 0.55, cw, ch * 0.55, 6, true, true);
  // gold glow inside
  const gg = ctx.createRadialGradient(0, -ch * 0.55, 2, 0, -ch * 0.55, cw * 0.45);
  gg.addColorStop(0, 'rgba(255,225,110,0.9)');
  gg.addColorStop(1, 'rgba(255,225,110,0)');
  ctx.fillStyle = gg;
  ctx.fillRect(-cw / 2, -ch, cw, ch * 0.5);
  // lid
  ctx.fillStyle = '#9a672f';
  ctx.strokeStyle = '#5d3a17';
  ctx.save();
  ctx.translate(-cw / 2, -ch * 0.55 - lidLift);
  ctx.rotate(-lidLift / cw * 1.4);
  roundRect(0, -ch * 0.34, cw, ch * 0.34, 8, true, true);
  // clasp
  ctx.fillStyle = '#f4c542';
  ctx.fillRect(cw / 2 - 7, -ch * 0.2, 14, ch * 0.2);
  ctx.restore();
  ctx.restore();

  // tiny bubbles escaping the chest now and then
  if (Math.random() < 0.02) {
    burstParticles.push({
      x: x + rand(-10, 10), y: y - ch,
      vx: rand(-8, 8), vy: rand(-50, -30),
      r: rand(2, 4), life: rand(1.2, 2), age: 0,
    });
  }
}

function roundRect(x, y, w, h, r, fill, stroke) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r);
  ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
  if (fill) ctx.fill();
  if (stroke) ctx.stroke();
}

function drawBubbles(dt, t) {
  ctx.save();
  ctx.strokeStyle = 'rgba(220,245,255,0.55)';
  ctx.fillStyle = 'rgba(220,245,255,0.14)';
  ctx.lineWidth = 1.5;
  for (const b of ambientBubbles) {
    b.y -= b.v * dt;
    b.x += Math.sin(t * 1.4 + b.wob) * 12 * dt;
    if (b.y < -10) { b.y = H + 10; b.x = rand(0, W); }
    ctx.beginPath();
    ctx.arc(b.x, b.y, b.r, 0, Math.PI * 2);
    ctx.fill();
    ctx.stroke();
  }
  // burst particles
  for (let i = burstParticles.length - 1; i >= 0; i--) {
    const p = burstParticles[i];
    p.age += dt;
    if (p.age >= p.life) { burstParticles.splice(i, 1); continue; }
    p.x += p.vx * dt;
    p.y += p.vy * dt;
    p.vy -= 40 * dt; // bubbles accelerate upward
    p.vx *= Math.exp(-dt * 2);
    const a = 1 - p.age / p.life;
    ctx.beginPath();
    ctx.arc(p.x, p.y, p.r * (0.6 + 0.4 * a), 0, Math.PI * 2);
    ctx.fillStyle = `rgba(230,250,255,${0.35 * a})`;
    ctx.fill();
    ctx.strokeStyle = `rgba(230,250,255,${0.7 * a})`;
    ctx.stroke();
  }
  ctx.restore();
}

// ---------------------------------------------------------------------------
// Main loop
// ---------------------------------------------------------------------------

let last = performance.now();
function frame(now) {
  const dt = Math.min(0.05, (now - last) / 1000);
  last = now;
  const t = now / 1000;

  drawBackground(t);
  drawSand(t);
  drawTreasureChest(t);
  drawSeaweed(t);

  for (const s of sprites.values()) {
    updateSprite(s, dt, t);
    drawSprite(s);
  }

  drawBubbles(dt, t);
  requestAnimationFrame(frame);
}
requestAnimationFrame(frame);

// ---------------------------------------------------------------------------
// Empty-aquarium QR card
// ---------------------------------------------------------------------------

const emptyCard = document.getElementById('emptyCard');
const qrImg = document.getElementById('qrImg');
const urlText = document.getElementById('urlText');
let qrLoaded = false;

function updateEmptyCard() {
  const empty = sprites.size === 0;
  if (empty && !qrLoaded) {
    qrImg.src = '/api/qr?ts=' + Date.now();
    urlText.textContent = location.origin;
    qrLoaded = true;
  }
  emptyCard.classList.toggle('visible', empty);
  emptyCard.setAttribute('aria-hidden', String(!empty));
}
updateEmptyCard();

// ---------------------------------------------------------------------------
// Data: initial fetch + WebSocket live events (auto-reconnect every 2s)
// ---------------------------------------------------------------------------

async function loadAnimals() {
  try {
    const res = await fetch('/api/animals');
    if (!res.ok) return;
    const data = await res.json();
    const seen = new Set();
    for (const a of data.animals || []) {
      seen.add(a.id);
      if (!sprites.has(a.id)) makeSprite(a, false);
    }
    for (const id of [...sprites.keys()]) {
      if (!seen.has(id)) sprites.delete(id);
    }
  } catch { /* server not ready yet; ws reconnect will retry */ }
  updateEmptyCard();
}

function connectWS() {
  const proto = location.protocol === 'https:' ? 'wss' : 'ws';
  let ws;
  try {
    ws = new WebSocket(`${proto}://${location.host}/ws`);
  } catch {
    setTimeout(connectWS, 2000);
    return;
  }
  ws.onopen = () => loadAnimals(); // resync after (re)connect
  ws.onmessage = (ev) => {
    let msg;
    try { msg = JSON.parse(ev.data); } catch { return; }
    if (msg.event === 'added' && msg.animal) {
      if (!sprites.has(msg.animal.id)) makeSprite(msg.animal, true);
    } else if (msg.event === 'removed' && msg.id) {
      sprites.delete(msg.id);
    } else if (msg.event === 'cleared') {
      sprites.clear();
    }
    updateEmptyCard();
  };
  ws.onclose = () => setTimeout(connectWS, 2000);
  ws.onerror = () => ws.close();
}

loadAnimals();
connectWS();

// ---------------------------------------------------------------------------
// Fullscreen + idle cursor hiding
// ---------------------------------------------------------------------------

const fsBtn = document.getElementById('fsBtn');
function toggleFullscreen() {
  if (document.fullscreenElement) document.exitFullscreen();
  else document.documentElement.requestFullscreen().catch(() => {});
}
fsBtn.addEventListener('click', toggleFullscreen);
window.addEventListener('keydown', (e) => {
  if (e.key === 'f' || e.key === 'F') toggleFullscreen();
});

// Clear aquarium: first click arms (red confirm), second click within 3s clears.
const clearBtn = document.getElementById('clearBtn');
const CLEAR_LABEL = '🧹 Leeren';
let clearArmedAt = 0;
let disarmTimer;
function disarmClear() {
  clearArmedAt = 0;
  clearBtn.classList.remove('armed');
  clearBtn.textContent = CLEAR_LABEL;
}
clearBtn.addEventListener('click', async () => {
  if (Date.now() - clearArmedAt > 3000) {
    clearArmedAt = Date.now();
    clearBtn.classList.add('armed');
    clearBtn.textContent = 'Wirklich? / Really?';
    clearTimeout(disarmTimer);
    disarmTimer = setTimeout(disarmClear, 3000);
    return;
  }
  clearTimeout(disarmTimer);
  disarmClear();
  try {
    await fetch('/api/animals', { method: 'DELETE' });
  } catch {
    /* WS "cleared" event does the visual work when the request lands */
  }
});

let idleTimer;
function wake() {
  document.body.classList.remove('idle');
  clearTimeout(idleTimer);
  idleTimer = setTimeout(() => document.body.classList.add('idle'), 3000);
}
['mousemove', 'mousedown', 'touchstart'].forEach((ev) =>
  window.addEventListener(ev, wake, { passive: true })
);
wake();
