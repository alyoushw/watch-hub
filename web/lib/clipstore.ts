// The goal clips and match summaries the server has found, kept as "last known good": a later source answer that is
// empty, partial, rate-limited or down NEVER removes a clip already found. Persisted to a file (survives a restart when
// DATA_DIR is on a disk) and, when FIREBASE_SERVICE_ACCOUNT is set on the server, to Firestore (survives a redeploy).
// Pure logic first (tested in clipstore_test.ts), then the storage.

export type ClipItem = {
  id: string; platform: "x" | "yt"; kind: string; title: string; thumb: string | null; slug: string; home: string; away: string;
  at: number | null; date: string | null; source?: string; team?: string; commentator?: string | null; video?: string[]; nth?: number;
  firstSeen?: number; lastSeen?: number; verified?: number;
  /** ESPN's match id and league, once tied; the goal it shows (its order in the match, minute, scorer). */
  matchId?: string; league?: string; goalIdx?: number; goalMinute?: string; player?: string;
  /** The clubs as the source wrote them (APIs in English). */
  enHome?: string; enAway?: string;
  /** Direct link check: "ok", "renewed" or "bad" (kept either way), and when. */
  linkState?: string; checkedAt?: number;
};

export const clipKey = (c: { platform: string; id: string }) => `${c.platform}:${c.id}`;

/**
 * Merges fresh items into the stored ones. Returns how many were added / updated. Rules:
 * - nothing stored is ever removed here;
 * - a stored item keeps its fields when the fresh one lacks them (a null / empty value never replaces a good one);
 * - a fresh playable link replaces an old one (that is how an expired link is renewed).
 */
export function mergeClips(store: Map<string, ClipItem>, fresh: ClipItem[], now = Date.now()): { added: number; updated: number } {
  let added = 0, updated = 0;
  for (const f of fresh) {
    const k = clipKey(f);
    const o = store.get(k);
    if (!o) { store.set(k, { ...f, firstSeen: now, lastSeen: now, verified: now }); added++; continue; }
    const m: ClipItem = { ...o, lastSeen: now, verified: now };
    let changed = false;
    for (const field of ["kind", "title", "thumb", "slug", "home", "away", "at", "date", "source", "team", "commentator", "matchId", "league", "goalMinute", "player", "enHome", "enAway", "linkState", "checkedAt"] as const) {
      const v = (f as any)[field];
      if (v !== undefined && v !== null && v !== "" && v !== (o as any)[field]) { (m as any)[field] = v; changed = true; }
    }
    if (f.video && f.video.length && JSON.stringify(f.video) !== JSON.stringify(o.video)) { m.video = f.video; changed = true; }
    if (f.nth && f.nth !== o.nth) { m.nth = f.nth; changed = true; }
    // A goal tie is set once: a later answer without one never removes it.
    if (f.goalIdx != null && o.goalIdx == null) { m.goalIdx = f.goalIdx; changed = true; }
    store.set(k, m);
    if (changed) updated++;
  }
  return { added, updated };
}

/** Drops items whose own time (or listing date) is older than [days]; items without any time are kept. */
export function prune(store: Map<string, ClipItem>, days = 45, now = Date.now()): number {
  let n = 0;
  for (const [k, c] of store) {
    const t = c.at ?? (c.date ? Date.parse(c.date) : null) ?? c.firstSeen ?? now;
    if (now - t > days * 86400_000) { store.delete(k); n++; }
  }
  return n;
}

// ---- Persistence ----
const DIR = Deno.env.get("DATA_DIR") ?? "/tmp/watchhub-data";
const FILE = `${DIR}/clips-store.json`;
export const storeLog: string[] = [];
export function note(s: string) { storeLog.unshift(new Date().toISOString().slice(11, 19) + " " + s); if (storeLog.length > 200) storeLog.pop(); }

export async function loadFile(store: Map<string, ClipItem>): Promise<number> {
  try {
    const arr = JSON.parse(await Deno.readTextFile(FILE)) as ClipItem[];
    mergeClips(store, arr, Date.now());
    return arr.length;
  } catch { return 0; }
}
let writing = false, again = false;
export async function saveFile(store: Map<string, ClipItem>) {
  if (writing) { again = true; return; }   // one write at a time (no two updates racing on the file)
  writing = true;
  try {
    await Deno.mkdir(DIR, { recursive: true });
    const tmp = FILE + ".tmp";
    await Deno.writeTextFile(tmp, JSON.stringify([...store.values()]));
    await Deno.rename(tmp, FILE);
  } catch (e) { note("file save failed: " + String(e).slice(0, 80)); }
  writing = false;
  if (again) { again = false; await saveFile(store); }
}

