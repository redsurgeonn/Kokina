import fs from "node:fs";
import path from "node:path";
import zlib from "node:zlib";

const outDir = path.resolve("src-tauri/icons");
fs.mkdirSync(outDir, { recursive: true });

// Exact Kokina geometry in 0..100 coordinate space
const BG = [0x14, 0x18, 0x1c, 255];
const RED = [0xdc, 0x26, 0x26, 255];
const INK = [0x14, 0x18, 0x1c, 255];
const WHITE = [0xff, 0xff, 0xff, 255];
const LEAF = [0x2e, 0xb8, 0x72, 255];

const leftLeafPoly = [
  [50, 82.5], [40, 75.5], [36, 79.5], [27, 76.5], [25, 81.0],
  [16, 84.0], [25, 87.0], [27, 91.5], [36, 88.5], [40, 92.5], [50, 85.5],
];
const rightLeafPoly = leftLeafPoly.map(([x, y]) => [100 - x, y]);

function pointInPoly(px, py, poly) {
  let inside = false;
  for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
    const xi = poly[i][0], yi = poly[i][1];
    const xj = poly[j][0], yj = poly[j][1];
    const intersect = yi > py !== yj > py && px < ((xj - xi) * (py - yi)) / (yj - yi) + xi;
    if (intersect) inside = !inside;
  }
  return inside;
}

function distToQuadBezier(px, py, x0, y0, cx, cy, x1, y1) {
  let minD2 = Infinity;
  const steps = 20;
  for (let i = 0; i <= steps; i++) {
    const t = i / steps;
    const mt = 1 - t;
    const bx = mt * mt * x0 + 2 * mt * t * cx + t * t * x1;
    const by = mt * mt * y0 + 2 * mt * t * cy + t * t * y1;
    const dx = px - bx;
    const dy = py - by;
    const d2 = dx * dx + dy * dy;
    if (d2 < minD2) minD2 = d2;
  }
  return Math.sqrt(minD2);
}

function sampleColor(u, v, roundBg) {
  // u, v in 0..100
  if (roundBg) {
    // Rounded square background for app icon
    const r = 20;
    const cx = Math.max(r, Math.min(100 - r, u));
    const cy = Math.max(r, Math.min(100 - r, v));
    if (Math.hypot(u - cx, v - cy) > r) return [0, 0, 0, 0];
  }

  let col = roundBg ? BG : [0, 0, 0, 0];

  // Scale content inside 12..88 for app icon, or 4..96 for tray icon
  const pad = roundBg ? 10 : 3;
  const x = ((u - pad) / (100 - 2 * pad)) * 100;
  const y = ((v - pad) / (100 - 2 * pad)) * 100;

  if (x >= 0 && x <= 100 && y >= 0 && y <= 100) {
    // 1. Short vertical stem (50, 74 -> 87)
    if (Math.abs(x - 50) <= 2.8 && y >= 73 && y <= 87) {
      col = LEAF;
    }
    // 2. Symmetric bowtie spiky leaves
    if (pointInPoly(x, y, leftLeafPoly) || pointInPoly(x, y, rightLeafPoly)) {
      col = LEAF;
    }
    // 3. Red berry circle (50, 42, r=34)
    if (Math.hypot(x - 50, y - 42) <= 34) {
      col = RED;
    }
    // 4. Eyes (completely inside red circle)
    for (const ex of [37, 63]) {
      const ey = 40;
      const d = Math.hypot(x - ex, y - ey);
      if (d <= 11.4) col = INK;
      if (d <= 8.4) col = WHITE;
      const px = ex + 1.2;
      const py = ey - 0.8;
      if (Math.hypot(x - px, y - py) <= 4.1) col = INK;
      if (Math.hypot(x - (px + 1.65), y - (py - 1.65)) <= 1.55) col = WHITE;
    }
    // 5. Tiny curved smile
    if (distToQuadBezier(x, y, 45, 56.5, 50, 61.5, 55, 56.5) <= 1.5) {
      col = INK;
    }
  }
  return col;
}

