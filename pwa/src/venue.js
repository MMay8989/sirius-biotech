import { navigatorEngine as engine } from "./venue-engine.js";
import { NativeMap, readMesh } from "./venue-map.js";
import { navigationSession as voice } from "./navigation-session.js";
import { resolveVenuePoi } from "./mss-modules.js";

export { resolveVenuePoi };

const instances = new WeakMap();
let activeController = null;
let venueLauncher = null;
let pendingFocusPoi = null;
let pendingRouteRequest = null;
let cachedBundlePromise = null;

const soundIcons = ["ya_sound_off", "ya_sound_important", "ya_sound_on"];
const soundLabels = ["Звук выкл", "Важные", "Все подсказки"];
const categoryIcons = {
  hall: "ya_cat_hall",
  booth: "ya_cat_booth",
  entrance: "ya_cat_door",
  meet: "ya_cat_meet",
  food: "ya_cat_food",
  wc: "ya_cat_wc",
};

const SVG_NS = "http://www.w3.org/2000/svg";
const VECTOR_GLYPHS = {
  ya_route: [
    ["path", { d: "M6 19a3 3 0 1 0 0-6 3 3 0 0 0 0 6Zm0 0V9a4 4 0 0 1 8 0v6a4 4 0 0 0 4 4", stroke: "currentColor", "stroke-width": "2.1", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
    ["circle", { cx: "18", cy: "6", r: "2.5", fill: "currentColor" }],
  ],
  ya_search: [
    ["circle", { cx: "11", cy: "11", r: "6.5", stroke: "currentColor", "stroke-width": "2.2", fill: "none" }],
    ["path", { d: "m16.2 16.2 4.3 4.3", stroke: "currentColor", "stroke-width": "2.2", "stroke-linecap": "round" }],
  ],
  ya_bookmark: [
    ["path", { d: "M6.5 4.5h11v15.5L12 16.2 6.5 20V4.5Z", stroke: "currentColor", "stroke-width": "2", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_gear: [
    ["circle", { cx: "12", cy: "12", r: "3.2", stroke: "currentColor", "stroke-width": "2", fill: "none" }],
    ["path", { d: "M12 3.5v2.2m0 12.6v2.2M3.5 12h2.2m12.6 0h2.2m-14.5-6 1.6 1.6m9.2 9.2 1.6 1.6m0-12.4-1.6 1.6m-9.2 9.2-1.6 1.6", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round" }],
  ],
  ya_plus: [
    ["path", { d: "M12 5v14M5 12h14", stroke: "currentColor", "stroke-width": "2.4", "stroke-linecap": "round" }],
  ],
  ya_minus: [
    ["path", { d: "M5 12h14", stroke: "currentColor", "stroke-width": "2.4", "stroke-linecap": "round" }],
  ],
  ya_compass: [
    ["polygon", { points: "12,3 15.2,12 12,10.5 8.8,12", fill: "#e53935" }],
    ["polygon", { points: "12,21 15.2,12 12,13.5 8.8,12", fill: "#546e7a" }],
    ["circle", { cx: "12", cy: "12", r: "1.4", fill: "#fff" }],
  ],
  ya_close: [
    ["path", { d: "m6.5 6.5 11 11m0-11-11 11", stroke: "currentColor", "stroke-width": "2.3", "stroke-linecap": "round" }],
  ],
  ya_back: [
    ["path", { d: "M15 5.5 8.5 12 15 18.5", stroke: "currentColor", "stroke-width": "2.3", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_accessible: [
    ["circle", { cx: "12", cy: "5.5", r: "1.8", fill: "currentColor" }],
    ["path", { d: "M10.5 9h5m-3.5 0v4.5h4.2l1.3 4.5M9 12.5a4.5 4.5 0 1 0 5.4 5.5", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_sound_off: [
    ["path", { d: "M4.5 9.5h3.5l4.5-4v13l-4.5-4H4.5v-5Zm11 0 4.5 5m0-5-4.5 5", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_sound_important: [
    ["path", { d: "M4.5 9.5h3.5l4.5-4v13l-4.5-4H4.5v-5Z", stroke: "currentColor", "stroke-width": "2", "stroke-linejoin": "round", fill: "none" }],
    ["path", { d: "M16 9a4.2 4.2 0 0 1 0 6", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round", fill: "none" }],
  ],
  ya_sound_on: [
    ["path", { d: "M4.5 9.5h3.5l4.5-4v13l-4.5-4H4.5v-5Z", stroke: "currentColor", "stroke-width": "2", "stroke-linejoin": "round", fill: "none" }],
    ["path", { d: "M15.8 9a4.2 4.2 0 0 1 0 6m2.5-8.5a7.5 7.5 0 0 1 0 11", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round", fill: "none" }],
  ],
  ya_dot_from: [
    ["circle", { cx: "12", cy: "12", r: "6.5", fill: "#f44336", stroke: "#fff", "stroke-width": "2.5" }],
  ],
  ya_dot_to: [
    ["circle", { cx: "12", cy: "12", r: "6.5", fill: "#212121", stroke: "#fff", "stroke-width": "2.5" }],
  ],
  ya_cat_hall: [
    ["rect", { x: "4", y: "5", width: "16", height: "14", rx: "2.5", stroke: "currentColor", "stroke-width": "2", fill: "none" }],
    ["path", { d: "M8 10h8M8 14h5", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round" }],
  ],
  ya_cat_booth: [
    ["path", { d: "M4 8.5 12 4l8 4.5V19H4V8.5Z", stroke: "currentColor", "stroke-width": "2", "stroke-linejoin": "round", fill: "none" }],
    ["path", { d: "M9 19v-5h6v5", stroke: "currentColor", "stroke-width": "2", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_cat_door: [
    ["path", { d: "M6 20V5h9v15M4 20h16M12.5 12.5h.5", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_cat_meet: [
    ["circle", { cx: "9", cy: "9", r: "3", stroke: "currentColor", "stroke-width": "2", fill: "none" }],
    ["circle", { cx: "16", cy: "10", r: "2.5", stroke: "currentColor", "stroke-width": "2", fill: "none" }],
    ["path", { d: "M4.5 18.5c.8-2.6 2.5-4 4.5-4s3.7 1.4 4.5 4m1.5-3.5c2 0 3.5 1.2 4.2 3.5", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round", fill: "none" }],
  ],
  ya_cat_food: [
    ["path", { d: "M5 9h10v6a4 4 0 0 1-4 4H9a4 4 0 0 1-4-4V9Zm10 1h2a2 2 0 1 1 0 4h-2M8 5.5v1.5m4-1.5v1.5", stroke: "currentColor", "stroke-width": "2", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_cat_wc: [
    ["circle", { cx: "8.5", cy: "6", r: "1.7", fill: "currentColor" }],
    ["circle", { cx: "15.5", cy: "6", r: "1.7", fill: "currentColor" }],
    ["path", { d: "M6.5 10h4v8.5m-2-4v4m5-8.5h4l1 4.5h-2v4m-2-4v4", stroke: "currentColor", "stroke-width": "1.9", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_straight: [
    ["path", { d: "M12 19V5m0 0-4.5 4.5M12 5l4.5 4.5", stroke: "currentColor", "stroke-width": "2.3", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_turn_left: [
    ["path", { d: "M16 19v-7a3 3 0 0 0-3-3H6m0 0 4-4M6 9l4 4", stroke: "currentColor", "stroke-width": "2.3", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_turn_right: [
    ["path", { d: "M8 19v-7a3 3 0 0 1 3-3h7m0 0-4-4m4 4-4 4", stroke: "currentColor", "stroke-width": "2.3", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_turn_slight_left: [
    ["path", { d: "M15 19v-5.5L8.5 7m0 0H14M8.5 7v5.5", stroke: "currentColor", "stroke-width": "2.3", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_turn_slight_right: [
    ["path", { d: "M9 19v-5.5L15.5 7m0 0H10m5.5 0v5.5", stroke: "currentColor", "stroke-width": "2.3", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_finish: [
    ["circle", { cx: "12", cy: "12", r: "8", stroke: "currentColor", "stroke-width": "2", fill: "none" }],
    ["circle", { cx: "12", cy: "12", r: "3.5", fill: "currentColor" }],
  ],
  ya_escalator_small: [
    ["path", { d: "M5 17h4l6-10h4", stroke: "currentColor", "stroke-width": "2.3", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_elevator_small: [
    ["path", { d: "M8 9 12 5l4 4M8 15l4 4 4-4", stroke: "currentColor", "stroke-width": "2.2", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
  ya_stairs_glyph: [
    ["path", { d: "M5 18h4v-4h4v-4h4V6h2", stroke: "currentColor", "stroke-width": "2.2", "stroke-linecap": "round", "stroke-linejoin": "round", fill: "none" }],
  ],
};

function createGlyphSvg(name, cls = "venue-icon") {
  const svg = document.createElementNS(SVG_NS, "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("class", cls);
  svg.setAttribute("aria-hidden", "true");
  const shapes = VECTOR_GLYPHS[name] || VECTOR_GLYPHS.ya_route;
  for (const [tag, attrs] of shapes) {
    const el = document.createElementNS(SVG_NS, tag);
    for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, v);
    svg.append(el);
  }
  return svg;
}

export const fmtDist = (m) =>
  m < 10
    ? `${Math.max(1, Math.trunc(m))} м`
    : m < 1000
      ? `${Math.round(m / 5) * 5} м`
      : `${(m / 1000).toFixed(1)} км`;
const fmtMin = (s) => `${Math.max(1, Math.round(s / 60))} мин`;
const arrival = (seconds) =>
  new Date(Date.now() + seconds * 1000).toLocaleTimeString("ru-RU", {
    hour: "2-digit",
    minute: "2-digit",
  });

function normText(value) {
  return String(value || "")
    .toLowerCase()
    .replace(/ё/g, "е")
    .replace(/[«»"'`№]/g, " ")
    .replace(/[-_]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function pointInPolygon(x, y, poly) {
  if (!poly || poly.length < 3) return false;
  let inside = false;
  for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
    const xi = poly[i][0],
      yi = poly[i][1];
    const xj = poly[j][0],
      yj = poly[j][1];
    const intersect =
      yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi || 1e-9) + xi;
    if (intersect) inside = !inside;
  }
  return inside;
}

function computeNorthHeading(meta) {
  const M = meta?.geo?.plan_to_lonlat;
  if (!M || M.length < 2) return 0;
  const a = M[0][0],
    c = M[1][0],
    b = M[0][1],
    d = M[1][1];
  const det = a * d - c * b;
  if (!det) return 0;
  return Math.atan2(-c / det, a / det);
}

// ---------------------------------------------------------------------------
// Sanitized Masked Floor-2 Asset Loader & Pure-JS A* Routing Engine
// Strictly loads from assets/map/* and assets/venue/event-map.json
// ---------------------------------------------------------------------------

async function fetchNavGrid(signal) {
  const gzUrl = new URL("./assets/map/nav2.u16.gz", import.meta.url);
  const rawUrl = new URL("./assets/map/nav2.u16", import.meta.url);
  if (typeof DecompressionStream !== "undefined") {
    try {
      const response = await fetch(gzUrl, { signal });
      if (response.ok && response.body) {
        const buffer = await new Response(
          response.body.pipeThrough(new DecompressionStream("gzip")),
        ).arrayBuffer();
        return new Uint16Array(buffer);
      }
    } catch {
      /* Fall back to uncompressed nav2.u16 */
    }
  }
  const response = await fetch(rawUrl, { signal });
  if (!response.ok) throw new Error("Навигационная сетка Floor-2 недоступна");
  return new Uint16Array(await response.arrayBuffer());
}

function mapPoiCategory(poi) {
  if (poi.boothNumber != null || poi.category === "booth") return "booth";
  if (poi.category === "hall") return "hall";
  if (poi.category === "wc") return "wc";
  if (
    poi.category === "entrance" ||
    poi.category === "registration" ||
    poi.category === "escalator"
  )
    return "entrance";
  if (
    poi.id === "partnering" ||
    poi.id === "poster_session" ||
    poi.id === "consultations" ||
    poi.category === "info"
  )
    return "meet";
  return "food";
}

function subtitleForPoi(poi) {
  if (poi.subtitle) return poi.subtitle;
  if (poi.boothNumber != null) return `Выставочный стенд №${poi.boothNumber} · 2 этаж`;
  if (poi.category === "hall") return "Конференц-зал · 2 этаж";
  if (poi.category === "wc") return "Санузел · 2 этаж";
  if (poi.category === "entrance" || poi.category === "escalator")
    return "Вход / эскалатор · 2 этаж";
  return "2 этаж · НТУ «Сириус»";
}

export class Floor2Engine {
  constructor(meta, places, eventMap, navGrid) {
    this.meta = meta;
    this.places = places;
    this.eventMap = eventMap;
    this.grid = places.grid || meta.grid;
    this.center = places.center || meta.center || [200, 110];
    this.x0 = this.grid.x0;
    this.y1 = this.grid.y1;
    this.res = this.grid.res;
    this.cols = this.grid.cols;
    this.rows = this.grid.rows;
    this.nav = navGrid;
    this.pointSeq = 0;
    this.customPlaces = new Map();

    // Reusable typed arrays for O(1)-reset A* queries on 2334x2467 grid
    const n = this.cols * this.rows;
    this._gScore = new Float32Array(n);
    this._parent = new Int32Array(n);
    this._seen = new Uint32Array(n);
    this._closed = new Uint32Array(n);
    this._stamp = 0;

    // Build unified Floor-2 POI index
    this.pois = [];
    this.byKey = new Map();
    this.byRoomId = new Map();
    const rawPois = Array.isArray(places.pois) ? places.pois : [];
    for (const p of rawPois) {
      const cat = mapPoiCategory(p);
      const isBooth = p.boothNumber != null;
      const title = isBooth
        ? `Стенд ${p.boothNumber} · ${p.shortName || p.name}`
        : p.name;
      const aliasSet = new Set([
        normText(p.id),
        normText(p.name),
        normText(p.shortName),
        normText(title),
        ...(Array.isArray(p.aliases) ? p.aliases.map(normText) : []),
      ]);
      if (isBooth) {
        aliasSet.add(`stand ${p.boothNumber}`);
        aliasSet.add(`stand-${p.boothNumber}`);
        aliasSet.add(`booth ${p.boothNumber}`);
        aliasSet.add(`booth_${p.boothNumber}`);
        aliasSet.add(`стенд ${p.boothNumber}`);
        aliasSet.add(String(p.boothNumber));
      }
      if (p.hallNumber != null) {
        aliasSet.add(`hall ${p.hallNumber}`);
        aliasSet.add(`hall_${p.hallNumber}`);
        aliasSet.add(`hall-${p.hallNumber}`);
        aliasSet.add(`зал ${p.hallNumber}`);
      }
      const item = {
        key: p.id,
        poiId: p.id,
        zoneId: isBooth ? `stand-${p.boothNumber}` : p.id.replace(/_/g, "-"),
        boothNumber: p.boothNumber ?? null,
        hallNumber: p.hallNumber ?? null,
        kind: p.category || "poi",
        cat,
        title,
        shortTitle: p.shortName || p.name,
        sub: subtitleForPoi(p),
        floor: 2,
        x: p.abs[0],
        y: p.abs[1],
        localX: p.local[0],
        localY: p.local[1],
        gridR: p.grid?.[0],
        gridC: p.grid?.[1],
        roomId: p.roomId || 0,
        approx: !p.walkable,
        aliases: [...aliasSet].filter(Boolean),
      };
      this.pois.push(item);
      this.byKey.set(item.key, item);
      if (item.zoneId) this.byKey.set(item.zoneId, item);
      if (item.roomId && item.cat === "hall" && !this.byRoomId.has(item.roomId)) {
        this.byRoomId.set(item.roomId, item);
      }
    }

    const bbox = meta.floors?.find((f) => f.n === 2)?.bbox || [-147.5, -80.3, 162.4, 204.4];
    const [cx, cy] = this.center;
    this.info = {
      title: meta.title || "Сириус.Биотех 2027 · 2 этаж",
      northHeading: computeNorthHeading(meta),
      footprint: eventMap?.walkableBoundsAbs || [
        bbox[0] + cx,
        bbox[1] + cy,
        bbox[2] + cx,
        bbox[3] + cy,
      ],
      categories: [
        ["hall", "Залы"],
        ["booth", "Стенды"],
        ["entrance", "Входы"],
        ["meet", "Партнеринг"],
        ["food", "Сервисы"],
        ["wc", "Туалеты"],
      ],
      access: [],
    };
  }

  row(y) {
    return Math.floor((this.y1 - y) / this.res);
  }
  col(x) {
    return Math.floor((x - this.x0) / this.res);
  }
  xOf(c) {
    return this.x0 + (c + 0.5) * this.res;
  }
  yOf(r) {
    return this.y1 - (r + 0.5) * this.res;
  }
  inGrid(r, c) {
    return r >= 0 && c >= 0 && r < this.rows && c < this.cols;
  }
  roomIdAt(x, y) {
    const r = this.row(y),
      c = this.col(x);
    if (!this.inGrid(r, c)) return 0;
    return this.nav[r * this.cols + c];
  }

  snap(r0, c0, maxCells = 45) {
    if (this.inGrid(r0, c0) && this.nav[r0 * this.cols + c0] !== 0) {
      return r0 * this.cols + c0;
    }
    for (let d = 1; d <= maxCells; d++) {
      let best = -1,
        bestD2 = Infinity;
      for (let dr = -d; dr <= d; dr++) {
        for (let dc = -d; dc <= d; dc++) {
          if (Math.max(Math.abs(dr), Math.abs(dc)) !== d) continue;
          const r = r0 + dr,
            c = c0 + dc;
          if (!this.inGrid(r, c)) continue;
          const idx = r * this.cols + c;
          if (this.nav[idx] !== 0) {
            const d2 = dr * dr + dc * dc;
            if (d2 < bestD2) {
              bestD2 = d2;
              best = idx;
            }
          }
        }
      }
      if (best >= 0) return best;
    }
    return -1;
  }

  resolvePoi(rawRef, kind = "") {
    if (rawRef == null) return null;
    if (typeof rawRef === "object" && rawRef.key && this.byKey.has(rawRef.key)) {
      return this.byKey.get(rawRef.key);
    }
    const raw = typeof rawRef === "object" ? String(rawRef.poiId || rawRef.zoneId || rawRef.location || rawRef.room || "").trim() : String(rawRef).trim();
    if (raw && this.byKey.has(raw)) return this.byKey.get(raw);
    if (raw && this.customPlaces.has(raw)) return this.customPlaces.get(raw);

    // Consult canonical deterministic Floor-2 resolver first (all 8 halls, Plenary, Atom,
    // Library, Partnering, Poster Session, Consultations, Coffee-break & all 23 booths 9-31)
    const canonical = resolveVenuePoi(rawRef, kind);
    if (canonical && this.byKey.has(canonical.poiId)) {
      return this.byKey.get(canonical.poiId);
    }

    if (!raw) return null;
    const q = normText(raw);
    if (!q) return null;

    // 1. Direct booth/stand/hall number pattern
    const standMatch = /^(?:stand|booth|стенд|№|#)\s*(\d{1,2})$/i.exec(q);
    if (standMatch) {
      const hit = this.byKey.get(`booth_${standMatch[1]}`);
      if (hit) return hit;
    }
    const hallNumMatch = /^(?:hall|зал)\s*(\d)$/.exec(q);
    if (hallNumMatch) {
      const hit = this.byKey.get(`hall_${hallNumMatch[1]}`);
      if (hit) return hit;
    }

    // 2. Exact alias match
    for (const p of this.pois) {
      if (p.aliases.includes(q)) return p;
    }

    // 3. Best substring / token overlap match (great for session room strings like "Зал «Лиганд» (2 эт.)")
    let best = null;
    let bestScore = 0;
    const qTokens = q.split(" ").filter((w) => w.length >= 2);
    for (const p of this.pois) {
      let score = 0;
      for (const alias of p.aliases) {
        if (!alias) continue;
        if (alias === q) score = Math.max(score, 100);
        else if (alias.length >= 3 && q.includes(alias))
          score = Math.max(score, 70 + Math.min(20, alias.length));
        else if (q.length >= 3 && alias.includes(q))
          score = Math.max(score, 60 + Math.min(20, q.length));
      }
      if (score === 0 && qTokens.length) {
        const hay = `${normText(p.title)} ${p.aliases.join(" ")}`;
        const matched = qTokens.filter((tok) => hay.includes(tok)).length;
        if (matched > 0) score = (matched / qTokens.length) * 50;
      }
      if (score > bestScore) {
        bestScore = score;
        best = p;
      }
    }
    return bestScore >= 35 ? best : null;
  }

  search({ query = "", category = "" } = {}) {
    if (category) {
      return this.pois.filter((p) => p.cat === category);
    }
    const q = normText(query);
    if (!q) return this.pois.slice(0, 30);
    const tokens = q.split(" ").filter(Boolean);
    const scored = [];
    for (const p of this.pois) {
      const hay = `${normText(p.title)} ${normText(p.sub)} ${p.aliases.join(" ")}`;
      if (!tokens.every((tok) => hay.includes(tok))) continue;
      let rank = 10;
      if (p.aliases.includes(q) || normText(p.shortTitle) === q) rank = 100;
      else if (normText(p.title).startsWith(q)) rank = 80;
      else if (p.cat === "hall" || p.cat === "booth") rank = 40;
      scored.push({ p, rank });
    }
    scored.sort((a, b) => b.rank - a.rank || (a.p.boothNumber || 999) - (b.p.boothNumber || 999));
    return scored.map((s) => s.p);
  }

  pick({ key }) {
    return this.resolvePoi(key);
  }

  point({ x, y, long = false }) {
    const lx = x - this.center[0];
    const ly = y - this.center[1];

    // 1. Check booth polygons first (accurate click inside exhibitor booths 9-31)
    if (Array.isArray(this.eventMap?.booths)) {
      for (const b of this.eventMap.booths) {
        if (pointInPolygon(lx, ly, b.polygonLocal)) {
          const hit = this.byKey.get(b.id);
          if (hit) return hit;
        }
      }
    }

    // 2. Nearest booth/service POI within tap radius
    let nearest = null;
    let nearestDist = 5.5;
    for (const p of this.pois) {
      if (p.cat === "hall") continue;
      const d = Math.hypot(p.x - x, p.y - y);
      if (d < nearestDist) {
        nearestDist = d;
        nearest = p;
      }
    }
    if (nearest) return nearest;

    // 3. Check hall polygons (all 8 Biotech halls + Plenary + Atom + Library + Shelter)
    if (Array.isArray(this.eventMap?.halls)) {
      for (const h of this.eventMap.halls) {
        if (pointInPolygon(lx, ly, h.polygonLocal)) {
          const hit = this.byKey.get(h.id);
          if (hit) return hit;
        }
      }
    }

    // 4. Room ID lookup from nav2.u16
    const rid = this.roomIdAt(x, y);
    if (rid && this.byRoomId.has(rid)) return this.byRoomId.get(rid);

    // 5. Fallback: any walkable point (or long-press anywhere near walkable space)
    const snapped = this.snap(this.row(y), this.col(x), long ? 35 : 8);
    if (snapped < 0) return null;
    if (!long && rid === 0) return null;
    const sr = Math.floor(snapped / this.cols);
    const sc = snapped % this.cols;
    const key = `point:${++this.pointSeq}`;
    const roomMeta = this.places.rooms?.find((rm) => rm.id === this.nav[snapped]);
    const roomTitle =
      roomMeta?.nums?.[0] || "Точка на 2 этаже";
    const place = {
      key,
      poiId: key,
      kind: "point",
      cat: "point",
      title: roomTitle,
      shortTitle: roomTitle,
      sub: "Выбранная точка · 2 этаж",
      floor: 2,
      x: this.xOf(sc),
      y: this.yOf(sr),
      localX: this.xOf(sc) - this.center[0],
      localY: this.yOf(sr) - this.center[1],
      gridR: sr,
      gridC: sc,
      roomId: this.nav[snapped],
      approx: false,
    };
    this.customPlaces.set(key, place);
    return place;
  }

  hasLineOfSight(r0, c0, r1, c1) {
    let x0 = c0,
      y0 = r0;
    const dx = Math.abs(c1 - c0),
      dy = Math.abs(r1 - r0);
    const sx = c0 < c1 ? 1 : -1,
      sy = r0 < r1 ? 1 : -1;
    let err = dx - dy;
    const cols = this.cols,
      nav = this.nav;
    while (true) {
      if (nav[y0 * cols + x0] === 0) return false;
      if (x0 === c1 && y0 === r1) return true;
      const e2 = err * 2;
      if (e2 > -dy && e2 < dx) {
        // Check orthogonal corner cells to avoid grazing wall corners
        if (nav[y0 * cols + (x0 + sx)] === 0 || nav[(y0 + sy) * cols + x0] === 0)
          return false;
      }
      if (e2 > -dy) {
        err -= dy;
        x0 += sx;
      }
      if (e2 < dx) {
        err += dx;
        y0 += sy;
      }
    }
  }

  smoothCells(cells) {
    if (cells.length <= 2) return cells;
    const cols = this.cols;
    const out = [cells[0]];
    let anchor = 0;
    while (anchor < cells.length - 1) {
      const ar = Math.floor(cells[anchor] / cols);
      const ac = cells[anchor] % cols;
      // Binary-like greedy farthest line-of-sight jump
      let next = anchor + 1;
      for (let probe = cells.length - 1; probe > anchor + 1; probe--) {
        const pr = Math.floor(cells[probe] / cols);
        const pc = cells[probe] % cols;
        if (this.hasLineOfSight(ar, ac, pr, pc)) {
          next = probe;
          break;
        }
      }
      out.push(cells[next]);
      anchor = next;
    }
    return out;
  }

  plan({ from, to }) {
    const startPlace = this.resolvePoi(from);
    const goalPlace = this.resolvePoi(to);
    if (!startPlace || !goalPlace) return [];

    const sr0 =
      startPlace.gridR != null ? startPlace.gridR : this.row(startPlace.y);
    const sc0 =
      startPlace.gridC != null ? startPlace.gridC : this.col(startPlace.x);
    const gr0 =
      goalPlace.gridR != null ? goalPlace.gridR : this.row(goalPlace.y);
    const gc0 =
      goalPlace.gridC != null ? goalPlace.gridC : this.col(goalPlace.x);

    const startCell = this.snap(sr0, sc0, 45);
    const goalCell = this.snap(gr0, gc0, 45);
    if (startCell < 0 || goalCell < 0) return [];

    if (startCell === goalCell) {
      return [
        this.buildRoute(
          [startCell],
          startPlace,
          goalPlace,
          false,
        ),
      ];
    }

    const cols = this.cols,
      rows = this.rows,
      res = this.res,
      nav = this.nav;
    const gScore = this._gScore,
      parent = this._parent,
      seen = this._seen,
      closed = this._closed;
    const stamp = ++this._stamp;

    const gr = Math.floor(goalCell / cols);
    const gc = goalCell % cols;
    const SQRT2 = Math.SQRT2;
    const DIAG_DIFF = SQRT2 - 2;

    // Compact binary min-heap
    let cap = 65536;
    let heapNodes = new Int32Array(cap);
    let heapF = new Float32Array(cap);
    let heapSize = 0;

    const push = (nodeIdx, fVal) => {
      if (heapSize >= cap) {
        cap *= 2;
        const nextN = new Int32Array(cap);
        const nextF = new Float32Array(cap);
        nextN.set(heapNodes);
        nextF.set(heapF);
        heapNodes = nextN;
        heapF = nextF;
      }
      let i = heapSize++;
      while (i > 0) {
        const p = (i - 1) >> 1;
        if (heapF[p] <= fVal) break;
        heapNodes[i] = heapNodes[p];
        heapF[i] = heapF[p];
        i = p;
      }
      heapNodes[i] = nodeIdx;
      heapF[i] = fVal;
    };

    const pop = () => {
      const top = heapNodes[0];
      const lastN = heapNodes[--heapSize];
      const lastF = heapF[heapSize];
      if (heapSize > 0) {
        let i = 0;
        const half = heapSize >> 1;
        while (i < half) {
          let left = (i << 1) + 1;
          const right = left + 1;
          if (right < heapSize && heapF[right] < heapF[left]) left = right;
          if (lastF <= heapF[left]) break;
          heapNodes[i] = heapNodes[left];
          heapF[i] = heapF[left];
          i = left;
        }
        heapNodes[i] = lastN;
        heapF[i] = lastF;
      }
      return top;
    };

    const hOctile = (r, c) => {
      const dr = Math.abs(r - gr);
      const dc = Math.abs(c - gc);
      return res * (dr + dc + DIAG_DIFF * (dr < dc ? dr : dc));
    };

    seen[startCell] = stamp;
    gScore[startCell] = 0;
    parent[startCell] = -1;
    push(startCell, hOctile(Math.floor(startCell / cols), startCell % cols));

    const DR = [-1, 1, 0, 0, -1, -1, 1, 1];
    const DC = [0, 0, -1, 1, -1, 1, -1, 1];
    const STEP = [res, res, res, res, res * SQRT2, res * SQRT2, res * SQRT2, res * SQRT2];

    let found = false;
    let bestCell = startCell;
    let bestH = Infinity;

    while (heapSize > 0) {
      const cur = pop();
      if (closed[cur] === stamp) continue;
      closed[cur] = stamp;
      if (cur === goalCell) {
        found = true;
        break;
      }
      const r = Math.floor(cur / cols);
      const c = cur % cols;
      const curH = hOctile(r, c);
      if (curH < bestH) {
        bestH = curH;
        bestCell = cur;
      }
      const curG = gScore[cur];

      for (let k = 0; k < 8; k++) {
        const nr = r + DR[k];
        const nc = c + DC[k];
        if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue;
        const nxt = nr * cols + nc;
        if (nav[nxt] === 0 || closed[nxt] === stamp) continue;
        if (k >= 4) {
          // Prevent diagonal corner cutting through walls
          if (nav[r * cols + nc] === 0 || nav[nr * cols + c] === 0) continue;
        }
        const tentG = curG + STEP[k];
        if (seen[nxt] !== stamp || tentG < gScore[nxt]) {
          seen[nxt] = stamp;
          gScore[nxt] = tentG;
          parent[nxt] = cur;
          push(nxt, tentG + hOctile(nr, nc));
        }
      }
    }

    const endCell = found ? goalCell : bestCell;
    if (!found && endCell === startCell) return [];

    const rawPath = [];
    for (let cur = endCell; cur !== -1; cur = parent[cur]) {
      rawPath.push(cur);
    }
    rawPath.reverse();
    const smooth = this.smoothCells(rawPath);
    return [this.buildRoute(smooth, startPlace, goalPlace, !found)];
  }

  buildRoute(cells, startPlace, goalPlace, unreachable) {
    const cols = this.cols;
    const xs = [];
    const ys = [];
    const ss = [];
    let total = 0;
    for (let i = 0; i < cells.length; i++) {
      const r = Math.floor(cells[i] / cols);
      const c = cells[i] % cols;
      const x = this.xOf(c);
      const y = this.yOf(r);
      if (i > 0) {
        total += Math.hypot(x - xs[i - 1], y - ys[i - 1]);
      }
      xs.push(x);
      ys.push(y);
      ss.push(total);
    }

    const maneuvers = [
      {
        type: "START",
        floor: 2,
        x: xs[0],
        y: ys[0],
        s: 0,
        icon: "ya_straight",
        text: `Старт · ${startPlace.shortTitle || startPlace.title}`,
        hint: "2 этаж",
      },
    ];

    for (let i = 1; i < xs.length - 1; i++) {
      const v1x = xs[i] - xs[i - 1],
        v1y = ys[i] - ys[i - 1];
      const v2x = xs[i + 1] - xs[i],
        v2y = ys[i + 1] - ys[i];
      const l1 = Math.hypot(v1x, v1y),
        l2 = Math.hypot(v2x, v2y);
      if (l1 < 1.2 || l2 < 1.2) continue;
      // Plan Y points up; positive cross product means left turn
      const cross = v1x * v2y - v1y * v2x;
      const dot = v1x * v2x + v1y * v2y;
      const deg = (Math.atan2(cross, dot) * 180) / Math.PI;
      if (Math.abs(deg) < 28) continue;
      let type, icon, text;
      if (deg >= 55) {
        type = "LEFT";
        icon = "ya_turn_left";
        text = "Поверните налево";
      } else if (deg > 0) {
        type = "SLIGHT_LEFT";
        icon = "ya_turn_slight_left";
        text = "Держитесь левее";
      } else if (deg <= -55) {
        type = "RIGHT";
        icon = "ya_turn_right";
        text = "Поверните направо";
      } else {
        type = "SLIGHT_RIGHT";
        icon = "ya_turn_slight_right";
        text = "Держитесь правее";
      }
      maneuvers.push({
        type,
        floor: 2,
        x: xs[i],
        y: ys[i],
        s: ss[i],
        icon,
        text,
        hint: "2 этаж",
      });
    }

    maneuvers.push({
      type: "FINISH",
      floor: 2,
      x: xs[xs.length - 1],
      y: ys[ys.length - 1],
      s: total,
      icon: "ya_finish",
      text: goalPlace.title,
      hint: "",
    });

    const walk = Math.max(0, total);
    const time = Math.max(15, walk / 1.25); // ~1.25 m/s indoor walking speed
    return {
      label: unreachable ? "Ближайший подход" : "Пешком · 2 этаж",
      time,
      walk,
      length: walk,
      cost: time,
      unreachable,
      accessStop: null,
      startTitle: startPlace.title,
      goalTitle: goalPlace.title,
      legs: [{ floor: 2, xs, ys, ss }],
      connSteps: [],
      maneuvers,
    };
  }
}

async function loadFloor2Bundle(signal) {
  if (cachedBundlePromise) return cachedBundlePromise;
  const loader = (async () => {
    const [meta, mesh, places, eventMap, navGrid] = await Promise.all([
      fetch(new URL("./assets/map/meta.json", import.meta.url), { signal }).then(
        (r) => {
          if (!r.ok) throw new Error("Карта Floor-2 недоступна (meta.json)");
          return r.json();
        },
      ),
      fetch(new URL("./assets/map/floor2.bin", import.meta.url), { signal })
        .then((r) => {
          if (!r.ok) throw new Error("Карта Floor-2 недоступна (floor2.bin)");
          return r.arrayBuffer();
        })
        .then(readMesh),
      fetch(new URL("./assets/map/places.json", import.meta.url), {
        signal,
      }).then((r) => {
        if (!r.ok) throw new Error("Список локаций недоступен (places.json)");
        return r.json();
      }),
      fetch(new URL("./assets/venue/event-map.json", import.meta.url), {
        signal,
      })
        .then((r) => (r.ok ? r.json() : null))
        .catch(() => null),
      fetchNavGrid(signal),
    ]);
    const router = new Floor2Engine(meta, places, eventMap, navGrid);
    return { meta, mesh, places, eventMap, router };
  })();
  cachedBundlePromise = loader.catch((err) => {
    cachedBundlePromise = null;
    throw err;
  });
  return cachedBundlePromise;
}

export function registerVenueLauncher(fn) {
  venueLauncher = typeof fn === "function" ? fn : null;
}

export async function focusMapPoi(poiId) {
  if (poiId == null || poiId === "") return false;
  if (activeController) {
    return activeController.focusPoi(poiId);
  }
  pendingFocusPoi = poiId;
  pendingRouteRequest = null;
  if (typeof venueLauncher === "function") {
    await venueLauncher({ focusPoi: poiId });
    return true;
  }
  return false;
}

export async function routeToPoi(poiId, label = "", opts = {}) {
  if (poiId == null || poiId === "") return false;
  if (activeController) {
    return activeController.routeToPoi(poiId, label, opts);
  }
  pendingRouteRequest = { poiId, label, opts };
  pendingFocusPoi = null;
  if (typeof venueLauncher === "function") {
    await venueLauncher({ routePoi: poiId, routeLabel: label, routeOpts: opts });
    return true;
  }
  return false;
}

if (typeof window !== "undefined") {
  window.SBSResolveVenuePoi = resolveVenuePoi;
  window.SBSFocusMapPoi = focusMapPoi;
  window.SBSRouteToPoi = routeToPoi;
}

export async function renderVenue(
  container,
  {
    onBack = () => {},
    language = "ru",
    onPickPlace = null,
    focusPoi = null,
    routePoi = null,
    routeLabel = "",
    routeOpts = null,
  } = {},
) {
  instances.get(container)?.();
  if (!document.querySelector("link[data-venue-native]")) {
    const link = document.createElement("link");
    link.rel = "stylesheet";
    link.href = new URL("./venue-native.css", import.meta.url).href;
    link.dataset.venueNative = "";
    document.head.append(link);
  }
  const abort = new AbortController(),
    { signal } = abort;
  const on = (el, name, fn, options = {}) =>
    el.addEventListener(name, fn, { ...options, signal });
  const root = document.createElement("section");
  root.className = "venue-event";
  root.lang = language === "en" ? "en" : "ru";
  root.setAttribute("aria-label", "Карта площадки");
  container.append(root);
  let disposed = false,
    map,
    overlay,
    sheet,
    dim,
    unsubscribe,
    voiceUnsubscribe,
    panelObserver,
    info,
    meta,
    mesh,
    eventMap,
    floor2;
  let searchTicket = 0,
    etaTimer,
    toastTimer,
    sheetReturnFocus,
    activeRouteContext = "",
    recoDismissed = false,
    recoSelectedId = null;

  const isEn = language === "en";
  const loc = (ru, en) => (isEn ? en : ru);

  const node = (tag, parent, text, cls) => {
    const el = document.createElement(tag);
    if (cls) el.className = cls;
    if (text != null) el.textContent = text;
    parent?.append(el);
    return el;
  };
  const safe =
    (fn) =>
    async (...args) => {
      try {
        await fn(...args);
      } catch (error) {
        if (!disposed) toast(error.message);
      }
    };
  const icon = (parent, name) => {
    const el = createGlyphSvg(name, "venue-icon");
    parent?.append(el);
    return el;
  };
  const button = (parent, label, fn, cls = "", glyph) => {
    const el = node("button", parent, null, cls);
    el.type = "button";
    el.setAttribute("aria-label", label);
    if (glyph) icon(el, glyph);
    else el.textContent = label;
    on(el, "click", safe(fn));
    return el;
  };
  const labelButton = (parent, label, glyph, fn, cls = "") => {
    const el = button(parent, label, fn, cls, glyph);
    node("span", el, label);
    return el;
  };

  button(root, "В меню SBS", onBack, "venue-menu-back");
  const status = button(
    root,
    "Загрузка карты…",
    () => openSettings(),
    "venue-status",
  );
  status.disabled = true;
  const message = node("div", root, "", "venue-toast");
  message.hidden = true;
  message.setAttribute("role", "status");
  function toast(text) {
    if (disposed) return;
    message.textContent = text;
    message.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      message.hidden = true;
    }, 4500);
  }
  const loading = node("div", root, null, "venue-loading");
  const logo = node("img", loading);
  logo.src = "/app/assets/sirius_icon.jpg";
  logo.alt = "";
  logo.addEventListener("error", () => logo.remove(), { once: true });
  node("strong", loading, "НТУ «Сириус» · Биотех");
  const loadStatus = node("p", loading, "Загрузка карты 2 этажа…");

  const dispose = () => {
    if (disposed) return;
    disposed = true;
    if (activeController?.root === root) activeController = null;
    if (map) {
      const { cx, cy, scale, rot } = map.vp;
      engine.state.camera = { cx, cy, scale, rot };
    }
    searchTicket++;
    abort.abort();
    map?.dispose();
    unsubscribe?.();
    voiceUnsubscribe?.();
    panelObserver?.disconnect();
    clearInterval(etaTimer);
    clearTimeout(toastTimer);
    removal.disconnect();
    root.remove();
    if (instances.get(container) === dispose) instances.delete(container);
  };
  instances.set(container, dispose);
  const removal = new MutationObserver(() => {
    if (!root.isConnected) dispose();
  });
  removal.observe(document.body, { childList: true, subtree: true });

  try {
    const bundle = await loadFloor2Bundle(signal);
    meta = bundle.meta;
    mesh = bundle.mesh;
    eventMap = bundle.eventMap;
    floor2 = bundle.router;
    info = floor2.info;
  } catch (error) {
    if (!disposed) {
      loadStatus.textContent =
        "Не удалось загрузить карту 2 этажа. Проверьте подключение.";
      button(
        loading,
        "Повторить",
        () => {
          dispose();
          renderVenue(container, {
            onBack,
            language,
            onPickPlace,
            focusPoi,
            routePoi,
            routeLabel,
            routeOpts,
          });
        },
        "venue-primary",
      );
    }
    return dispose;
  }
  if (disposed) return dispose;

  map = new NativeMap(root, meta, mesh, {
    signal,
    eventMap,
    onTap: safe(async (x, y, long) => {
      if (engine.state.mode === "guide" && !long) return;
      const place = floor2.point({ x, y, floor: 2, long });
      if (!disposed) {
        if (place) {
          map.focusedPoi = place;
          map.draw();
          showPlace(place);
        } else {
          map.focusedPoi = null;
          map.draw();
          closeSheet();
        }
      }
    }),
    onRoute: selectRoute,
    onChange: () => layoutHud(),
  });
  map.northRot = -info.northHeading;
  if (engine.state.camera) Object.assign(map.vp, engine.state.camera);

  const browse = node("div", root, null, "venue-browse-dock");
  labelButton(
    browse,
    "Куда?",
    "ya_route",
    () => openSearch(false),
    "venue-where",
  );
  const bar = node("div", browse, null, "venue-browse-bar");
  labelButton(bar, "Поиск", "ya_search", () => openSearch(false));
  labelButton(bar, "История", "ya_bookmark", () => openSearch(false));
  labelButton(bar, "Настройки", "ya_gear", openSettings);
  const floor = node("div", root, null, "venue-floor-box");
  button(
    floor,
    "2 этаж",
    () =>
      toast("Карта площадки: 2 этаж НТУ «Сириус»."),
    "venue-floor-button",
  ).textContent = "2";
  const zoom = node("div", root, null, "venue-zoom");
  button(
    zoom,
    "Приблизить",
    () => map.zoomBy(1.6),
    "venue-map-button",
    "ya_plus",
  );
  button(
    zoom,
    "Отдалить",
    () => map.zoomBy(1 / 1.6),
    "venue-map-button",
    "ya_minus",
  );
  const compass = button(
    root,
    "На север",
    () => map.animate({ ...map.vp, rot: map.northRot }),
    "venue-map-button venue-compass",
    "ya_compass",
  );
  const planPanel = node("div", root, null, "venue-plan venue-bottom-panel");
  planPanel.hidden = true;
  const etaPanel = node("div", root, null, "venue-eta venue-bottom-panel");
  etaPanel.hidden = true;
  function dragHandle(panel, dismiss) {
    const handle = button(
      panel,
      "Развернуть панель",
      () => setExpanded(!engine.state.expanded),
      "venue-handle",
    );
    handle.replaceChildren();
    node("span", handle);
    panelDrag(panel, handle, dismiss);
  }
  dragHandle(planPanel, closePlan);
  const planHeader = node("div", planPanel, null, "venue-plan-header");
  button(planHeader, "Отменить маршрут", closePlan, "venue-close", "ya_close");
  const planTitles = button(
    planHeader,
    "Изменить маршрут",
    () => openSearch(false),
    "venue-plan-titles",
  );
  planTitles.replaceChildren();
  const planFrom = node("span", planTitles, "", "venue-plan-from"),
    planTo = node("strong", planTitles, "", "venue-plan-to");
  node("div", planHeader, null, "venue-header-spacer");
  const cards = node("div", planPanel, null, "venue-route-cards"),
    planInfo = node("p", planPanel, "", "venue-plan-info"),
    planRow = node("div", planPanel, null, "venue-plan-actions");
  const accessible = button(
    planRow,
    "Без лестниц и эскалаторов",
    async () => {
      engine.settings.accessible = !engine.settings.accessible;
      engine.save();
      await plan();
    },
    "venue-map-button venue-accessible",
    "ya_accessible",
  );
  const go = button(
    planRow,
    "Поехали",
    startGuidance,
    "venue-primary venue-go",
  );
  button(planRow, "Настройки", openSettings, "venue-map-button", "ya_gear");
  const steps = node("div", planPanel, null, "venue-plan-steps");
  dragHandle(etaPanel, null);
  const etaRow = node("div", etaPanel, null, "venue-eta-row");
  button(
    etaRow,
    "Обзор маршрута",
    () => fitRoute(),
    "venue-map-button",
    "ya_route",
  );
  const etaMiddle = node("div", etaRow, null, "venue-eta-middle"),
    etaNumbers = node("div", etaMiddle, null, "venue-eta-numbers");
  const etaDistance = node("strong", etaNumbers),
    etaArrival = node("strong", etaNumbers),
    etaMinutes = node("strong", etaNumbers);
  const etaProgress = node("progress", etaMiddle);
  etaProgress.max = 1000;
  etaProgress.value = 0;
  etaProgress.setAttribute("aria-label", "Пройденная часть маршрута");
  button(
    etaRow,
    "Завершить маршрут",
    askFinish,
    "venue-map-button",
    "ya_close",
  );
  const etaExtra = node("div", etaPanel, null, "venue-eta-extra"),
    etaTiles = node("div", etaExtra, null, "venue-eta-tiles");
  labelButton(etaTiles, "Обзор", "ya_route", () => {
    setExpanded(false);
    fitRoute();
  });
  const sound = labelButton(
    etaTiles,
    soundLabels[voice.mode],
    soundIcons[voice.mode],
    cycleVoice,
  );
  button(etaExtra, "Завершить маршрут", askFinish, "venue-danger");
  const resume = labelButton(
    root,
    "Продолжить подсказку",
    "ya_sound_on",
    () => voice.resume(),
    "venue-resume",
  );
  resume.hidden = true;
  status.disabled = false;
  const statusText =
    "2 этаж · Выберите точку или нажмите «Куда?» для построения маршрута";
  status.setAttribute("aria-label", statusText);
  status.replaceChildren();
  node("span", status, statusText);

  // Floating Smart Recommendation Bar on the WebGL2 Map
  const recoBanner = node("section", root, null, "venue-reco-banner");
  recoBanner.hidden = true;
  recoBanner.setAttribute(
    "aria-label",
    loc("Вы записаны · Построить маршрут?", "Enrolled · Plot route?"),
  );

  function getUpcomingSuggestions() {
    if (
      typeof window === "undefined" ||
      typeof window.SBSGetUpcomingRouteSuggestions !== "function"
    ) {
      return [];
    }
    try {
      const list = window.SBSGetUpcomingRouteSuggestions();
      if (!Array.isArray(list)) return [];
      const valid = [];
      for (const item of list) {
        if (!item) continue;
        const place = floor2.resolvePoi(
          item.poiId || item.locationRaw || item.title,
          item.kind || "",
        );
        if (!place) continue;
        valid.push({
          ...item,
          poiId: place.key,
          poiLabel: item.poiLabel || place.title,
          poiShortLabel: item.poiShortLabel || place.shortTitle || place.title,
        });
      }
      return valid;
    } catch {
      return [];
    }
  }

  function recoKindTag(item) {
    if (item.kind === "meeting") {
      return item.status === "accepted"
        ? loc("Встреча 1:1 · Подтверждена", "1:1 Meeting · Confirmed")
        : loc("Встреча 1:1", "1:1 Meeting");
    }
    if (item.kind === "booth") return loc("Стенд · 15 мин", "Booth · 15 min");
    return loc("Сессия", "Session");
  }

  function renderRecoBanner() {
    if (disposed) return;
    if (
      onPickPlace ||
      recoDismissed ||
      overlay ||
      engine.state.mode === "guide"
    ) {
      recoBanner.hidden = true;
      status.hidden = false;
      return;
    }
    const items = getUpcomingSuggestions();
    if (!items.length) {
      recoBanner.hidden = true;
      status.hidden = false;
      return;
    }
    const active = items.find((it) => it.id === recoSelectedId) || items[0];
    recoSelectedId = active.id;

    const plotted =
      engine.state.mode === "plan" &&
      engine.state.to?.key === active.poiId &&
      engine.state.routes[engine.state.active]
        ? engine.state.routes[engine.state.active]
        : null;

    recoBanner.replaceChildren();
    const head = node("div", recoBanner, null, "venue-reco-head");
    const eyebrow = node("span", head, null, "venue-reco-eyebrow");
    node("span", eyebrow, null, "venue-reco-dot");
    node(
      "span",
      eyebrow,
      loc("Вы записаны · Построить маршрут?", "Enrolled · Plot route?"),
    );
    const headRight = node("div", head, null, "venue-reco-head-right");
    node(
      "span",
      headRight,
      recoKindTag(active),
      "venue-reco-type" + (active.kind === "meeting" ? " is-meeting" : ""),
    );
    button(
      headRight,
      loc("Скрыть рекомендацию", "Dismiss recommendation"),
      () => {
        recoDismissed = true;
        renderRecoBanner();
        requestAnimationFrame(layoutHud);
      },
      "venue-reco-dismiss",
      "ya_close",
    );

    const body = node("div", recoBanner, null, "venue-reco-body");
    node("strong", body, active.title || active.poiLabel, "venue-reco-title");
    const metaRow = node("div", body, null, "venue-reco-meta");
    if (active.timeLabel) {
      node("span", metaRow, active.timeLabel, "venue-reco-time");
    }
    node(
      "span",
      metaRow,
      `${active.poiShortLabel || active.poiLabel} · ${loc("2 этаж", "Floor 2")}`,
      "venue-reco-zone",
    );
    if (plotted) {
      node(
        "p",
        body,
        `${loc("Маршрут отмечен", "Route plotted")} · ${fmtDist(plotted.walk)} · ${fmtMin(plotted.time)}`,
        "venue-reco-plotted",
      );
    }

    if (items.length > 1) {
      const pills = node("div", recoBanner, null, "venue-reco-pills");
      pills.setAttribute("role", "tablist");
      pills.setAttribute(
        "aria-label",
        loc("Предстоящие события", "Upcoming events"),
      );
      for (const item of items.slice(0, 6)) {
        const isSelected = item.id === active.id;
        const shortTime =
          item.shortTime ||
          (item.timeLabel
            ? String(item.timeLabel).split("·").pop().trim()
            : "");
        const pillText = [shortTime, item.title].filter(Boolean).join(" · ");
        const pillBtn = button(
          pills,
          pillText.length > 28 ? pillText.slice(0, 27) + "…" : pillText,
          () => {
            recoSelectedId = item.id;
            const targetPlace = floor2.resolvePoi(item.poiId, item.kind || "");
            if (targetPlace && engine.state.mode === "browse") {
              map.focusedPoi = targetPlace;
              map.draw();
            }
            renderRecoBanner();
            requestAnimationFrame(layoutHud);
          },
          "venue-reco-pill" + (isSelected ? " selected" : ""),
        );
        pillBtn.setAttribute("role", "tab");
        pillBtn.setAttribute("aria-selected", String(isSelected));
      }
    }

    const actions = node("div", recoBanner, null, "venue-reco-actions");
    const cta = labelButton(
      actions,
      plotted
        ? loc("Показать маршрут", "Show route")
        : loc("Отметить маршрут", "Plot route"),
      "ya_route",
      async () => {
        await routeToPoiInternal(
          active.poiId,
          active.title || active.poiLabel,
          { kind: active.kind || "" },
        );
      },
      "venue-reco-cta" + (plotted ? " is-active" : ""),
    );
    cta.dataset.routePoi = active.poiId;
    cta.dataset.routeLabel = active.title || active.poiLabel;

    recoBanner.hidden = false;
    status.hidden = true;
  }

  on(document, "sbs:route-suggestions-changed", () => {
    if (!disposed) {
      renderRecoBanner();
      requestAnimationFrame(layoutHud);
    }
  });

  voice.setSettings({ mode: engine.settings.voice });
  voiceUnsubscribe = voice.subscribe((state) => {
    resume.hidden = !["paused", "blocked"].includes(state.audioState);
    const oldGlyph = sound.querySelector(".venue-icon");
    if (oldGlyph) oldGlyph.replaceWith(createGlyphSvg(soundIcons[state.mode], "venue-icon"));
    const span = sound.querySelector("span");
    if (span) span.textContent = soundLabels[state.mode];
  });
  unsubscribe = engine.subscribe(renderState);
  panelObserver = new ResizeObserver(layoutHud);
  for (const el of [root, browse, planPanel, etaPanel, recoBanner])
    panelObserver.observe(el);
  map.onFit = () => map.fit(info.footprint, freeRect());
  loading.remove();
  root.dataset.ready = "true";

  const focusPoiInternal = (poiRef, kind = "") => {
    if (disposed) return false;
    const place = floor2.resolvePoi(poiRef, kind);
    if (!place) {
      toast(loc("Локация не найдена на 2 этаже", "Location not found on Floor 2"));
      return false;
    }
    closeOverlay();
    map.focusedPoi = place;
    map.focus(
      place.x,
      place.y,
      freeRect(),
      Math.max(map.vp.scale, 11 / map.density),
    );
    showPlace(place);
    return true;
  };

  const routeToPoiInternal = async (poiRef, label = "", opts = {}) => {
    if (disposed) return false;
    const targetPlace = floor2.resolvePoi(poiRef, opts?.kind || "");
    if (!targetPlace) {
      toast(loc("Локация не найдена на 2 этаже", "Location not found on Floor 2"));
      return false;
    }
    closeOverlay();
    closeSheet();

    // Pick start point: explicit opts.from -> user's selected start (if distinct) -> Вход № 1
    let startPlace = opts?.from ? floor2.resolvePoi(opts.from) : null;
    if (
      !startPlace &&
      engine.state.from &&
      engine.state.from.key &&
      engine.state.from.key !== targetPlace.key
    ) {
      startPlace = floor2.resolvePoi(engine.state.from.key) || engine.state.from;
    }
    if (!startPlace || startPlace.key === targetPlace.key) {
      startPlace =
        targetPlace.key !== "entrance_1"
          ? floor2.resolvePoi("entrance_1")
          : floor2.resolvePoi("kpp_1_registration") ||
            floor2.resolvePoi("entrance_2");
    }

    activeRouteContext = String(label || "").trim();
    map.focusedPoi = targetPlace;
    engine.state.from = startPlace;
    engine.state.to = targetPlace;
    await plan();

    const plotted = engine.state.routes[engine.state.active] || null;
    renderRecoBanner();
    if (plotted) {
      const destLabel = activeRouteContext || targetPlace.shortTitle || targetPlace.title;
      toast(
        `${loc("Маршрут", "Route")}: ${destLabel} · ${fmtDist(plotted.walk)} (${fmtMin(plotted.time)})`,
      );
      return {
        ok: true,
        poiId: targetPlace.key,
        title: targetPlace.title,
        from: startPlace?.key || null,
        walk: plotted.walk,
        time: plotted.time,
      };
    }
    return {
      ok: true,
      poiId: targetPlace.key,
      title: targetPlace.title,
      from: startPlace?.key || null,
      walk: 0,
      time: 0,
    };
  };

  activeController = {
    root,
    focusPoi: focusPoiInternal,
    routeToPoi: routeToPoiInternal,
    refreshSuggestions: renderRecoBanner,
  };
  const initialRoute = routePoi
    ? { poiId: routePoi, label: routeLabel || "", opts: routeOpts || {} }
    : pendingRouteRequest;
  pendingRouteRequest = null;
  const initialFocus = !initialRoute ? focusPoi || pendingFocusPoi : null;
  pendingFocusPoi = null;

  renderRecoBanner();

  requestAnimationFrame(() => {
    if (disposed) return;
    if (initialRoute) {
      routeToPoiInternal(
        initialRoute.poiId,
        initialRoute.label,
        initialRoute.opts,
      ).then((res) => {
        if (!res && !disposed && !engine.state.camera) {
          map.fit(info.footprint, freeRect());
        }
      });
    } else if (initialFocus) {
      if (!focusPoiInternal(initialFocus) && !engine.state.camera) {
        map.fit(info.footprint, freeRect());
      }
    } else if (!engine.state.camera) {
      map.fit(info.footprint, freeRect());
    }
  });

  etaTimer = setInterval(updateEta, 10000);
  on(root, "keydown", (event) => {
    if (event.key === "Escape") {
      event.preventDefault();
      if (overlay) closeOverlay();
      else if (sheet) closeSheet();
      else if (engine.state.expanded) setExpanded(false);
      else if (engine.state.mode === "plan") closePlan();
      else if (engine.state.mode === "guide") askFinish();
      else onBack();
    }
  });

  function freeRect() {
    const w = root.clientWidth,
      h = root.clientHeight,
      landscape = w > h;
    let left = 16,
      top = 108,
      bottom = h - 12;
    const panel = !planPanel.hidden
        ? planPanel
        : !etaPanel.hidden
          ? etaPanel
          : browse,
      r = panel.getBoundingClientRect(),
      rr = root.getBoundingClientRect();
    if (landscape && r.width < w * 0.7)
      left = Math.max(left, r.right - rr.left + 16);
    else bottom = r.top - rr.top - 12;
    if (!recoBanner.hidden) {
      const br = recoBanner.getBoundingClientRect();
      if (br.height > 0 && br.bottom - rr.top + 8 < bottom - 120) {
        top = Math.max(top, br.bottom - rr.top + 8);
      }
    }
    return {
      x: left,
      y: top,
      width: Math.max(80, w - 76 - left),
      height: Math.max(120, bottom - top),
    };
  }
  function layoutHud() {
    if (!map || disposed || !root.querySelector(".venue-zoom")) return;
    const w = root.clientWidth,
      h = root.clientHeight,
      rr = root.getBoundingClientRect();
    let blockR = 0;
    for (const panel of [browse, planPanel, etaPanel, sheet].filter(Boolean)) {
      if (panel.hidden) continue;
      const r = panel.getBoundingClientRect(),
        visible = Math.max(0, rr.bottom - r.top);
      if (r.right > rr.right - 80)
        blockR = Math.max(blockR, visible + (panel === browse ? 4 : 0));
    }
    compass.style.bottom = `${blockR + 12}px`;

    const floorBottom = 120,
      high = h - 12 - blockR - 56 - 12,
      low = floorBottom + 12;
    zoom.hidden = high - low < 120;
    if (!zoom.hidden)
      zoom.style.top = `${Math.max(low + 60, Math.min(high - 60, h / 2)) - 60}px`;
    let angle = map.vp.rot - map.northRot;
    while (angle > Math.PI) angle -= Math.PI * 2;
    while (angle < -Math.PI) angle += Math.PI * 2;
    compass.hidden = Math.abs(angle) <= 0.05;
    const compassIcon = compass.querySelector(".venue-icon");
    if (compassIcon) compassIcon.style.transform = `rotate(${angle}rad)`;
    root.classList.toggle("venue-landscape", w > h);
    root.classList.toggle("venue-wide", w >= 600);
    root.classList.toggle("venue-compact", h < 520);
  }
  function renderState(state) {
    if (disposed) return;
    root.dataset.mode = state.mode;
    browse.hidden = state.mode !== "browse";
    planPanel.hidden = state.mode !== "plan";
    etaPanel.hidden = state.mode !== "guide";
    planPanel.classList.toggle("expanded", state.expanded);
    etaPanel.classList.toggle("expanded", state.expanded);
    Object.assign(map, {
      routes: state.routes,
      active: state.active,
      guiding: state.mode === "guide",
      from: state.from,
      to: state.to,
      closures: [],
      showAccess: false,
      access: [],
      level: engine.settings.level,
    });
    if (state.mode === "plan") fillPlan();
    if (state.mode === "guide") updateEta();
    renderRecoBanner();
    map.draw();
    requestAnimationFrame(layoutHud);
  }
  function setExpanded(value) {
    engine.state.expanded = value;
    engine.notify();
  }
  function panelDrag(panel, handle, dismiss, dismissImmediately = false) {
    let first,
      delta = 0,
      moving = false,
      source;
    on(panel, "pointerdown", (event) => {
      if (event.button) return;
      const target = event.target;
      if (
        !handle.contains(target) &&
        target.closest("button,input,select,a,.venue-route-cards")
      )
        return;
      if (!handle.contains(target)) {
        for (
          let element = target;
          element && element !== panel;
          element = element.parentElement
        )
          if (element.scrollTop > 0 && element.scrollHeight > element.clientHeight)
            return;
      }
      first = { y: event.clientY, t: performance.now() };
      delta = 0;
      moving = false;
      source = event.pointerId;
    });
    on(panel, "pointermove", (event) => {
      if (!first || event.pointerId !== source) return;
      delta = event.clientY - first.y;
      if (Math.abs(delta) > 8) {
        moving = true;
        panel.setPointerCapture(event.pointerId);
        panel.style.setProperty("--drag-y", `${Math.max(-32, delta)}px`);
      }
    });
    on(panel, "pointerup", (event) => {
      if (!first || event.pointerId !== source) return;
      const elapsed = performance.now() - first.t;
      first = null;
      panel.style.removeProperty("--drag-y");
      if (moving) {
        event.preventDefault();
        if (delta < -40 || (delta < -15 && elapsed < 200)) setExpanded(true);
        else if (delta > 60 || (delta > 20 && elapsed < 200)) {
          if (!dismissImmediately && engine.state.expanded) setExpanded(false);
          else dismiss?.();
        }
      }
    });
    on(panel, "pointercancel", () => {
      first = null;
      panel.style.removeProperty("--drag-y");
    });
    on(
      handle,
      "click",
      (event) => {
        if (moving) {
          event.preventDefault();
          event.stopImmediatePropagation();
          moving = false;
        }
      },
      { capture: true },
    );
  }
  function closeSheet() {
    const previousSheet = sheet,
      previousDim = dim;
    sheet = dim = null;
    for (const element of [previousSheet, previousDim])
      if (element) {
        element.style.pointerEvents = "none";
        if (
          !matchMedia("(prefers-reduced-motion: reduce)").matches &&
          element.animate
        ) {
          const animation = element.animate([{ opacity: 1 }, { opacity: 0 }], {
            duration: 160,
            easing: "ease-out",
          });
          animation.onfinish = () => element.remove();
          animation.oncancel = () => element.remove();
        } else element.remove();
      }
    layoutHud();
    sheetReturnFocus?.focus({ preventScroll: true });
  }
  function openSheet(title, modal = true) {
    closeSheet();
    sheetReturnFocus = document.activeElement;
    if (modal) {
      dim = node("button", root, null, "venue-dim");
      dim.setAttribute("aria-label", "Закрыть");
      on(dim, "click", closeSheet);
    }
    sheet = node("section", root, null, "venue-sheet venue-bottom-panel");
    sheet.setAttribute("role", "dialog");
    sheet.setAttribute("aria-label", title);
    const handle = button(sheet, "Закрыть", closeSheet, "venue-handle");
    handle.replaceChildren();
    node("span", handle);
    panelDrag(sheet, handle, closeSheet, true);
    const body = node("div", sheet, null, "venue-sheet-content");
    node("h2", body, title);
    const close = button(
      sheet,
      "Закрыть",
      closeSheet,
      "venue-sheet-close",
      "ya_close",
    );
    close.focus({ preventScroll: true });
    requestAnimationFrame(layoutHud);
    return body;
  }
  function closeOverlay() {
    overlay?.remove();
    overlay = null;
    searchTicket++;
    renderRecoBanner();
    map.canvas.focus({ preventScroll: true });
  }
  async function openSearch(editFrom) {
    closeSheet();
    closeOverlay();
    const current = node("section", root, null, "venue-search-screen");
    overlay = current;
    renderRecoBanner();
    const head = node("div", overlay, null, "venue-search-header");
    button(head, "Назад", closeOverlay, "venue-close", "ya_back");
    node("h2", head, "Маршрут");
    node("div", head, null, "venue-header-spacer");
    labelButton(
      overlay,
      engine.state.from?.title || "Откуда",
      "ya_dot_from",
      () => openSearch(true),
      "venue-endpoint " + (editFrom ? "selected" : ""),
    );
    labelButton(
      overlay,
      engine.state.to?.title || "Куда",
      "ya_dot_to",
      () => openSearch(false),
      "venue-endpoint " + (!editFrom ? "selected" : ""),
    );
    const input = node("input", overlay, null, "venue-search-input");
    input.type = "search";
    input.autocomplete = "off";
    input.placeholder = editFrom
      ? "Откуда: зал, стенд 9–31, вход…"
      : "Куда: зал, стенд 9–31, партнеринг…";
    input.setAttribute("aria-label", editFrom ? "Откуда" : "Куда");
    const results = node("div", overlay, null, "venue-search-results");
    results.setAttribute("aria-live", "polite");
    const pick = async (item) => {
      const place = floor2.pick({ key: item.key });
      if (disposed || overlay !== current || !place) return;
      input.blur();
      closeOverlay();
      if (onPickPlace) {
        onPickPlace(place);
        return;
      }
      map.focusedPoi = place;
      if (editFrom) engine.state.from = place;
      else engine.state.to = place;
      await plan();
    };
    const resultRow = (item) => {
      const row = button(
        results,
        item.title,
        () => pick(item),
        "venue-search-result",
      );
      row.replaceChildren();
      node("span", row, item.title);
      node("small", row, item.sub);
    };
    async function query(parameters) {
      const ticket = ++searchTicket;
      const items = floor2.search(parameters);
      if (disposed || overlay !== current || ticket !== searchTicket) return;
      results.replaceChildren();
      if (!items.length)
        node("p", results, "Ничего не найдено", "venue-search-empty");
      items.forEach(resultRow);
    }
    async function home() {
      const ticket = ++searchTicket;
      results.replaceChildren();
      const chips = node("div", results, null, "venue-category-grid");
      for (const [id, title] of info.categories)
        labelButton(chips, title, categoryIcons[id], () =>
          query({ category: id }),
        );
      if (engine.settings.history.length) {
        node("p", results, "История", "venue-history-title");
        for (const title of engine.settings.history) {
          if (disposed || overlay !== current || ticket !== searchTicket)
            return;
          const item = floor2.resolvePoi(title);
          if (item) resultRow(item);
        }
      }
    }
    on(
      input,
      "input",
      safe(() => (input.value.trim() ? query({ query: input.value }) : home())),
    );
    on(input, "keydown", (event) => {
      if (event.key === "Enter") {
        event.preventDefault();
        input.blur();
      }
    });
    await home();
    if (!disposed && overlay === current) input.focus({ preventScroll: true });
  }
  function showPlace(place) {
    const body = openSheet(place.title, false);
    node("p", body, place.sub, "venue-place-sub");
    if (onPickPlace) {
      button(
        body,
        "Выбрать место встречи",
        () => onPickPlace(place),
        "venue-primary",
      );
      return;
    }
    if (engine.state.mode !== "guide") {
      const actions = node("div", body, null, "venue-place-actions");
      button(
        actions,
        "Отсюда",
        async () => {
          closeSheet();
          engine.state.from = place;
          await plan();
        },
        "venue-secondary",
      );
      button(
        actions,
        "Сюда",
        async () => {
          closeSheet();
          engine.state.to = place;
          await plan();
        },
        "venue-primary",
      );
      if (place.key !== "entrance_1") {
        const entrance = floor2.resolvePoi("entrance_1");
        if (entrance) {
          button(
            body,
            "Маршрут от Входа № 1",
            async () => {
              closeSheet();
              engine.state.from = entrance;
              engine.state.to = place;
              await plan();
            },
            "venue-secondary",
          );
        }
      }
    }
  }
  async function plan() {
    const state = engine.state,
      ticket = ++engine.planSequence;
    state.mode = "plan";
    state.routes = [];
    state.active = 0;
    state.expanded = false;
    state.message = !state.to
      ? "Выберите, куда идти: поиск или точка на карте → «Сюда»"
      : !state.from
        ? "Укажите, откуда идти: поиск, карта → «Отсюда» или «От Входа № 1»"
        : "Строим маршрут…";
    engine.notify();
    if (!state.from || !state.to) {
      if (state.to)
        map.focus(
          state.to.x,
          state.to.y,
          freeRect(),
          Math.max(map.vp.scale, 8 / map.density),
        );
      return;
    }
    try {
      const routes = floor2.plan({
        from: state.from.key,
        to: state.to.key,
        accessible: engine.settings.accessible,
      });
      if (ticket !== engine.planSequence || state.mode !== "plan") return;
      state.routes = routes;
      state.message = routes.length
        ? ""
        : "Маршрут не найден (проход перекрыт или не распознан на плане)";
      engine.notify();
      if (routes.length && !disposed)
        requestAnimationFrame(() => {
          if (!disposed) fitRoute();
        });
    } catch (error) {
      if (ticket === engine.planSequence) {
        state.message = "Ошибка построения маршрута. Повторите попытку.";
        engine.notify();
        toast(error.message);
      }
    }
  }
  function fillPlan() {
    const state = engine.state;
    planFrom.textContent = "Откуда: " + (state.from?.title || "не выбрано");
    planTo.textContent = "Куда: " + (state.to?.title || "не выбрано") + " ▾";
    accessible.classList.toggle("selected", engine.settings.accessible);
    accessible.setAttribute("aria-pressed", String(engine.settings.accessible));
    go.disabled = !state.routes.length;
    cards.replaceChildren();
    steps.replaceChildren();
    if (!state.routes.length) {
      const missing = node("div", cards, null, "venue-route-message");
      node("p", missing, state.message);
      if (!state.to || !state.from) {
        button(
          missing,
          state.to ? "Выбрать, откуда" : "Выбрать, куда",
          () => openSearch(Boolean(state.to)),
          "venue-primary",
        );
        if (state.to && !state.from && state.to.key !== "entrance_1") {
          const entrance = floor2.resolvePoi("entrance_1");
          if (entrance) {
            button(
              missing,
              "От Входа № 1",
              async () => {
                engine.state.from = entrance;
                await plan();
              },
              "venue-secondary",
            );
          }
        }
      } else if (!state.message.includes("Строим"))
        button(missing, "Повторить", plan, "venue-secondary");
      planInfo.hidden = true;
      return;
    }
    state.routes.forEach((route, index) => {
      const card = button(
        cards,
        `${route.label}, ${fmtMin(route.time)}, ${fmtDist(route.walk)}`,
        () => selectRoute(index),
        "venue-route-card" + (index === state.active ? " selected" : ""),
      );
      card.setAttribute("aria-pressed", String(index === state.active));
      card.replaceChildren();
      node("span", card, route.label, "venue-card-label");
      node("strong", card, fmtMin(route.time), "venue-card-time");
      node("span", card, fmtDist(route.walk), "venue-card-dist");
      node("small", card, "без смены этажа", "venue-card-via");
    });
    const route = state.routes[state.active],
      turns = route.maneuvers.filter(
        (m) => !["START", "FINISH"].includes(m.type),
      ).length;
    planInfo.hidden = false;
    const contextPrefix = activeRouteContext ? `${activeRouteContext} · ` : "";
    planInfo.textContent =
      contextPrefix +
      (route.unreachable
        ? "Прямого прохода нет — маршрут ведёт как можно ближе"
        : (engine.settings.accessible ? "Без лестниц и эскалаторов · " : "") +
          (turns
            ? `${turns} ${plural(turns, "манёвр", "манёвра", "манёвров")}`
            : "по прямой") +
          " · ↑ по шагам");
    planInfo.classList.toggle("warning", route.unreachable);
    node("h3", steps, "Маршрут по шагам");
    let previous = 0;
    route.maneuvers.forEach((m) => {
      if (m.type === "START") return;
      const row = button(
        steps,
        m.text,
        () => {
          setExpanded(false);
          map.focus(
            m.x,
            m.y,
            freeRect(),
            Math.max(map.vp.scale, 10 / map.density),
          );
        },
        "venue-step",
      );
      row.replaceChildren();
      icon(row, m.icon || "ya_straight");
      const col = node("span", row, null, "venue-step-text");
      node(
        "span",
        col,
        m.type === "FINISH" ? "Прибытие · " + state.to.title : m.text,
      );
      const hint = m.type === "FINISH" ? "" : m.hint;
      if (hint) node("small", col, hint);
      node("small", row, fmtDist(Math.max(1, m.s - previous)));
      previous = m.s;
    });
  }
  function selectRoute(index) {
    engine.state.active = index;
    engine.notify();
  }
  function fitRoute() {
    const route = engine.state.routes[engine.state.active];
    if (!route) return;
    const legs = route.legs.filter((l) => l.floor === 2);
    const xs = legs.flatMap((l) => l.xs),
      ys = legs.flatMap((l) => l.ys);
    if (!xs.length) return;
    map.fit(
      [
        Math.min(...xs) - 10,
        Math.min(...ys) - 10,
        Math.max(...xs) + 10,
        Math.max(...ys) + 10,
      ],
      freeRect(),
    );
  }
  async function startGuidance() {
    const state = engine.state;
    if (!state.routes.length || state.mode !== "plan") return;
    state.mode = "guide";
    state.expanded = false;
    voice.setNativeRoute(
      state.routes[state.active],
      state.from.key,
      state.to.key,
    );
    engine.remember(state.to);
    engine.notify();
  }
  function updateEta() {
    const route = engine.state.routes[engine.state.active];
    if (!route) return;
    etaDistance.textContent = fmtDist(route.walk);
    etaArrival.textContent = arrival(route.time);
    etaMinutes.textContent = fmtMin(route.time);
  }
  function closePlan() {
    engine.planSequence++;
    activeRouteContext = "";
    engine.state.mode = "browse";
    engine.state.routes = [];
    engine.state.from = engine.state.to = null;
    engine.state.expanded = false;
    map.focusedPoi = null;
    voice.stop();
    engine.notify();
  }
  function askFinish() {
    const body = openSheet("Завершить маршрут?");
    button(
      body,
      "Да, завершить",
      () => {
        closeSheet();
        closePlan();
      },
      "venue-danger",
    );
    button(body, "Продолжить", closeSheet, "venue-secondary");
  }
  function cycleVoice() {
    const mode = (voice.mode + 2) % 3;
    engine.settings.voice = mode;
    engine.save();
    voice.setSettings({ mode });
    toast(soundLabels[mode]);
  }
  function openSettings() {
    if (!info) return;
    const body = openSheet("Настройки"),
      heading = (text) => node("h3", body, text, "venue-setting-heading"),
      note = (text) => node("p", body, text, "venue-note");
    const segmented = (labels, selected, change) => {
      const row = node("div", body, null, "venue-segmented");
      labels.forEach((text, index) => {
        const control = button(row, text, async () => {
          row.querySelectorAll("button").forEach((el, i) => {
            el.classList.toggle("selected", i === index);
            el.setAttribute("aria-pressed", String(i === index));
          });
          await change(index);
        });
        control.classList.toggle("selected", selected === index);
        control.setAttribute("aria-pressed", String(selected === index));
      });
    };
    const toggle = (text, checked, change) => {
      const row = node("label", body, null, "venue-switch-row");
      node("span", row, text);
      const control = node("input", row);
      control.type = "checkbox";
      control.checked = checked;
      on(
        control,
        "change",
        safe(() => change(control.checked)),
      );
    };
    heading("Голосовые подсказки");
    segmented(["Выкл", "Важные", "Все"], voice.mode, async (mode) => {
      engine.settings.voice = mode;
      engine.save();
      voice.setSettings({ mode });
    });
    toggle(
      "Без лестниц и эскалаторов (маломобильным)",
      engine.settings.accessible,
      async (checked) => {
        engine.settings.accessible = checked;
        engine.save();
        engine.notify();
        if (engine.state.mode === "plan") await plan();
      },
    );
    note(
      "Сириус.Биотех 2027 · 2 этаж НТУ «Сириус». Залы, стенды партнёров и сервисные зоны площадки.",
    );
  }
  return dispose;
}
function plural(n, a, b, c) {
  const m = n % 10,
    h = n % 100;
  return m === 1 && h !== 11
    ? a
    : m >= 2 && m <= 4 && (h < 10 || h >= 20)
      ? b
      : c;
}