// ---- Firestore (optional, free tier): one document holding the store, written with a service account. ----
const SA = (() => { try { const j = JSON.parse(Deno.env.get("FIREBASE_SERVICE_ACCOUNT") ?? ""); return j?.private_key ? j : null; } catch { return null; } })();
export const remoteEnabled = !!SA;
const b64u = (b: ArrayBuffer | string) => btoa(typeof b === "string" ? b : String.fromCharCode(...new Uint8Array(b))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
let token: { v: string; exp: number } | null = null;
async function accessToken(): Promise<string | null> {
  if (!SA) return null;
  if (token && token.exp > Date.now() + 60_000) return token.v;
  try {
    const now = Math.floor(Date.now() / 1000);
    const head = b64u(JSON.stringify({ alg: "RS256", typ: "JWT" }));
    const body = b64u(JSON.stringify({ iss: SA.client_email, scope: "https://www.googleapis.com/auth/datastore", aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3300 }));
    const pem = String(SA.private_key).replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
    const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
    const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
    const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${head}.${body}`));
    const r = await fetch("https://oauth2.googleapis.com/token", {
      method: "POST", headers: { "content-type": "application/x-www-form-urlencoded" },
      body: `grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=${head}.${body}.${b64u(sig)}`,
    });
    const j = await r.json();
    if (!j.access_token) { note("firestore token refused"); return null; }
    token = { v: j.access_token, exp: Date.now() + (j.expires_in ?? 3300) * 1000 };
    return token.v;
  } catch (e) { note("firestore token failed: " + String(e).slice(0, 60)); return null; }
}
const DOC = () => `https://firestore.googleapis.com/v1/projects/${SA?.project_id}/databases/(default)/documents/serverCache/clips`;
export async function loadRemote(store: Map<string, ClipItem>): Promise<number> {
  const t = await accessToken(); if (!t) return 0;
  try {
    const r = await fetch(DOC(), { headers: { authorization: `Bearer ${t}` } });
    if (!r.ok) { if (r.status !== 404) note("firestore read HTTP " + r.status); return 0; }
    const arr = JSON.parse((await r.json())?.fields?.json?.stringValue ?? "[]") as ClipItem[];
    mergeClips(store, arr, Date.now());
    return arr.length;
  } catch (e) { note("firestore read failed: " + String(e).slice(0, 60)); return 0; }
}
export async function saveRemote(store: Map<string, ClipItem>) {
  const t = await accessToken(); if (!t) return;
  try {
    // A document holds up to ~1 MB: the oldest go first when it would not fit (they are also in the app's own store).
    let arr = [...store.values()].sort((a, b) => (b.at ?? b.firstSeen ?? 0) - (a.at ?? a.firstSeen ?? 0));
    let s = JSON.stringify(arr);
    while (s.length > 950_000 && arr.length > 10) { arr = arr.slice(0, Math.floor(arr.length * 0.9)); s = JSON.stringify(arr); }
    const r = await fetch(DOC() + "?updateMask.fieldPaths=json", {
      method: "PATCH", headers: { authorization: `Bearer ${t}`, "content-type": "application/json" },
      body: JSON.stringify({ fields: { json: { stringValue: s } } }),
    });
    if (!r.ok) note("firestore write HTTP " + r.status);
  } catch (e) { note("firestore write failed: " + String(e).slice(0, 60)); }
}

/** A small named document next to the store (Firestore when set up, else a file): e.g. which sources are switched off. */
export async function saveDoc(name: string, value: unknown) {
  try { await Deno.mkdir(DIR, { recursive: true }); await Deno.writeTextFile(`${DIR}/${name}.json`, JSON.stringify(value)); } catch (_e) { /* file is a fallback */ }
  const t = await accessToken(); if (!t) return;
  await fetch(`https://firestore.googleapis.com/v1/projects/${SA?.project_id}/databases/(default)/documents/serverCache/${name}?updateMask.fieldPaths=json`, {
    method: "PATCH", headers: { authorization: `Bearer ${t}`, "content-type": "application/json" }, body: JSON.stringify({ fields: { json: { stringValue: JSON.stringify(value) } } }),
  }).catch(() => null);
}
export async function loadDoc(name: string): Promise<unknown> {
  const t = await accessToken();
  if (t) {
    const r = await fetch(`https://firestore.googleapis.com/v1/projects/${SA?.project_id}/databases/(default)/documents/serverCache/${name}`, { headers: { authorization: `Bearer ${t}` } }).catch(() => null);
    if (r?.ok) { const j = await r.json(); return JSON.parse(j?.fields?.json?.stringValue ?? "null"); }
  }
  try { return JSON.parse(await Deno.readTextFile(`${DIR}/${name}.json`)); } catch { return null; }
}