function renderRgba(size, roundBg) {
  const buf = Buffer.alloc(size * size * 4);
  const ss = 4;
  for (let py = 0; py < size; py++) {
    for (let px = 0; px < size; px++) {
      let r = 0, g = 0, b = 0, a = 0;
      for (let sy = 0; sy < ss; sy++) {
        for (let sx = 0; sx < ss; sx++) {
          const u = ((px + (sx + 0.5) / ss) / size) * 100;
          const v = ((py + (sy + 0.5) / ss) / size) * 100;
          const c = sampleColor(u, v, roundBg);
          const alpha = c[3] / 255;
          r += c[0] * alpha;
          g += c[1] * alpha;
          b += c[2] * alpha;
          a += alpha;
        }
      }
      const total = ss * ss;
      const idx = (py * size + px) * 4;
      if (a > 0) {
        buf[idx] = Math.round(r / a);
        buf[idx + 1] = Math.round(g / a);
        buf[idx + 2] = Math.round(b / a);
        buf[idx + 3] = Math.round((a / total) * 255);
      }
    }
  }
  return buf;
}

function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i];
    for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1));
  }
  return (c ^ 0xffffffff) >>> 0;
}

function pngChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const t = Buffer.from(type, "ascii");
  const crcBuf = Buffer.concat([t, data]);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(crcBuf), 0);
  return Buffer.concat([len, t, data, crc]);
}

function encodePng(size, rgba) {
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0);
  ihdr.writeUInt32BE(size, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;

  const raw = Buffer.alloc(size * (size * 4 + 1));
  for (let y = 0; y < size; y++) {
    raw[y * (size * 4 + 1)] = 0;
    rgba.copy(raw, y * (size * 4 + 1) + 1, y * size * 4, (y + 1) * size * 4);
  }
  const idat = zlib.deflateSync(raw, { level: 9 });
  return Buffer.concat([sig, pngChunk("IHDR", ihdr), pngChunk("IDAT", idat), pngChunk("IEND", Buffer.alloc(0))]);
}

function encodeIco(entries) {
  const header = Buffer.alloc(6);
  header.writeUInt16LE(0, 0);
  header.writeUInt16LE(1, 2);
  header.writeUInt16LE(entries.length, 4);

  const dir = Buffer.alloc(entries.length * 16);
  let offset = 6 + dir.length;
  entries.forEach((e, i) => {
    const pos = i * 16;
    dir[pos] = e.size >= 256 ? 0 : e.size;
    dir[pos + 1] = e.size >= 256 ? 0 : e.size;
    dir[pos + 2] = 0;
    dir[pos + 3] = 0;
    dir.writeUInt16LE(1, pos + 4);
    dir.writeUInt16LE(32, pos + 6);
    dir.writeUInt32LE(e.png.length, pos + 8);
    dir.writeUInt32LE(offset, pos + 12);
    offset += e.png.length;
  });
  return Buffer.concat([header, dir, ...entries.map((e) => e.png)]);
}

const p16 = encodePng(16, renderRgba(16, true));
const p32 = encodePng(32, renderRgba(32, true));
const p48 = encodePng(48, renderRgba(48, true));
const p128 = encodePng(128, renderRgba(128, true));
const p256 = encodePng(256, renderRgba(256, true));

fs.writeFileSync(path.join(outDir, "16x16.png"), p16);
fs.writeFileSync(path.join(outDir, "32x32.png"), p32);
fs.writeFileSync(path.join(outDir, "128x128.png"), p128);
fs.writeFileSync(path.join(outDir, "128x128@2x.png"), p256);
fs.writeFileSync(path.join(outDir, "icon.png"), p256);
fs.writeFileSync(
  path.join(outDir, "icon.ico"),
  encodeIco([
    { size: 16, png: p16 },
    { size: 32, png: p32 },
    { size: 48, png: p48 },
    { size: 256, png: p256 },
  ])
);
console.log("Generated Kokina icons in", outDir);
