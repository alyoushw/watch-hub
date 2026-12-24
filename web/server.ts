// Watch Hub (web): serves the app from ./public and proxies the user's Xtream Codes server.
//
// Browsers on an https page cannot reach most Xtream servers (plain http, no CORS), so the
// page sends those requests through /proxy?url=… . HLS playlists are rewritten so every
// segment also goes through the proxy. Runs on Deno anywhere (Render, Docker, your own machine).
//
// Optional environment variables:
//   PROXY_KEY    a password the page must send (set it in the app's settings too)
//   PROXY_HOSTS  comma-separated hosts the proxy may reach, e.g. "example.com:8080"
import { handleSources, type MediaSession } from "./sources.ts";
import { handleRemux } from "./remux.ts";
import { serveDir } from "jsr:@std/http@1.0.10/file-server";

const PROXY_KEY = Deno.env.get("PROXY_KEY") ?? "";
const PROXY_HOSTS = [Deno.env.get("PROXY_HOSTS"), Deno.env.get("PROXY_EXTRA_HOSTS")].filter(Boolean).join(",")
  .split(",").map((h) => {
    const value = h.trim().toLowerCase();
    if (!value) return "";
    try { return new URL(value.includes("://") ? value : `http://${value}`).host; } catch { return value; }
  }).filter(Boolean);
const PUBLIC_DIR = new URL("./public", import.meta.url).pathname;

const CORS: Record<string, string> = {
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "GET, HEAD, POST, OPTIONS",
  "access-control-allow-headers": "range, if-range, content-type",
  "access-control-expose-headers": "content-length, content-range, accept-ranges, content-type",
};
const VIDEO_TYPES: Record<string, string> = {
  mp4: "video/mp4",
  m4v: "video/mp4",
  mov: "video/quicktime",
  mkv: "video/x-matroska",
  ts: "video/mp2t",
  avi: "video/x-msvideo",
};
const PASS_HEADERS = ["content-type", "content-length", "content-range", "accept-ranges", "last-modified", "etag"];

function fail(status: number, message: string): Response {
  return new Response(message, { status, headers: { ...CORS, "content-type": "text/plain; charset=utf-8" } });
}

async function proxy(req: Request, self: URL, session?: MediaSession): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
  if (PROXY_KEY && self.searchParams.get("key") !== PROXY_KEY) return fail(401, "wrong proxy key");

  let target: URL;
  try {
    target = new URL(self.searchParams.get("url") ?? "");
  } catch {
    return fail(400, "missing or bad url");
  }
  if (target.protocol !== "http:" && target.protocol !== "https:") return fail(400, "only http(s)");
  if (PROXY_HOSTS.length && !PROXY_HOSTS.includes(target.host.toLowerCase()) &&
    !PROXY_HOSTS.includes(target.hostname.toLowerCase())) {
    console.warn("WATCHHUB_PROXY_DENIED_HOST", target.host);
    return fail(403, "host not allowed");
  }

  const headers = new Headers({ "user-agent": self.searchParams.get("user_agent") || "Mozilla/5.0 (WatchHub web)" });
  const referrer = self.searchParams.get("referrer");
  if (referrer) headers.set("referer", referrer);
  const range = req.headers.get("range");
  if (range) headers.set("range", range);
  const ifRange = req.headers.get("if-range");
  if (ifRange) headers.set("if-range", ifRange);

  let upstream: Response;
  try {
    if (session) {
      let address = target;
      for (let redirects = 0; ; redirects++) {
        const providerHeaders = new Headers(headers);
        if (session.headers["User-Agent"]) providerHeaders.set("user-agent", session.headers["User-Agent"]);
        if (address.host === session.host) for (const [name, value] of Object.entries(session.headers)) providerHeaders.set(name, value);
        upstream = await fetch(address, { method: req.method === "HEAD" ? "HEAD" : "GET", headers: providerHeaders, redirect: "manual", signal: req.signal });
        const location = upstream.headers.get("location");
        if (![301,302,303,307,308].includes(upstream.status) || !location) break;
        await upstream.body?.cancel();
        if (redirects >= 5) return fail(502, "too many redirects");
        address = new URL(location, address);
        if (!/^https?:$/.test(address.protocol) || PROXY_HOSTS.length && !PROXY_HOSTS.includes(address.host.toLowerCase()) && !PROXY_HOSTS.includes(address.hostname.toLowerCase())) return fail(403, "host not allowed");
      }
    } else upstream = await fetch(target, { method: req.method === "HEAD" ? "HEAD" : "GET", headers, redirect: "follow", signal: req.signal });
  } catch (e) {
    return fail(502, `could not reach server: ${e instanceof Error ? e.message : e}`);
  }

  if (upstream.status === 403) console.warn("WATCHHUB_PROXY_UPSTREAM_403", target.host);
  const out = new Headers(CORS);
  for (const h of PASS_HEADERS) {
    const v = upstream.headers.get(h);
    if (v) out.set(h, v);
  }
  // Some panels (4U) send "accept-ranges: 0-<size>"; Safari only trusts "bytes".
  if (out.has("accept-ranges") || out.has("content-range")) out.set("accept-ranges", "bytes");

  const finalUrl = upstream.url || target.href;
  const type = upstream.headers.get("content-type") ?? "";
  // Safari will not play an MP4 sent as "application/octet-stream", which many panels do.
  if (!type || /octet-stream|text\/plain/i.test(type)) {
    const ext = target.pathname.split(".").pop()?.toLowerCase() ?? "";
    const named = VIDEO_TYPES[ext];
    if (named) out.set("content-type", named);
  }
  // Video never goes through this server (the free plan's 5 GB a month lasts a couple of hours of viewing):
  // streams play in VLC or the Android app straight from their provider. Only small things pass (catalogues, JSON).
  const length = Number(upstream.headers.get("content-length") ?? 0);
  if (/^(video|audio)\//i.test(type) || /mpegurl|mp2t/i.test(type) || /octet-stream/i.test(type) && !/\.(php|json|xml|txt)$/i.test(new URL(finalUrl).pathname) ||
    /\.(m3u8?|ts|mp4|mkv|avi|mov|webm|m4s|aac|mp3)$/i.test(new URL(finalUrl).pathname) || length > 25 * 1024 * 1024) {
    await upstream.body?.cancel().catch(() => {});
    return fail(403, "الفيديو ما يمر على السيرفر. افتحه في VLC أو من تطبيق أندرويد.");
  }
  if (req.method === "HEAD") return new Response(null, { status: upstream.status, headers: out });
  if (/mpegurl/i.test(type) || /\.m3u8?(\?|$)/i.test(new URL(finalUrl).pathname) || session && /\.txt$/i.test(new URL(finalUrl).pathname)) {
    if (!upstream.ok) return new Response(upstream.body, { status: upstream.status, headers: out });
    const reader = upstream.body?.getReader(); if (!reader) return fail(502, "empty playlist");
    const decoder = new TextDecoder(); let text = "", size = 0;
    try { while (true) { const { value, done } = await reader.read(); if (done) break; size += value.length; if (size > 2 * 1024 * 1024) return fail(502, "playlist too large"); text += decoder.decode(value, { stream: true }); } text += decoder.decode(); }
    finally { await reader.cancel().catch(() => {}); }
    if (!text.trimStart().startsWith("#EXTM3U")) return fail(502, "invalid playlist");
    out.delete("content-length");
    out.set("content-type", "application/vnd.apple.mpegurl");
    out.set("cache-control", "no-store");
    return new Response(rewritePlaylist(text, finalUrl, self, session), { status: upstream.status, headers: out });
  }
  return new Response(upstream.body, { status: upstream.status, headers: out });
}

// ---------- API-Football behind the server (the key lives only in the FOOTBALL_API_KEY environment variable) ----------
// The app asks this server, never API-Football itself, so the key is not in the app or the repository. Answers are kept
// (a shared cache), identical requests in flight are joined, and a daily budget stops it before the plan's limit.
const FOOTBALL_KEY = Deno.env.get("FOOTBALL_API_KEY") ?? "";
const FOOTBALL_DAILY = Number(Deno.env.get("FOOTBALL_DAILY_LIMIT") ?? "90");
const FOOTBALL_PATHS: Record<string, number> = {   // allowed path → minutes kept
  "fixtures": 5, "fixtures/lineups": 3, "fixtures/events": 1, "fixtures/statistics": 1, "fixtures/players": 2, "fixtures/headtohead": 1440,
  "standings": 30, "injuries": 30, "predictions": 360, "players/topscorers": 60, "players/topassists": 60, "players/squads": 360,
  "teams": 720, "coachs": 720, "leagues": 720,
};
const FOOTBALL_PARAMS = new Set(["id", "date", "league", "season", "team", "live", "fixture", "h2h", "last", "next", "timezone", "from", "to", "status"]);
let footballDay = "";
let footballUsed = 0;
const footballCache = new Map<string, { at: number; ttl: number; status: number; body: string }>();
const footballFlight = new Map<string, Promise<{ status: number; body: string }>>();

function footballBudgetLeft(): number {
  const today = new Date().toISOString().slice(0, 10);
  if (today !== footballDay) { footballDay = today; footballUsed = 0; }
  return Math.max(0, FOOTBALL_DAILY - footballUsed);
}


// ---- TV channels per match (Yallakora's public match centre), shared cache, refreshed at most every 15 minutes ----
// tour/state/hs/as/status/path: the competition, "pre"/"in"/"post", the score, the status text and the match page, so the app can
// show a match of the user's club that the main feed does not have (any competition: Saudi Super Cup, friendlies…).
type TvRow = { id: string; home: string; away: string; kickoff: number; channels: string[]; tour?: string; state?: string; hs?: string; as?: string; status?: string; path?: string };
const tvCache = new Map<string, { at: number; rows: TvRow[] }>();
function cairoToUtc(day: string, hm: string): number {
  const [y, mo, d] = day.split("-").map(Number); const [h, mi] = hm.split(":").map(Number);
  const guess = Date.UTC(y, mo - 1, d, h, mi);
  const parts = new Intl.DateTimeFormat("en-US", { timeZone: "Africa/Cairo", hourCycle: "h23", year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit" }).formatToParts(new Date(guess));
  const g = (t: string) => Number(parts.find((x) => x.type === t)!.value);
  return guess - (Date.UTC(g("year"), g("month") - 1, g("day"), g("hour"), g("minute")) - guess);
}

// ---- Kooora's daily "match schedule + channels + commentators" article (also covers Thmanyah matches) ----
type KoRow = { home: string; away: string; kickoff: number; items: { channel: string; commentator: string }[] };
let koCache: { at: number; byDate: Record<string, KoRow[]> } | null = null;
const AR_MONTHS: Record<string, number> = { "يناير": 1, "فبراير": 2, "مارس": 3, "أبريل": 4, "إبريل": 4, "ابريل": 4, "مايو": 5, "يونيو": 6, "يوليو": 7, "أغسطس": 8, "اغسطس": 8, "سبتمبر": 9, "أكتوبر": 10, "اكتوبر": 10, "نوفمبر": 11, "ديسمبر": 12 };
const KO_HEADERS = { "user-agent": "WatchHub/1.0 (personal app; cached 15 min)", "accept-language": "ar" };
function koText(html: string): string[] {
  return html.replace(/<script[\s\S]*?<\/script>|<style[\s\S]*?<\/style>/g, "").replace(/<[^>]+>/g, "\n")
    .replace(/&amp;/g, "&").replace(/&nbsp;/g, " ").split("\n").map((x) => x.replace(/\s+/g, " ").trim()).filter(Boolean);
}
function parseKooora(lines: string[], date: string): KoRow[] {
  const rows: KoRow[] = [];
  const timeRe = /^(\d{1,2}):(\d{2}) السعودية/;
  const [y, mo, d] = date.split("-").map(Number);
  const stop = (l: string) => /الجولة|^المباراة$|^الموعد$|^القنوات الناقلة$|^التعليق$|^المعلق$|^المعلقون$|إعلان|قد يعجبك|كووورة|KOOORA/.test(l);
  for (let i = 0; i < lines.length - 1; i++) {
    const m = timeRe.exec(lines[i + 1] || "");
    if (!m || !lines[i].includes(" - ") || stop(lines[i])) continue;
    const [home, away] = lines[i].split(" - ").map((x) => x.trim());
    const items: { channel: string; commentator: string }[] = [];
    let j = i + 2;
    while (j + 1 < lines.length && !timeRe.test(lines[j + 1] || "") && !stop(lines[j]) && !(lines[j].includes(" - ") && timeRe.test(lines[j + 1] || ""))) {
      if (items.length >= 4 || stop(lines[j + 1]) || (lines[j + 1].includes(" - ") && timeRe.test(lines[j + 2] || ""))) break;
      items.push({ channel: lines[j], commentator: lines[j + 1] }); j += 2;
    }
    // kick-off is printed in Saudi time (UTC+3)
    rows.push({ home, away, kickoff: Date.UTC(y, mo - 1, d, Number(m[1]) - 3, Number(m[2])), items });
  }
  return rows;
}
async function koooraAll(): Promise<Record<string, KoRow[]>> {
  if (koCache && Date.now() - koCache.at < 15 * 60_000) return koCache.byDate;
  try {
    const home = await (await fetch("https://www.kooora.com/", { headers: KO_HEADERS, signal: AbortSignal.timeout(20_000) })).text();
    const links = new Set<string>();
    for (const m of home.matchAll(/<a class="fco-card" href="([^"]+)"[\s\S]{0,3000}?fco-card__headline-text">([^<]+)</g)) {
      if (m[2].includes("جدول مباريات اليوم")) links.add(m[1]);
    }
    const byDate: Record<string, KoRow[]> = {};
    for (const l of links) {
      const html = await (await fetch(new URL(l, "https://www.kooora.com").toString(), { headers: KO_HEADERS, signal: AbortSignal.timeout(20_000) })).text();
      const lines = koText(html);
      const head = lines.find((x) => x.startsWith("جدول مباريات اليوم") && /\d{4}/.test(x)) || "";
      const dm = head.match(/(\d{1,2}) (\S+) (\d{4})/);
      if (!dm || !AR_MONTHS[dm[2]]) continue;
      const date = `${dm[3]}-${String(AR_MONTHS[dm[2]]).padStart(2, "0")}-${dm[1].padStart(2, "0")}`;
      byDate[date] = parseKooora(lines, date);
    }
    if (!Object.keys(byDate).length) throw new Error("no kooora article");
    koCache = { at: Date.now(), byDate };
    return byDate;
  } catch (_e) {
    return koCache?.byDate ?? {};
  }
}

async function tvDay(url: URL): Promise<Response> {
  const day = url.searchParams.get("date") || "";
  const hdr = { "content-type": "application/json; charset=utf-8", "access-control-allow-origin": "*" };
  if (!/^\d{4}-\d{2}-\d{2}$/.test(day) || Math.abs(Date.parse(day) - Date.now()) > 8 * 86400_000) return new Response(JSON.stringify({ error: "bad date" }), { status: 400, headers: hdr });
  const hit = tvCache.get(day);
  const kooora = [...(await koooraAll())[day] ?? [], ...(await koooraAll())[new Date(Date.parse(day) + 86400_000).toISOString().slice(0, 10)] ?? []];
  if (hit && Date.now() - hit.at < (hit.rows.some((r) => r.state === "in") ? 60_000 : 15 * 60_000)) return new Response(JSON.stringify({ source: "yallakora.com + kooora.com", updated: hit.at, rows: hit.rows, kooora }), { headers: hdr });
  try {
    const [y, m, d] = day.split("-");
    const r = await fetch(`https://www.yallakora.com/matches-center?date=${m}/${d}/${y}`, { headers: { "user-agent": "WatchHub/1.0 (personal app; cached 15 min)", "accept-language": "ar" }, signal: AbortSignal.timeout(20_000) });
    if (!r.ok) throw new Error("HTTP " + r.status);
    const html = await r.text();
    const rows: TvRow[] = [];
    // One block per competition (its name in <h2>), the matches under it.
    for (const block of html.split(/class="[^"]*matchCard matchesList"/).slice(1)) {
      const tour = ((block.match(/<h2>\s*([^<]+?)\s*<\/h2>/) || [])[1] || "").replace(/\s+/g, " ");
      for (const it of block.split("<div liveScoreMatchId=").slice(1)) {
        const id = (it.match(/^"(\d+)"/) || [])[1];
        const names = [...it.matchAll(/<p>([^<]+)<\/p>/g)].map((x) => x[1].replace(/\s+/g, " ").trim()).filter(Boolean);
        const time = (it.match(/class="time"[^>]*>\s*(\d{1,2}:\d{2})/) || [])[1];
        const channels = [...it.matchAll(/class="channel icon-channel">([^<]*)</g)].map((x) => x[1].trim()).filter(Boolean);
        const cls = (it.match(/^"\d+"\s+class="([^"]*)"/) || [])[1] || "";
        const state = /\bfinish\b/.test(cls) ? "post" : /\bnow\b/.test(cls) ? "in" : "pre";
        const sc = [...it.matchAll(/class="score">\s*([^<]*?)\s*</g)].map((x) => x[1]);
        const status = ((it.match(/class="matchStatus">\s*<span>\s*([^<]*?)\s*<\/span>/) || [])[1] || "").trim();
        const path = (it.match(/href="(\/[^"#]*\/match\/\d+\/[^"#]*)/) || [])[1];
        if (id && names.length >= 2 && time) rows.push({ id, home: names[0], away: names[1], kickoff: cairoToUtc(day, time), channels, tour, state, hs: sc[0] ?? "", as: sc[1] ?? "", status, path });
      }
    }
    if (!rows.length) throw new Error("no matches parsed");
    tvCache.set(day, { at: Date.now(), rows });
    return new Response(JSON.stringify({ source: "yallakora.com + kooora.com", updated: Date.now(), rows, kooora }), { headers: hdr });
  } catch (e) {
    if (hit) return new Response(JSON.stringify({ source: "yallakora.com + kooora.com", updated: hit.at, stale: true, rows: hit.rows, kooora }), { headers: hdr });
    if (kooora.length) return new Response(JSON.stringify({ source: "kooora.com", updated: Date.now(), rows: [], kooora }), { headers: hdr });
    return new Response(JSON.stringify({ error: String(e) }), { status: 502, headers: hdr });
  }
}


// ---- Goal clips and match summaries (korascore.net's video list: beIN's own clips on X, official YouTube summaries) ----
import { ClipItem, loadDoc, loadFile, loadRemote, mergeClips, note as storeNote, prune, remoteEnabled, saveDoc, saveFile, saveRemote, storeLog } from "./lib/clipstore.ts";
import { allStats, disabledNames, sfetch, xTimeline, fixtures, goalise, highlightly, hot, probe, runSource, scorebat, setEnabled, stat, tieClips, youtubeChannel, YT_CHANNELS } from "./lib/clipsources.ts";
import type { Fixture } from "./lib/goals.ts";
// The keyed sources: off until their key is set on the server (Render → Environment).
stat("btolat:mbc", "MBC Action (X)"); stat("btolat:adsports", "AD Sports (X)"); stat("highlightly", "Highlightly", "HIGHLIGHTLY_KEY"); stat("goalise", "GOALISE", "GOALISE_TOKEN"); stat("scorebat", "ScoreBat", "SCOREBAT_TOKEN");
// Everything found so far, kept as last-known-good (see lib/clipstore.ts): a source that answers empty or fails removes nothing.
const clipStore = new Map<string, ClipItem>();
const clipSources: Record<string, { ok: boolean; at: number; count: number; error?: string; lastGood?: number }> = {};
function sourceStatus(name: string, ok: boolean, count: number, error?: string) {
  const prev = clipSources[name];
  clipSources[name] = { ok, at: Date.now(), count, ...(error ? { error } : {}), lastGood: ok ? Date.now() : prev?.lastGood };
  const st = stat(name); st.status = ok ? "ok" : "error"; if (ok) { st.lastOk = Date.now(); st.lastError = null; } else st.lastError = error ?? "no data";
  if (!ok) storeNote(`source ${name} unavailable (${error ?? "no data"}); stored items kept`);
}
let storeReady: Promise<void> | null = null;
/** True once the saved clips are read back: nothing is saved before that (a save then would overwrite them with a few). */
let storeLoaded = false;
let remoteTimer: number | undefined;
function ensureStore(): Promise<void> {
  return storeReady ??= (async () => {
    const f = await loadFile(clipStore);
    const r = await loadRemote(clipStore);
    storeNote(`store loaded: ${f} from file, ${r} from firestore (${remoteEnabled ? "on" : "off"}); ${clipStore.size} total`);
    storeLoaded = true;
    const off = await loadDoc("clipSwitches").catch(() => null) as string[] | null;
    for (const n of off ?? (Deno.env.get("CLIPS_DISABLED") ?? "").split(",").filter(Boolean)) setEnabled(n, false);
  })();
}
function saveStore() {
  if (!storeLoaded) { storeNote("save skipped: the saved clips are not read back yet"); return; }
  prune(clipStore);
  saveFile(clipStore);
  if (remoteEnabled && remoteTimer === undefined) remoteTimer = setTimeout(() => { remoteTimer = undefined; saveRemote(clipStore); }, 20_000);
}
let clipsCache: { at: number; items: ClipItem[] } | null = null;
let clipsBusy: Promise<void> | null = null;
// The older pages (about two weeks back) change slowly: read them every 30 minutes.
let clipsOld: { at: number; pages: string[] } | null = null;
let koraPages: { at: number; pages: string[] } | null = null;

// ---- Thmanyah's own goal clips (its official X posts, found through btolat's Saudi league video list) and its YouTube summaries.
// Only official posts are used, shown in X's / YouTube's own player (sharing an official post is what Thmanyah's content guide
// allows); nothing is downloaded.
const thmPage = new Map<string, { tweet: string | null; yt: string | null }>();   // btolat video id -> what it embeds
const thmTweet = new Map<string, { user: string; text: string; at: number; video: string[] } | null>();
/** The playable files X's own embed uses for a post's video (its CDN, video.twimg.com): a 720p MP4, then the adaptive HLS list. */
function xVideo(j: any): string[] {
  const v = (j?.mediaDetails || []).find((m: any) => m?.type === "video")?.video_info?.variants || [];
  const mp4 = v.filter((x: any) => x.content_type === "video/mp4" && x.bitrate).sort((a: any, b: any) => b.bitrate - a.bitrate);
  const best = mp4.find((x: any) => x.bitrate <= 2_500_000) || mp4[mp4.length - 1];
  const hls = v.find((x: any) => x.content_type === "application/x-mpegURL");
  return [best?.url, hls?.url].filter((u: unknown): u is string => typeof u === "string" && u.startsWith("https://video.twimg.com/"));
}
async function xPost(id: string): Promise<{ user: string; text: string; at: number; video: string[] } | null> {
  if (thmTweet.has(id)) return thmTweet.get(id)!;
  // X's public embed data for one post (what the official embed reads): who posted it, its words, when, its video files.
  const j = await fetch(`https://cdn.syndication.twimg.com/tweet-result?id=${id}&lang=ar&token=4`, { headers: UA_HDR, signal: AbortSignal.timeout(15_000) }).then((r) => r.ok ? r.json() : null).catch(() => null);
  const v = j ? { user: String(j.user?.screen_name || ""), text: String(j.text || ""), at: Date.parse(j.created_at), video: xVideo(j) } : null;
  if (v || thmTweet.size > 3000) thmTweet.set(id, v);
  return v;
}
/** «ثالث أهداف الهلال» / «الهدف الثاني للأهلي» / «هدف التعاون الأول»: which of the club's goals this is (0 when not said). */
function goalNumber(plain: string): number {
  if (!/هدف|اهداف/.test(plain)) return 0;
  const w = ["اول", "ثاني", "ثالث", "رابع", "خامس", "سادس", "سابع"];
  // Only an ordinal tied to the word goal: «ثالث اهداف», «الهدف الثالث», «هدف التعاون الاول» (not «الشوط الاول»).
  const o = "(اول|ثاني|ثالث|رابع|خامس|سادس|سابع)";
  const m = plain.match(new RegExp(`(?:^|\\s)(?:ال)?${o}\\s+(?:ال)?اهداف`)) || plain.match(new RegExp(`(?:^|\\s)الهدف\\s+ال${o}(?:ه)?(?=\\s|$)`))
    || plain.match(new RegExp(`(?:^|\\s)هدف\\s+\\S+\\s+ال${o}(?:ه)?(?=\\s|$)`));
  return m ? w.indexOf(m[1]) + 1 : 0;
}
let thmCache: { at: number; items: ClipItem[] } | null = null;
const UA_HDR = { "user-agent": "WatchHub/1.0 (personal app; cached 75 s)", "accept-language": "ar" };
function arn(s: string) { return s.replace(/ـ/g, "").replace(/[\u064B-\u0652]/g, "").replace(/[أإآ]/g, "ا").replace(/ى/g, "ي").replace(/ة/g, "ه"); }
function clubKey(s: string) { return arn(s).trim().replace(/^ال/, ""); }
/** Which club scored, from the post's words: the conceding club follows «شباك» / «مرمى»; the first other club named scored. */
function scorerSide(text: string, home: string, away: string): string {
  const t = arn(text.replace(/#\S+/g, " ")).replace(/(شباك|مرمى|مرمي)\s+\S+/g, " ");
  const h = clubKey(home), a = clubKey(away);
  const ih = h.length > 2 ? t.indexOf(h) : -1, ia = a.length > 2 ? t.indexOf(a) : -1;
  if (ih < 0 && ia < 0) return "";
  if (ia < 0 || (ih >= 0 && ih < ia)) return "home";
  return "away";
}
async function thmanyahItems(): Promise<ClipItem[]> {
  if (thmCache && Date.now() - thmCache.at < 75_000) return thmCache.items;
  const items: ClipItem[] = [];
  try {
    const list = await fetch("https://www.btolat.com/league/videos/1368/saudi-professional-league", { headers: UA_HDR, signal: AbortSignal.timeout(20_000) }).then((r) => r.ok ? r.text() : "");
    if (!list) throw new Error("btolat gave no answer");
    const cards = [...list.matchAll(/<a href='\/video\/(\d+)'>[\s\S]*?<h3>([^<]*)<\/h3>/g)].map((m) => ({ id: m[1], title: m[2].trim() }));
    let fetched = 0;
    for (const c of cards) {
      if (!thmPage.has(c.id) && fetched < 12) {
        fetched++;
        const page = await fetch("https://www.btolat.com/video/" + c.id, { headers: UA_HDR, signal: AbortSignal.timeout(15_000) }).then((r) => r.ok ? r.text() : "").catch(() => "");
        thmPage.set(c.id, { tweet: (page.match(/Tweet\.html\?id=(\d+)/) || [])[1] || null, yt: (page.match(/youtube\.com\/embed\/([A-Za-z0-9_-]{11})/) || [])[1] || null });
      }
      const e = thmPage.get(c.id); if (!e?.tweet) continue;
      await xPost(e.tweet);
    }
    const seen = new Set<string>();
    for (const [, e] of thmPage) {
      if (!e.tweet || seen.has(e.tweet)) continue; seen.add(e.tweet);
      const tw = thmTweet.get(e.tweet); if (!tw || tw.user.toLowerCase() !== "thmanyahsports") continue;
      const tag = (tw.text.match(/#([^\s#_]+)_([^\s#]+)/) || []);
      const home = tag[1] || "", away = (tag[2] || "").replace(/[\u2066-\u2069]/g, "");
      const plain = arn(tw.text);
      const cancelled = /الغاء|ملغي|يلغي|الفار|VAR/i.test(plain) && !/يحتسب|احتسب/.test(plain);
      // A goal post says it scored; a near miss (the bar, the post) without a goal is not one; a goal ruled out by VAR is not one.
      const scored = /هدف|اهداف|يسجل|سجل|يمنح|يعدل|يعزز/.test(plain);
      const nearMiss = /العارضه|القائم/.test(plain) && !/يسجل|سجل|هدف/.test(plain);
      const kind = !cancelled && scored && !nearMiss ? "goal" : "other";
      const com = (tw.text.match(/بصوت\s+معلّ?ق\s*«?ثمانية»?\s+([^@\n\u2066]+)/) || [])[1]?.trim() || null;
      items.push({ id: e.tweet, platform: "x", kind, title: tw.text.split("\n")[0].trim(), thumb: null, slug: "", home, away, at: tw.at,
        date: new Date(tw.at + 3 * 3600_000).toISOString().slice(0, 10), source: "thmanyah", team: kind === "goal" ? scorerSide(tw.text, home, away) : "", commentator: com,
        video: tw.video, nth: kind === "goal" ? goalNumber(plain) : 0 });
    }
    // Thmanyah's YouTube: «أهداف المباراة: الأهلي ضد التعاون 3-1» / «ملخص المباراة: …» shortly after the match.
    const feed = await fetch("https://www.youtube.com/feeds/videos.xml?channel_id=UCj-2hfXdYPPNcLqcBeW3y8g", { headers: UA_HDR, signal: AbortSignal.timeout(20_000) }).then((r) => r.ok ? r.text() : "").catch(() => "");
    for (const m of feed.matchAll(/<entry>([\s\S]*?)<\/entry>/g)) {
      const title = ((m[1].match(/<title>([^<]*)<\/title>/) || [])[1] || "").replace(/&amp;/g, "&");
      const t = title.match(/^(أهداف|ملخص) المباراة:\s*(.+?)\s+ضد\s+(.+?)\s+\d+\s*-\s*\d+/);
      if (!t) continue;
      const vid = (m[1].match(/<yt:videoId>([^<]+)</) || [])[1]; const pub = Date.parse((m[1].match(/<published>([^<]+)</) || [])[1] || "");
      if (!vid) continue;
      items.push({ id: vid, platform: "yt", kind: t[1] === "أهداف" ? "summary" : "summary2", title, thumb: `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`, slug: "", home: t[2], away: t[3], at: null,
        date: isNaN(pub) ? null : new Date(pub + 3 * 3600_000).toISOString().slice(0, 10), source: "thmanyah" });
    }
    thmCache = { at: Date.now(), items };
  } catch (_e) { return thmCache?.items ?? []; }
  return items;
}

// ---- Match summaries, found on their own (not tied to the goal clips): beIN SPORTS' YouTube channel posts «ملخص مباراة A وB | league».
const YT_SUMMARY_CHANNELS = [{ id: "UCJUCcJUeh0Cz2xyKwkw5Q1w", name: "beIN SPORTS" }];
async function ytSummaryItems(): Promise<ClipItem[]> {
  const out: ClipItem[] = [];
  for (const ch of YT_SUMMARY_CHANNELS) {
    const feed = await fetch(`https://www.youtube.com/feeds/videos.xml?channel_id=${ch.id}`, { headers: UA_HDR, signal: AbortSignal.timeout(20_000) }).then((r) => r.ok ? r.text() : "").catch(() => "");
    if (!feed) { sourceStatus("youtube:" + ch.name, false, 0, "no answer"); continue; }
    let n = 0;
    for (const m of feed.matchAll(/<entry>([\s\S]*?)<\/entry>/g)) {
      const title = ((m[1].match(/<title>([^<]*)<\/title>/) || [])[1] || "").replace(/&amp;/g, "&").trim();
      const t = title.match(/^ملخص(?:\s+و?أهداف)?\s+مباراة\s+(.+?)\s*\|\s*(.+)$/);
      if (!t) continue;
      const vid = (m[1].match(/<yt:videoId>([^<]+)</) || [])[1]; const pub = Date.parse((m[1].match(/<published>([^<]+)</) || [])[1] || "");
      if (!vid || isNaN(pub)) continue;
      // «آرسنال ومانشستر سيتي»: the second club's name starts with «و» right after the space.
      const names = t[1].trim().split(/\s+و(?=\S)/);
      out.push({ id: vid, platform: "yt", kind: "summary", title, thumb: `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`, slug: "", home: names[0]?.trim() ?? "", away: names.slice(1).join(" و").trim(),
        at: pub, date: new Date(pub + 3 * 3600_000).toISOString().slice(0, 10), source: "youtube:" + ch.name });
      n++;
    }
    sourceStatus("youtube:" + ch.name, true, n);
  }
  return out;
}

// ---- beIN's own goal posts on X for the big European leagues, found through btolat's league video lists within minutes of
// the goal (korascore lists only some of them). Only official beIN / Thmanyah posts are used; nothing is re-hosted.
const BT_LEAGUES: { list: string; espn: string }[] = [
  { list: "1204/premier-league", espn: "eng.1" }, { list: "1399/primera", espn: "esp.1" }, { list: "1269/serie-a", espn: "ita.1" },
  { list: "1005/champleague", espn: "uefa.champions" }, { list: "1007/europaleague", espn: "uefa.europa" },
  { list: "1229/playoffs12", espn: "ger.1" }, { list: "1221/ligue-1", espn: "fra.1" }, { list: "1198/fa-cup", espn: "eng.fa" },
  { list: "1199/carling-cup", espn: "eng.league_cup" }, { list: "1397/cup", espn: "esp.copa_del_rey" }, { list: "1264/cup", espn: "ita.coppa_italia" },
  { list: "1226/cup", espn: "ger.dfb_pokal" }, { list: "1218/cup", espn: "fra.coupe_de_france" }, { list: "1022/afc-champions-league", espn: "afc.champions" },
];
const btPage = new Map<string, { tweet: string | null; teams: { en: string; ar: string }[]; thumb: string | null } | null>();
const espnDay = new Map<string, { at: number; games: { id: string; home: string; away: string }[] }>();
const enKey = (s: string) => s.toLowerCase().replace(/[^a-z]/g, "");
async function espnGames(league: string, day: string): Promise<{ id: string; home: string; away: string }[]> {
  const k = league + day; const c = espnDay.get(k);
  if (c && Date.now() - c.at < 10 * 60_000) return c.games;
  const j = await fetch(`https://site.api.espn.com/apis/site/v2/sports/soccer/${league}/scoreboard?dates=${day.replace(/-/g, "")}`, { headers: { "user-agent": "WatchHub/1.0 (personal app; cached 10 min)" }, signal: AbortSignal.timeout(20_000) }).then((r) => r.ok ? r.json() : null).catch(() => null);
  const games = (j?.events || []).map((e: any) => {
    const cs = e?.competitions?.[0]?.competitors || [];
    const n = (side: string) => enKey(cs.find((x: any) => x.homeAway === side)?.team?.displayName || "");
    return { id: String(e.id), home: n("home"), away: n("away") };
  });
  if (j) espnDay.set(k, { at: Date.now(), games });
  return games;
}
const sameEn = (a: string, b: string) => a.length >= 3 && b.length >= 3 && (a === b || a.includes(b) || b.includes(a));
let btCache: { at: number; items: ClipItem[] } | null = null;
const BT_PAGES = Math.max(1, Math.min(8, Number(Deno.env.get("BTOLAT_PAGES") ?? "1")));
const btLast = new Map<string, { at: number; items: ClipItem[] }>();
/** A league's list is read every minute while one of its matches is on or just over, else every 30 minutes (to save data). */
async function btolatBeinItems(hotLeagues: Set<string>): Promise<ClipItem[]> {
  if (btCache && Date.now() - btCache.at < 60_000) return btCache.items;
  const all: ClipItem[] = [];
  for (const lg of BT_LEAGUES) {
    const last = btLast.get(lg.list);
    if (last && !hotLeagues.has(lg.espn) && Date.now() - last.at < 30 * 60_000) { all.push(...last.items); continue; }
    const items: ClipItem[] = [];
    // The first page (15 newest) every time; older pages only when asked (BTOLAT_PAGES, for a catch-up).
    let list = "";
    for (let pg = 1; pg <= BT_PAGES; pg++) list += await sfetch("btolat:bein", "https://www.btolat.com/league/videos/" + lg.list + (pg > 1 ? `?p=${pg}` : ""), { headers: UA_HDR }).then((r) => r.ok ? r.text() : "").catch(() => "");
    const cards = [...list.matchAll(/<a href='\/video\/(\d+)'>[\s\S]*?data-original="([^"]*)"[\s\S]*?<h3>([^<]*)<\/h3>/g)].map((m) => ({ id: m[1], thumb: m[2], title: m[3].trim() }));
    let fetched = 0;
    for (const c of cards) {
      if (!btPage.has(c.id) && fetched < 10 * BT_PAGES) {
        fetched++;
        const page = await sfetch("btolat:bein", "https://www.btolat.com/video/" + c.id, { headers: UA_HDR }).then((r) => r.ok ? r.text() : "").catch(() => "");
        if (!page) continue;
        const teams = [...page.matchAll(/<a href="\/team\/\d+\/([a-z0-9-]+)" itemprop="item"><span itemprop="name">([^<]*)<\/span>/g)].map((t) => ({ en: enKey(t[1]), ar: t[2].trim() }));
        btPage.set(c.id, { tweet: (page.match(/Tweet\.html\?id=(\d+)/) || [])[1] || null, teams, thumb: c.thumb || null });
      }
      const p = btPage.get(c.id); if (!p?.tweet || p.teams.length < 2) continue;
      const tw = await xPost(p.tweet);
      // Only the rights holders' own accounts in the region: beIN, Thmanyah (Saudi league), MBC Action (Bundesliga), AD Sports (Serie A).
      if (!tw || !/^(beinsports|thmanyahsports|mbcaction|adsportstv)$/i.test(tw.user) || !tw.video.length) continue;
      // Home first, as ESPN has the fixture (the page lists the two clubs in no fixed order).
      const day = new Date(tw.at + 3 * 3600_000).toISOString().slice(0, 10);
      const prev = new Date(tw.at + 3 * 3600_000 - 86400_000).toISOString().slice(0, 10);
      const games = [...await espnGames(lg.espn, day), ...await espnGames(lg.espn, prev)];
      let [h, a] = [p.teams[0], p.teams[1]];
      const g = games.find((x) => (sameEn(x.home, h.en) && sameEn(x.away, a.en)) || (sameEn(x.home, a.en) && sameEn(x.away, h.en)));
      if (!g) continue;
      if (sameEn(g.home, a.en) && !sameEn(g.home, h.en)) [h, a] = [a, h];
      const plain = arn(c.title + " " + tw.text);
      const kind = /^(اهداف|ملخص)/.test(arn(c.title)) ? "summary" : /^هدف/.test(arn(c.title)) && !/يحرم|ينقذ|يتصدي|يهدر|الغاء|ملغي/.test(plain) ? "goal" : "other";
      // The club that conceded follows «مرمي» / «شباك»: the other one scored.
      const conc = (arn(c.title).match(/(?:مرمي|شباك)\s+(.+?)(?:\s+ب|\s+في|\s*\(|$)/) || [])[1] || "";
      const team = kind !== "goal" ? "" : conc && clubKey(h.ar).startsWith(clubKey(conc).split(" ")[0]) ? "away" : conc && clubKey(a.ar).startsWith(clubKey(conc).split(" ")[0]) ? "home" : scorerSide(tw.text, h.ar, a.ar);
      items.push({ id: p.tweet, platform: "x", kind, title: tw.text.split("\n")[0].replace(/https:\/\/t\.co\/\S+/g, "").trim() || c.title, thumb: p.thumb, slug: `${h.en}-vs-${a.en}`,
        home: h.ar, away: a.ar, at: tw.at, date: day, source: tw.user.toLowerCase() === "thmanyahsports" ? "thmanyah" : tw.user.toLowerCase() === "mbcaction" ? "btolat:mbc" : tw.user.toLowerCase() === "adsportstv" ? "btolat:adsports" : "btolat:bein", team, video: tw.video, nth: kind === "goal" ? goalNumber(plain) : 0,
        matchId: g.id, league: lg.espn });
    }
    btLast.set(lg.list, { at: Date.now(), items }); all.push(...items);
  }
  btCache = { at: Date.now(), items: all };
  return all;
}

/** Checks a few direct video links per refresh (newest first): a dead X link is renewed from its post; else marked bad (kept). */
async function checkLinks(recent: ClipItem[]): Promise<number> {
  let n = 0, budget = 8;
  for (const c of recent.filter((c) => c.video?.length && (!c.checkedAt || Date.now() - c.checkedAt > 6 * 3600_000)).sort((a, b) => (b.at ?? 0) - (a.at ?? 0))) {
    if (budget-- <= 0) break;
    const ok = await probe(c.source || "korascore", c.video![0]);
    c.checkedAt = Date.now();
    if (ok) { c.linkState = "ok"; continue; }
    if (c.platform === "x") {
      thmTweet.delete(c.id);
      const p = await xPost(c.id);
      if (p?.video.length && p.video[0] !== c.video![0] && await probe(c.source || "korascore", p.video[0])) { c.video = p.video; c.linkState = "renewed"; n++; continue; }
    }
    c.linkState = "bad"; n++;
  }
  return n;
}

// ---- Source panel (owner only: needs CLIPS_ADMIN_KEY; not linked from the app) ----
function adminOk(url: URL) { const k = Deno.env.get("CLIPS_ADMIN_KEY") ?? ""; return k.length >= 8 && url.searchParams.get("key") === k; }
async function clipsAdmin(req: Request, url: URL): Promise<Response> {
  if (!adminOk(url)) return new Response("not found", { status: 404 });
  await ensureStore();
  if (req.method === "POST") {
    const name = url.searchParams.get("src") ?? ""; const on = url.searchParams.get("on") === "1";
    if (name) { setEnabled(name, on); await saveDoc("clipSwitches", disabledNames()); storeNote(`source ${name} ${on ? "on" : "off"}`); }
    return Response.redirect(`${url.origin}/clips/admin?key=${encodeURIComponent(url.searchParams.get("key")!)}`, 303);
  }
  // What each source has in the store (all it ever found, kept), not just its last answer.
  const have: Record<string, { g: number; s: number; tied: number }> = {};
  for (const c of clipStore.values()) {
    const h = have[c.source || "korascore"] ??= { g: 0, s: 0, tied: 0 };
    if (c.kind === "goal") h.g++; else if (c.kind.startsWith("summary")) h.s++;
    if (c.goalIdx != null) h.tied++;
  }
  const rows = allStats().filter((s) => s.name !== "check").map((s) => {
    const h = have[s.name] ?? { g: 0, s: 0, tied: 0 };
    const avg = s.delayN ? Math.round(s.delaySum / s.delayN / 60_000) + " د" : "—";
    const play = s.probed ? Math.round(100 * s.probeOk / s.probed) + "% (" + s.probed + ")" : "—";
    const status = !s.enabled ? "معطّل" : s.status === "no-key" ? "يحتاج مفتاح " + s.needsKey : s.status === "ok" ? "يعمل" : s.status === "backoff" ? "متوقف مؤقتاً" : s.status === "error" ? "خطأ" : s.status;
    const t = (ms: number | null) => ms ? new Date(ms + 3 * 3600_000).toISOString().slice(5, 16).replace("T", " ") : "—";
    const k = encodeURIComponent(url.searchParams.get("key")!);
    return `<tr><td>${s.label}</td><td>${status}</td><td>${h.g}</td><td>${h.s}</td><td>${h.tied}</td><td>${play}</td><td>${avg}</td><td>${s.badLinks}</td><td>${s.requests}</td><td>${s.skippedRegion}</td><td>${t(s.lastOk)}</td><td title="${(s.lastError ?? "").replace(/"/g, "'")}">${s.lastError ? "⚠" : ""}</td>
      <td><form method="post" action="/clips/admin?key=${k}&src=${encodeURIComponent(s.name)}&on=${s.enabled ? 0 : 1}"><button>${s.enabled ? "تعطيل" : "تفعيل"}</button></form></td></tr>`;
  }).join("");
  const html = `<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>مصادر الأهداف</title>
<style>body{font-family:system-ui;background:#111;color:#eee;margin:16px}table{border-collapse:collapse;width:100%;font-size:13px}td,th{border:1px solid #333;padding:6px;text-align:center}th{background:#222}button{padding:4px 10px}</style>
<h2 dir="rtl">مصادر الأهداف والملخصات</h2><p dir="rtl">المخزّن: ${clipStore.size} · الحفظ الدائم: ${remoteEnabled ? "Firestore" : "ملف فقط"}</p>
<div style="overflow-x:auto"><table dir="rtl"><tr><th>المصدر</th><th>الحالة</th><th>أهداف</th><th>ملخصات</th><th>أهداف مربوطة بهدفها</th><th>روابط تعمل</th><th>متوسط التأخر</th><th>روابط معطلة</th><th>طلبات</th><th>محجوب في السعودية</th><th>آخر نجاح</th><th></th><th></th></tr>${rows}</table></div>
<pre dir="ltr" style="font-size:11px;color:#999">${storeLog.slice(0, 40).join("\n")}</pre>`;
  return new Response(html, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" } });
}

/** Per-match view: every goal of the match (from ESPN) with the clips tied to it, and the summaries, with a state each. */
async function clipsForMatch(url: URL): Promise<Response> {
  await ensureStore();
  const id = url.searchParams.get("id") ?? "";
  const list = [...clipStore.values()].filter((c) => c.matchId === id);
  const goals = new Map<number, ClipItem[]>();
  for (const c of list) if (c.kind === "goal" && c.goalIdx != null) (goals.get(c.goalIdx) ?? goals.set(c.goalIdx, []).get(c.goalIdx)!).push(c);
  return new Response(JSON.stringify({ id, goals: Object.fromEntries(goals), summaries: list.filter((c) => c.kind.startsWith("summary")), untied: list.filter((c) => c.kind === "goal" && c.goalIdx == null) }),
    { headers: { "content-type": "application/json; charset=utf-8", "access-control-allow-origin": "*", "cache-control": "no-store" } });
}

// Background search: every minute while a followed match is on or just over (so a goal's clip is found without anyone
// asking), every 10 minutes otherwise. One search on the server for every device.
let lastBg = 0;
setInterval(async () => {
  try {
    const fx = await fixtures(0).catch(() => [] as Fixture[]);
    const every = hot(fx).length ? 60_000 : 10 * 60_000;
    if (Date.now() - lastBg < every - 5_000) return;
    lastBg = Date.now();
    await refreshClips();
  } catch (_e) { /* the next tick tries again */ }
}, 60_000);

/**
 * The clips list for the apps. It never waits for the sources: it answers at once with what is stored and, when that is
 * older than 75 s, starts a refresh in the background (only the very first answer after a start waits, up to 25 s).
 * Before, a request joined a running refresh, and one source that never answered held every request forever.
 */
async function clipsList(): Promise<Response> {
  const hdr = { "content-type": "application/json; charset=utf-8", "access-control-allow-origin": "*" };
  await ensureStore();
  if (!clipsCache || Date.now() - clipsCache.at >= 75_000) {
    const run = refreshClips();
    if (!clipStore.size) await Promise.race([run, new Promise((r) => setTimeout(r, 25_000))]);
  }
  const all = [...clipStore.values()];
  if (!all.length) return new Response(JSON.stringify({ error: "no clips yet", sources: clipSources }), { status: 502, headers: hdr });
  return new Response(JSON.stringify({ source: "korascore.net", updated: clipsCache?.at ?? 0, sources: clipSources, items: all }), { headers: hdr });
}

/** The Saudi accounts read on X (added a few at a time, watching that X does not start refusing the server). */
const SAUDI_X = [{ user: "SPL", label: "دوري روشن (X)" }, { user: "thmanyahsports", label: "ثمانية (X)" }];
for (const u of SAUDI_X) stat("x:" + u.user, u.label);
let saudiRestUntil = 0;

/** When the running refresh started, and how the last ones went (shown in /clips/diag). */
let refreshSince = 0;
const refreshLog: { at: number; ms: number; result: string; steps: Record<string, number> }[] = [];
/** The longest a refresh may hold the lock: after that a new one may start (the slow one still ends on its own). */
const REFRESH_MAX_MS = 150_000;

/** One pass over every source: one at a time, each step timed, a failed or slow step never stops the others. */
function refreshClips(): Promise<void> {
  if (clipsBusy && Date.now() - refreshSince < REFRESH_MAX_MS) return clipsBusy;
  if (clipsBusy) storeNote(`refresh still running after ${Math.round((Date.now() - refreshSince) / 1000)} s: a new one starts`);
  const started = Date.now(); refreshSince = started;
  const steps: Record<string, number> = {};
  const timed = async <T,>(name: string, p: () => Promise<T>): Promise<T> => { const t = Date.now(); try { return await p(); } finally { steps[name] = Date.now() - t; } };
  const run = refreshBody(timed).then(() => "ok", (e) => "failed: " + String(e).slice(0, 80)).then((result) => {
    refreshLog.unshift({ at: started, ms: Date.now() - started, result, steps }); refreshLog.length = Math.min(refreshLog.length, 20);
    clipsCache = { at: Date.now(), items: [] };
    if (refreshSince === started) clipsBusy = null;
  });
  // The lock is let go after REFRESH_MAX_MS even if a step hangs, so the next minute's refresh is not held up.
  clipsBusy = Promise.race([run, new Promise<void>((r) => setTimeout(r, REFRESH_MAX_MS))]);
  return clipsBusy;
}

async function refreshBody(timed: <T>(name: string, p: () => Promise<T>) => Promise<T>): Promise<void> {
  // The saved clips first: a refresh merged into an empty store and saved would overwrite them.
  await ensureStore();
  try {
    const get = (p: string) => sfetch("korascore", "https://korascore.net/videos/" + p, { headers: { "user-agent": "WatchHub/1.0 (personal app; cached 90 s)", "accept-language": "ar" } }).then((r) => r.ok ? r.text() : "").catch(() => "");
    // Fixtures first: what is on now decides how often each list is read (data is limited on the free plan).
    const fx = await timed("espn fixtures", () => fixtures(2).catch(() => [] as Fixture[]));
    const hotFx = hot(fx);
    const busy = hotFx.length > 0;
    const hotLeagues = new Set(hotFx.map((f) => f.league));
    const koraOn = stat("korascore").enabled && (busy || !koraPages || Date.now() - koraPages.at > 10 * 60_000);
    const fresh = koraOn ? await timed("korascore", () => Promise.all(["", "page/2/", "page/3/"].map(get))) : (koraPages?.pages ?? []);
    if (koraOn && fresh.some((h) => h)) koraPages = { at: Date.now(), pages: fresh };
    if (koraOn) sourceStatus("korascore", fresh.some((h) => h), 0, fresh.some((h) => h) ? undefined : "no page answered");
    if (koraOn && (!clipsOld || Date.now() - clipsOld.at > 2 * 3600_000)) {
      const old = await Promise.all([4, 5, 6, 7, 8, 9].map((n) => get(`page/${n}/`)));
      if (old.some((h) => h)) clipsOld = { at: Date.now(), pages: old };
    }
    const pages = stat("korascore").enabled ? [...fresh, ...(clipsOld?.pages ?? [])] : [];
    const seen = new Set<string>(); const items: ClipItem[] = [];
    for (const html of pages) {
      for (const m of html.matchAll(/<a class="ksl-vc" href="https:\/\/korascore\.net\/video\/([^"\/]+)\/">([\s\S]*?)<\/a>/g)) {
        const key = m[1]; if (seen.has(key)) continue; seen.add(key);
        const body = m[2];
        const x = key.match(/^x(\d+)(?:-(.*))?$/);
        const yt = x ? null : key.match(/^([A-Za-z0-9_-]{11})(?:-(.*))?$/);
        if (!x && !yt) continue;
        const id = x ? x[1] : yt![1]; const slug = (x ? x[2] : yt![2]) || "";
        const alts = [...body.matchAll(/<img class="[^"]*" src="[^"]*ksl-logos[^"]*" alt="([^"]*)"/g)].map((a) => a[1]);
        const kindAr = (body.match(/class="ksl-vc-b[^"]*">([^<]*)</) || [])[1] || "";
        // «… يهدر فرصة» / a save / the bar, with no goal in it, is not a goal clip even when the list files it as one.
        const missOnly = /يهدر|اهدار|إهدار|العارضة|القائم|يتصدى|تصدي|ينقذ/.test(m[2]) && !/يسجل|سجّل|سجل|هدف|يضاعف|يدرك|يمنح|يفتتح|يقلص|يعادل|يتقدم/.test((m[2].match(/class="ksl-vc-t">([^<]*)</) || [])[1] || "");
        const kind = missOnly ? "other" : /هدف/.test(kindAr) || slug.endsWith("-goal") ? "goal" : /ملخص/.test(kindAr) || slug.endsWith("-highlights") ? "summary" : /كاملة/.test(kindAr) || slug.endsWith("-full-match") ? "full" : "other";
        const title = ((body.match(/class="ksl-vc-t">([^<]*)</) || [])[1] || "").replace(/&amp;/g, "&").replace(/&quot;/g, '"').replace(/&#0?39;/g, "'").trim();
        const thumb = (body.match(/<img src="([^"]+)"/) || [])[1] || null;
        // An X post id holds its own time (when beIN posted the clip).
        const at = x ? Number((BigInt(id) >> 22n) + 1288834974657n) : null;
        // The listing's own date ("24 نوفمبر 2026"), so a summary is tied to the right meeting of the two clubs.
        const dm = (body.match(/class="ksl-vc-d">(\d{1,2}) (\S+) (\d{4})</) || []);
        let date = dm[1] && AR_MONTHS[dm[2]] ? `${dm[3]}-${String(AR_MONTHS[dm[2]]).padStart(2, "0")}-${dm[1].padStart(2, "0")}` : null;
        if (!date) {
          // Recent ones say «منذ 10 ساعات» / «منذ 5 دقائق» / «منذ يوم»: turn that into a date (Saudi time).
          const rel = (body.match(/class="ksl-vc-d">منذ\s*(\d+)?\s*([^<]*)</) || []);
          if (rel[2] !== undefined) {
            const n = Number(rel[1] || 1); const unit = rel[2];
            const ms = /دقيق|دقائق/.test(unit) ? n * 60_000 : /ساع/.test(unit) ? n * 3600_000 : /يوم|أيام/.test(unit) ? n * 86400_000 : 0;
            date = new Date(Date.now() - ms + 3 * 3600_000).toISOString().slice(0, 10);
          }
        }
        items.push({ id, platform: x ? "x" : "yt", kind, title, thumb, slug: slug.replace(/-(goal|highlights|full-match)$/, ""), home: alts[0] || "", away: alts[1] || "", at, date, source: "korascore" });
      }
    }
    // beIN's goal posts: the same official video files, read a few posts at a time (kept once read).
    const need = items.filter((c) => c.platform === "x" && c.kind === "goal" && !thmTweet.has(c.id)).slice(0, 24);
    await timed("beIN posts", async () => { for (let i = 0; i < need.length; i += 6) await Promise.all(need.slice(i, i + 6).map((c) => xPost(c.id))); });
    for (const c of items) if (c.platform === "x") { const p = thmTweet.get(c.id); if (p?.video.length) c.video = p.video; }
    if (clipSources.korascore) clipSources.korascore.count = items.length;
    const thm = !stat("thmanyah").enabled ? [] : await timed("thmanyah", () => thmanyahItems()).then((x) => { sourceStatus("thmanyah", true, x.length); return x; }).catch((e) => { sourceStatus("thmanyah", false, 0, String(e).slice(0, 60)); return [] as ClipItem[]; });
    const yts = !stat("youtube:beIN SPORTS").enabled ? [] : await timed("youtube summaries", () => ytSummaryItems()).catch((e) => { sourceStatus("youtube", false, 0, String(e).slice(0, 60)); return [] as ClipItem[]; });
    const bts = !stat("btolat:bein").enabled ? [] : await timed("btolat", () => btolatBeinItems(hotLeagues)).then((x) => { sourceStatus("btolat:bein", true, x.length); return x; }).catch((e) => { sourceStatus("btolat:bein", false, 0, String(e).slice(0, 60)); return [] as ClipItem[]; });
    // The new sources: official YouTube channels and the keyed APIs, more often while a match is on or just over.
    const extra: ClipItem[] = [];
    await timed("league channels", async () => { for (const ch of YT_CHANNELS) extra.push(...await runSource("yt:" + ch.name, busy ? 2 * 60_000 : 20 * 60_000, () => youtubeChannel(ch, fx))); });
    extra.push(...await runSource("x:beINSPORTS", busy ? 2 * 60_000 : 15 * 60_000, () => xTimeline("x:beINSPORTS", "beINSPORTS", xPost), "beIN SPORTS (X)"));
    // Saudi accounts (stage 1: the league and Thmanyah): read only while a Saudi match is on or just over, every 3 minutes.
    // X answers too many requests from one address with 429: then the new accounts rest 30 minutes, so beIN above keeps working.
    if (hotFx.some((f) => f.league.startsWith("ksa.")) && Date.now() >= saudiRestUntil) {
      await timed("saudi X", async () => {
        for (const u of SAUDI_X) {
          if (Date.now() < saudiRestUntil) break;
          extra.push(...await runSource("x:" + u.user, 3 * 60_000, () => xTimeline("x:" + u.user, u.user, xPost).catch((e) => {
            if (/429/.test(String(e))) { saudiRestUntil = Date.now() + 30 * 60_000; storeNote(`X: too many requests on @${u.user}; Saudi accounts rest 30 min`); }
            throw e;
          }), u.label));
        }
      });
    }
    extra.push(...await runSource("highlightly", busy ? 15 * 60_000 : 60 * 60_000, () => highlightly(fx)));
    extra.push(...await runSource("goalise", busy ? 5 * 60_000 : 30 * 60_000, () => goalise(fx)));
    extra.push(...await runSource("scorebat", busy ? 10 * 60_000 : 30 * 60_000, () => scorebat(fx)));
    // Older than what the store keeps (a stale timeline's old posts): left out, so they are not added and pruned again every minute.
    const keepFrom = Date.now() - 45 * 86400_000;
    const r = mergeClips(clipStore, [...items, ...thm, ...yts, ...bts, ...extra].filter((c) => {
      const t = c.at ?? (c.date ? Date.parse(c.date) : null);
      return t == null || t >= keepFrom;
    }));
    // Every recent clip tied to its ESPN match and, for a goal clip, to its very goal (never re-tied once tied).
    const recent = [...clipStore.values()].filter((c) => (c.at ?? (c.date ? Date.parse(c.date) : 0)) > Date.now() - 3 * 86400_000);
    const tied = fx.length ? await timed("tie", () => tieClips(recent, fx)).catch((e) => { storeNote("tie failed: " + String(e).slice(0, 60)); return 0; }) : 0;
    // Direct links checked (a real video answer); a dead one is renewed from its official post, else marked, never dropped.
    const relinked = await timed("link check", () => checkLinks(recent));
    if (r.added || r.updated || tied || relinked) { storeNote(`merged: +${r.added} new, ${r.updated} updated, ${tied} tied, ${relinked} relinked, ${clipStore.size} stored`); saveStore(); }
  } catch (e) {
    // Whatever went wrong, the stored clips are still answered.
    storeNote("refresh failed: " + String(e).slice(0, 80));
    throw e;
  }
}

/** Diagnostics: the state of every source and the latest store log (no keys, no secrets). */
async function clipsDiag(): Promise<Response> {
  await ensureStore();
  const byKind: Record<string, number> = {};
  for (const c of clipStore.values()) byKind[c.kind + (c.source ? "/" + c.source : "")] = (byKind[c.kind + (c.source ? "/" + c.source : "")] ?? 0) + 1;
  const refresh = { running: !!clipsBusy, runningFor: clipsBusy ? Math.round((Date.now() - refreshSince) / 1000) : 0, lastDone: clipsCache?.at ?? 0, recent: refreshLog.slice(0, 8) };
  return new Response(JSON.stringify({ version: "clips-5", stored: clipStore.size, byKind, refresh, persistence: { file: true, firestore: remoteEnabled }, sources: clipSources, stats: allStats().map((x) => ({ name: x.name, status: x.status, requests: x.requests, lastOk: x.lastOk, lastError: x.lastError, probed: x.probed, probeOk: x.probeOk,
    goals: x.goals, summaries: x.summaries, tiedGoals: x.tiedGoals, avgDelayMin: x.delayN ? Math.round(x.delaySum / x.delayN / 60_000) : null })), log: storeLog.slice(0, 60) }, null, 1), {
    headers: { "content-type": "application/json; charset=utf-8", "access-control-allow-origin": "*", "cache-control": "no-store" },
  });
}

// ---------- A match the main feed does not have (Yallakora's page + API-Football), for the user's clubs ----------
// /extra/match?id=<Yallakora id>&path=<its page>&date=YYYY-MM-DD&kickoff=<ms>&team=<the club's English name>
// Returns the events, the statistics and the line-ups. API-Football (daily budget) is asked at most every 5 minutes for a match;
// which API-Football fixture it is, is found once (by day, kick-off and club name) and remembered.
const extraCache = new Map<string, { at: number; ttl: number; body: string }>();
const afIdOf = new Map<string, { id: number | null; at: number }>();
async function afJson(path: string, params: Record<string, string>): Promise<any> {
  const u = new URL("http://local/football/" + path);
  for (const [k, v] of Object.entries(params)) u.searchParams.set(k, v);
  try { const r = await footballProxy(u); if (!r.ok) return null; return await r.json(); } catch { return null; }
}
function skel(s: string): string {
  return s.toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/\b(al|el|fc|sc|cf|club|saudi|jeddah|riyadh)\b/g, " ")
    .replace(/[^a-z]/g, "").replace(/[aeiouyw]/g, "");
}
function afSameTeam(a: string, b: string): boolean {
  const x = skel(a), y = skel(b);
  if (x.length < 2 || y.length < 2) return false;
  return x === y || (Math.min(x.length, y.length) >= 4 && (x.includes(y) || y.includes(x)));
}
function stripTags(s: string): string { return s.replace(/<[^>]*>/g, " ").replace(/&nbsp;/g, " ").replace(/\s+/g, " ").trim(); }
async function ykPage(url: string): Promise<string | null> {
  try {
    const r = await fetch(url, { headers: { "user-agent": "WatchHub/1.0 (personal app; cached)", "accept-language": "ar" }, signal: AbortSignal.timeout(20_000) });
    return r.ok ? await r.text() : null;
  } catch { return null; }
}
async function extraMatch(url: URL): Promise<Response> {
  const hdr = { "content-type": "application/json; charset=utf-8", "access-control-allow-origin": "*" };
  const id = url.searchParams.get("id") || "";
  const path = url.searchParams.get("path") || "";
  const date = url.searchParams.get("date") || "";
  const kickoff = Number(url.searchParams.get("kickoff") || "0");
  const team = (url.searchParams.get("team") || "").slice(0, 60);
  if (!/^\d{1,9}$/.test(id) || (path && !/^\/[^\s?#]*\/match\/\d+\//.test(path)) || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return new Response(JSON.stringify({ error: "bad request" }), { status: 400, headers: hdr });
  const hit = extraCache.get(id);
  if (hit && Date.now() - hit.at < hit.ttl) return new Response(hit.body, { headers: hdr });
  const stats: { label: string; home: string; away: string }[] = [];
  const events: { min: string; kind: string; side: string; player: string; other?: string }[] = [];
  let lineups: { side: string; formation: string; players: { n: string; name: string; starter: boolean }[] }[] = [];
  let finished = false;
  // 1) Yallakora: statistics and events from the match page, line-ups from its squad part.
  const page = path ? await ykPage("https://www.yallakora.com" + encodeURI(decodeURI(path))) : null;
  if (page) {
    const st = page.slice(page.indexOf('class="timeline stats"'));
    for (const m of st.slice(0, st.indexOf("</ul>") > 0 ? st.indexOf("</ul>") : 0).matchAll(/<div class="team teamA">\s*([^<]*?)\s*<\/div>\s*<div class="desc">\s*([^<]*?)\s*<\/div>\s*<div class="team teamB">\s*([^<]*?)\s*<\/div>/g)) {
      if (m[2] && m[2] !== "الأهداف") stats.push({ label: m[2], home: m[1], away: m[3] });
    }
    const ev = page.slice(page.indexOf('class="timeline events"'));
    for (const m of ev.slice(0, ev.indexOf("</ul>") > 0 ? ev.indexOf("</ul>") : 0).matchAll(/<li class="(left|right)\s+(\w+)[^"]*">\s*<div class="min">\s*([^<]*?)\s*<\/div>\s*<p class="description">([\s\S]*?)<\/p>/g)) {
      // The page is right-to-left: the home side's events are on the right.
      events.push({ min: m[3], kind: m[2], side: m[1] === "right" ? "home" : "away", player: stripTags(m[4]) });
    }
    finished = /matchStatus[\s\S]{0,80}انتهت/.test(page);
    const sq = await ykPage("https://www.yallakora.com/Match/Matchsquad2?matchID=" + id);
    if (sq) {
      const forms = [...sq.matchAll(/class="formName">\s*<span>\s*([^<]*?)\s*<\/span>/g)].map((x) => x[1]);
      const lists = [...sq.matchAll(/class="matchSquad (main|sub)">([\s\S]*?)<\/ul>/g)];
      const side: Record<string, { n: string; name: string; starter: boolean }[]> = { home: [], away: [] };
      const seen: Record<string, number> = { main: 0, sub: 0 };
      for (const l of lists) {
        const s2 = seen[l[1]]++ === 0 ? "home" : "away";
        for (const p of l[2].matchAll(/class="playerNum">\s*([^<]*?)\s*<\/div>\s*<p class="playerName">\s*([^<]*?)\s*<\/p>/g)) {
          if (p[2] && p[2] !== "غير متاح") side[s2].push({ n: p[1], name: p[2], starter: l[1] === "main" });
        }
      }
      lineups = (["home", "away"] as const).filter((k) => side[k].length).map((k, i) => ({ side: k, formation: forms[k === "home" ? 0 : 1] || "", players: side[k] }));
    }
  }
  // 2) API-Football: the same match's events and line-ups (fuller when it has them).
  let afUsed = false;
  if (FOOTBALL_KEY && team) {
    let known = afIdOf.get(id);
    if (!known || (known.id === null && Date.now() - known.at > 30 * 60_000)) {
      const list = await afJson("fixtures", { date, timezone: "UTC" });
      const near = (list?.response ?? []).filter((f: any) => Math.abs(Date.parse(f.fixture?.date) - kickoff) <= 20 * 60_000)
        .filter((f: any) => afSameTeam(f.teams?.home?.name ?? "", team) || afSameTeam(f.teams?.away?.name ?? "", team));
      known = { id: near.length === 1 ? near[0].fixture.id : null, at: Date.now() };
      if (list) afIdOf.set(id, known);
    }
    if (known?.id) {
      const f = (await afJson("fixtures", { id: String(known.id) }))?.response?.[0];
      if (f) {
        afUsed = true;
        const homeId = f.teams?.home?.id;
        const sideOf = (t: any) => (t?.id === homeId ? "home" : "away");
        const afEvents = (f.events ?? []).map((e: any) => {
          const t = String(e.type || ""), d = String(e.detail || "");
          const kind = t === "Goal" ? (d === "Own Goal" ? "ownGoal" : d === "Penalty" ? "penalty" : d === "Missed Penalty" ? "missedPenalty" : "goal")
            : t === "Card" ? (d.startsWith("Red") || d.startsWith("Second") ? "redCard" : "yellowCard") : t === "subst" ? "sub" : "";
          return { min: String(e.time?.elapsed ?? "") + (e.time?.extra ? "+" + e.time.extra : ""), kind, side: sideOf(e.team), player: String(e.player?.name ?? ""), other: e.assist?.name ? String(e.assist.name) : undefined };
        }).filter((e: any) => e.kind);
        // Yallakora's events are in Arabic: kept when API-Football has none yet.
        if (afEvents.length >= events.length) { events.length = 0; events.push(...afEvents); }
        const afLineups = (f.lineups ?? []).map((l: any) => ({
          side: sideOf(l.team), formation: String(l.formation ?? ""),
          players: [...(l.startXI ?? []).map((p: any) => ({ n: String(p.player?.number ?? ""), name: String(p.player?.name ?? ""), starter: true })),
            ...(l.substitutes ?? []).map((p: any) => ({ n: String(p.player?.number ?? ""), name: String(p.player?.name ?? ""), starter: false }))],
        })).filter((l: any) => l.players.length);
        const ykCount = lineups.reduce((n, l) => n + l.players.length, 0);
        if (afLineups.reduce((n: number, l: any) => n + l.players.length, 0) > ykCount) lineups = afLineups;
        if (["FT", "AET", "PEN"].includes(f.fixture?.status?.short)) finished = true;
      }
    }
  }
  const body = JSON.stringify({ stats, events, lineups, af: afUsed });
  // Live: Yallakora every minute is free; API-Football's own answers are kept 5 minutes by the proxy's cache key below.
  extraCache.set(id, { at: Date.now(), ttl: finished ? 6 * 3600_000 : 60_000, body });
  return new Response(body, { headers: hdr });
}

async function footballProxy(url: URL): Promise<Response> {
  const json = (status: number, obj: unknown, extra: Record<string, string> = {}) =>
    new Response(JSON.stringify(obj), { status, headers: { ...CORS, "content-type": "application/json; charset=utf-8", ...extra } });
  const path = url.pathname.replace(/^\/football\//, "").replace(/\/+$/, "");
  if (path === "status") return json(200, { configured: !!FOOTBALL_KEY, dailyLimit: FOOTBALL_DAILY, left: footballBudgetLeft(), cached: footballCache.size });
  if (!FOOTBALL_KEY) return json(503, { error: "FOOTBALL_API_KEY is not set on the server" });
  const minutes = FOOTBALL_PATHS[path];
  if (minutes === undefined) return json(404, { error: "path not allowed" });
  const q = new URLSearchParams();
  [...url.searchParams.entries()].filter(([k]) => FOOTBALL_PARAMS.has(k)).sort(([a], [b]) => a.localeCompare(b)).forEach(([k, v]) => q.set(k, v.slice(0, 40)));
  const key = `${path}?${q}`;
  const live = q.get("live") !== null;
  const ttl = (live ? 1 : minutes) * 60_000;
  const hit = footballCache.get(key);
  const age = hit ? Date.now() - hit.at : Infinity;
  const left = () => ({ "x-football-budget-left": String(footballBudgetLeft()), "cache-control": "public, max-age=30" });
  if (hit && age < ttl) return new Response(hit.body, { status: hit.status, headers: { ...CORS, "content-type": "application/json; charset=utf-8", ...left() } });
  if (footballBudgetLeft() <= 0) {
    // Over the day's budget: an old answer is better than none.
    if (hit) return new Response(hit.body, { status: hit.status, headers: { ...CORS, "content-type": "application/json; charset=utf-8", "x-football-stale": "1", ...left() } });
    return json(429, { error: "daily API-Football budget reached" }, left());
  }
  let pending = footballFlight.get(key);
  if (!pending) {
    footballUsed++;
    pending = fetch(`https://v3.football.api-sports.io/${path}?${q}`, { headers: { "x-apisports-key": FOOTBALL_KEY }, signal: AbortSignal.timeout(20000) })
      .then(async (r) => ({ status: r.status, body: await r.text() }))
      .catch(() => ({ status: 502, body: JSON.stringify({ error: "could not reach API-Football" }) }))
      .finally(() => footballFlight.delete(key));
    footballFlight.set(key, pending);
  }
  const res = await pending;
  // Only good answers are kept (an error body, or one with API-Football's own "errors", is not cached).
  let ok = res.status === 200;
  try { const j = JSON.parse(res.body); if (j.errors && (Array.isArray(j.errors) ? j.errors.length : Object.keys(j.errors).length)) ok = false; } catch { ok = false; }
  if (ok) footballCache.set(key, { at: Date.now(), ttl, status: res.status, body: res.body });
  return new Response(res.body, { status: res.status, headers: { ...CORS, "content-type": "application/json; charset=utf-8", ...left() } });
}

// 4U TV 1.1.0 uses a public Xtream catalogue and public Supabase live-channel reads.
const FOURU_BASE = "https://ctm.alostoura.live";
const FOURU_MEDIA = `${FOURU_BASE}/media-4u-9d7f2c`;
const FOURU_ANON = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiIsImlzcyI6InN1cGFiYXNlIiwiaWF0IjoxNzkzNzkzMjEyLCJleHAiOjE5NTE0NzMyMTJ9.iqm9WGbraabiykSNLiOnk6LS9kLusprYI0Lox568jXw";
type FourUChannel = { id: string; categoryId: string; name: string; url: string; headers: Record<string, string> };
let fourULive: { at: number; rows: FourUChannel[] } | null = null;
let fourULoad: Promise<FourUChannel[]> | null = null;
async function fourURead(path: string) {
  const res = await fetch(FOURU_BASE + path, { headers: { apikey: FOURU_ANON, authorization: `Bearer ${FOURU_ANON}` }, signal: AbortSignal.timeout(60000) });
  if (!res.ok) throw new Error(`تعذّر الاتصال بـ4U (${res.status})`);
  return await res.json();
}
function fourUChannels(): Promise<FourUChannel[]> {
  if (fourULive && Date.now() - fourULive.at < 300000) return Promise.resolve(fourULive.rows);
  if (fourULoad) return fourULoad;
  fourULoad = (async () => {
    const rows: FourUChannel[] = [];
    for (let offset = 0; offset <= 100000; offset += 4000) {
      const pages = await Promise.all(Array.from({ length: 4 }, (_, page) => fourURead(`/rest/v1/h9ch_26wd?select=id,category_id,name,stream_url,user_agent,referrer&order=id.asc&limit=1000&offset=${offset + page * 1000}`)));
      for (const page of pages) {
      if (!Array.isArray(page)) throw new Error("تعذّر قراءة قنوات 4U");
      for (const row of page) {
        if (!/^https?:\/\//i.test(row.stream_url || "")) continue;
        rows.push({ id: String(row.id), categoryId: String(row.category_id), name: String(row.name), url: row.stream_url,
          headers: { ...(row.user_agent ? { user_agent: row.user_agent } : {}), ...(row.referrer ? { referrer: row.referrer } : {}) } });
      }
      if (page.length < 1000) { fourULive = { at: Date.now(), rows }; return rows; }
      }
    }
    throw new Error("قائمة قنوات 4U أكبر من الحد المسموح");
  })().finally(() => { fourULoad = null; });
  return fourULoad;
}
function fourUNormalize(raw: string) {
  let t = raw || "";
  // Provider labels in front of the name: "[AR]", "|AR|", "AR:", "AR - ", "AR-AS-S:", "4K-AR|".
  const tag = /^\s*(\[[^\]]*\]|\|[^|]{1,6}\||[A-Z0-9]{1,6}(-[A-Z0-9]{1,6}){1,4}\s*[|:]\s*|[A-Z]{2,3}\s*[|:]\s*|[A-Z]{2,3}\s+-\s+)/;
  t = t.replace(tag, "").replace(tag, "");
  return t.toLowerCase()
    .replace(/[([{][^)\]}]*[)\]}]/g, " ")
    .replace(/\b(4k|uhd|fhd|hd|sd|hevc|multi[- ]?sub|vip)\b/g, " ")
    .replace(/\b(19|20)\d{2}\b/g, " ")
    .replace(/[أإآ]/g, "ا").replace(/ة/g, "ه").replace(/ى/g, "ي")
    .replace(/[^\p{L}\p{Nd}]+/gu, " ")
    .trim().replace(/\s+/g, " ");
}
type FourUCatalogue = { at: number; byName: Map<string, Record<string, unknown>[]> };
const fourUCatalogues = new Map<boolean, FourUCatalogue>();
const fourUCatalogueLoads = new Map<boolean, Promise<FourUCatalogue>>();
function loadFourUCatalogue(series: boolean): Promise<FourUCatalogue> {
  const pending = fourUCatalogueLoads.get(series); if (pending) return pending;
  const load = (async () => {
    const upstream = new URL(`${FOURU_MEDIA}/player_api.php`);
    upstream.searchParams.set("action", series ? "get_series" : "get_vod_streams");
    upstream.searchParams.set("username", "4u"); upstream.searchParams.set("password", "4u");
    // The film list is ~11 MB and can take most of a minute to arrive: allow two, and one retry.
    const get = () => fetch(upstream, { signal: AbortSignal.timeout(120000) });
    const response = await get().catch(() => get());
    if (!response.ok || !response.body) throw new Error("تعذّر جلب محتوى 4U");
    const reader = response.body.getReader(), chunks: Uint8Array[] = []; let size = 0;
    try {
      while (true) {
        const { value, done } = await reader.read(); if (done) break;
        size += value.length; if (size > 32 * 1024 * 1024) throw new Error("catalogue too large");
        chunks.push(value);
      }
    } finally { await reader.cancel().catch(() => {}); }
    const bytes = new Uint8Array(size); let offset = 0;
    for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
    const rows = JSON.parse(new TextDecoder().decode(bytes));
    if (!Array.isArray(rows)) throw new Error("bad catalogue");
    const fields = ["name", "series_id", "stream_id", "cover", "stream_icon", "releaseDate", "release_date", "container_extension"];
    const byName = new Map<string, Record<string, unknown>[]>();
    for (const raw of rows) {
      if (!raw || typeof raw !== "object" || !raw[series ? "series_id" : "stream_id"]) continue;
      const row = Object.fromEntries(fields.filter((key) => key in raw).map((key) => [key, raw[key]]));
      const name = fourUNormalize(String(raw.name || ""));
      const group = byName.get(name) || []; group.push(row); byName.set(name, group);
    }
    const result = { at: Date.now(), byName }; fourUCatalogues.set(series, result); return result;
  })().finally(() => { fourUCatalogueLoads.delete(series); });
  fourUCatalogueLoads.set(series, load); return load;
}
// Serve the cached catalogue at once; refresh it in the background before it expires, so a visitor
// never waits for the large list (the first fetch happens on startup / a keep-alive ping instead).
function fourUCatalogue(series: boolean): Promise<FourUCatalogue> {
  const cached = fourUCatalogues.get(series);
  if (cached && Date.now() - cached.at < 6 * 60 * 60 * 1000) {
    if (Date.now() - cached.at > 5 * 60 * 60 * 1000) loadFourUCatalogue(series).catch(() => {});
    return Promise.resolve(cached);
  }
  return loadFourUCatalogue(series);
}
/** Fetches the 4U lists ahead of visitors; safe to call often (it reuses fresh caches). */
function warmFourU() {
  fourUCatalogue(false).catch(() => {});
  fourUCatalogue(true).catch(() => {});
  if (!fourULive || Date.now() - fourULive.at > 4 * 60 * 1000) fourUChannels().catch(() => {});
}
async function fourUMatch(_req: Request, url: URL): Promise<Response> {
  const series = url.searchParams.get("series") === "true", year = Number(url.searchParams.get("year") || 0);
  const supplied = JSON.parse(url.searchParams.get("names") || "[]");
  if (!Array.isArray(supplied) || supplied.length > 8 || supplied.some((x) => typeof x !== "string" || x.length > 300)) return fail(400, "bad title");
  const names = new Set(supplied.map(fourUNormalize).filter((x) => x.length >= 2));
  if (!names.size) return Response.json([], { headers: CORS });
  const catalogue = await fourUCatalogue(series);
  for (const name of names) for (const row of catalogue.byName.get(name) || []) {
    const release = /(?:19|20)\d{2}/.exec(String(row.releaseDate || row.release_date || row.name || ""))?.[0];
    if (!year || !release || Number(release) === year) return Response.json([row], { headers: { ...CORS, "cache-control": "no-store" } });
  }
  return Response.json([], { headers: { ...CORS, "cache-control": "no-store" } });
}

async function fourU(req: Request, url: URL): Promise<Response> {
  if (PROXY_KEY && url.searchParams.get("key") !== PROXY_KEY) return fail(401, "wrong proxy key");
  try {
    const operation = url.pathname.slice("/fouru/".length);
    if (operation === "match") return await fourUMatch(req, url);
    if (operation === "catalog") {
      const action = url.searchParams.get("action") || "";
      if (!["get_vod_streams", "get_series", "get_series_info"].includes(action)) return fail(400, "unsupported action");
      const target = new URL(`${FOURU_MEDIA}/player_api.php`);
      target.searchParams.set("action", action);
      target.searchParams.set("username", "4u"); target.searchParams.set("password", "4u");
      if (action === "get_series_info") {
        const id = url.searchParams.get("series_id") || "";
        if (!/^\d+$/.test(id)) return fail(400, "bad id");
        target.searchParams.set("series_id", id);
      }
      const response = await fetch(target, { signal: AbortSignal.timeout(90000) });
      return new Response(response.body, { status: response.status, headers: { ...CORS, "content-type": "application/json", "cache-control": "no-store" } });
    }
    if (operation === "categories") {
      const rows = await fourURead("/rest/v1/c5tg_84zr?select=id,name&order=id.asc&limit=1000");
      return Response.json(rows, { headers: CORS });
    }
    if (operation === "live") {
      const rows = await fourUChannels();
      return Response.json(rows.map(({ id, categoryId, name }, i) => ({ id, categoryId, name, ext: new URL(rows[i].url).pathname.split(".").pop()?.toLowerCase() === "m3u8" ? "m3u8" : "ts", num: i + 1, kind: "live", accountId: "fouru" })), { headers: { ...CORS, "cache-control": "no-store" } });
    }
    if (/^stream(?:\.[a-zA-Z0-9]+)?$/.test(operation)) {
      const id = url.searchParams.get("id") || "";
      const kind = url.searchParams.get("kind") || "";
      const ext = url.searchParams.get("ext") || "mp4";
      if (!/^\d+$/.test(id) || !["live", "movie", "series"].includes(kind) || !/^[a-zA-Z0-9]+$/.test(ext)) return fail(400, "bad stream");
      let target: string;
      const forward = new URL("/proxy", url);
      if (kind === "live") {
        const channel = (await fourUChannels()).find((c) => c.id === id);
        if (!channel) return fail(404, "القناة لم تعد متاحة في 4U");
        target = channel.url;
        for (const [k, v] of Object.entries(channel.headers)) forward.searchParams.set(k, v);
      } else target = `${FOURU_MEDIA}/${kind}/4u/4u/${id}.${ext}`;
      forward.searchParams.set("url", target);
      if (PROXY_KEY) forward.searchParams.set("key", PROXY_KEY);
      return proxy(req, forward);
    }
    return fail(404, "not found");
  } catch { return fail(502, "تعذّر الاتصال بـ4U، حاول مرة ثانية"); }
}

/** Points every URL in an HLS playlist (segments, keys, sub-playlists) back at this proxy. */
function rewritePlaylist(text: string, base: string, self: URL, session?: MediaSession): string {
  const wrap = (u: string) => {
    const abs = new URL(u, base).href;
    const key = PROXY_KEY ? `&key=${encodeURIComponent(PROXY_KEY)}` : "";
    if (session) return `${self.origin}/sources/media/${session.token}/segment?url=${encodeURIComponent(abs)}${key}`;
    const provider = ["user_agent", "referrer"].map((k) => self.searchParams.has(k) ? `&${k}=${encodeURIComponent(self.searchParams.get(k)!)}` : "").join("");
    return `${self.origin}/proxy?url=${encodeURIComponent(abs)}${key}${provider}`;
  };
  return text.split("\n").map((line) => {
    const l = line.trim();
    if (!l) return line;
    if (l.startsWith("#")) return line.replace(/URI="([^"]+)"/g, (_m, u) => `URI="${wrap(u)}"`);
    return wrap(l);
  }).join("\n");
}

// Hosts like Render pass the port to listen on in $PORT.
const port = Number(Deno.env.get("PORT") ?? 8000);

// ---------- Watch Hub account (Google sign-in + sync through Firebase) ----------
//
// Set on the host (Render › Environment). Only the public values are ever sent to devices;
// GOOGLE_TV_CLIENT_SECRET stays on this server.
//   FIREBASE_API_KEY, FIREBASE_PROJECT_ID, FIREBASE_APP_ID (web app), FIREBASE_ANDROID_APP_ID,
//   GOOGLE_WEB_CLIENT_ID, GOOGLE_TV_CLIENT_ID, GOOGLE_TV_CLIENT_SECRET
const env = (k: string) => (Deno.env.get(k) ?? "").trim();

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: { ...CORS, "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

// ---------- title ratings (IMDb, Metacritic) and the anime's MyAnimeList id, asked by the app ----------
// Looked up here rather than on the phone: the services answer a server reliably. Kept 6 hours per question.
const metaCache = new Map<string, { at: number; body: unknown }>();

async function imdbRating(id: string, errors: string[]) {
  const ua = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";
  try {
    const r = await fetch("https://caching.graphql.imdb.com/", {
      method: "POST",
      headers: {
        "content-type": "application/json", "accept": "application/json", "user-agent": ua, "x-imdb-user-country": "US",
        "x-imdb-client-name": "imdb-web-next-localized", "x-imdb-user-language": "en-US",
        "origin": "https://www.imdb.com", "referer": "https://www.imdb.com/",
      },
      body: JSON.stringify({
        query: "query($id: ID!) { title(id: $id) { ratingsSummary { aggregateRating voteCount } metacritic { metascore { score reviewCount } } } }",
        variables: { id },
      }),
      signal: AbortSignal.timeout(10_000),
    });
    const txt = await r.text();
    const j = txt.trimStart().startsWith("{") ? JSON.parse(txt) : null;
    const t = j?.data?.title;
    const v = t?.ratingsSummary?.aggregateRating;
    if (typeof v === "number" && v > 0) {
      return { value: v, votes: t.ratingsSummary.voteCount ?? 0, metacritic: t.metacritic?.metascore?.score ?? null, critics: t.metacritic?.metascore?.reviewCount ?? 0 };
    }
    errors.push(`imdb graphql: HTTP ${r.status} ${JSON.stringify(j?.errors ?? "").slice(0, 160)}`);
  } catch (e) { errors.push(`imdb graphql: ${e}`); }
  try {
    const r = await fetch(`https://api.imdbapi.dev/titles/${id}`, { signal: AbortSignal.timeout(10_000) });
    const j = await r.json();
    const v = j?.rating?.aggregateRating;
    if (typeof v === "number" && v > 0) return { value: v, votes: j.rating.voteCount ?? 0, metacritic: j.metacritic?.score ?? null, critics: j.metacritic?.reviewCount ?? 0 };
    errors.push(`imdbapi.dev: HTTP ${r.status}`);
  } catch (e) { errors.push(`imdbapi.dev: ${e}`); }
  // The title page itself carries the rating in its JSON-LD block.
  try {
    const r = await fetch(`https://www.imdb.com/title/${id}/`, {
      headers: { "user-agent": ua, "accept": "text/html", "accept-language": "en-US,en;q=0.9" },
      signal: AbortSignal.timeout(12_000),
    });
    const html = await r.text();
    const m = html.match(/<script type="application\/ld\+json">([\s\S]*?)<\/script>/);
    const ld = m ? JSON.parse(m[1]) : null;
    const v = Number(ld?.aggregateRating?.ratingValue);
    if (v > 0) {
      const mc = html.match(/"metascore":\{"score":(\d+),"reviewCount":(\d+)/);
      return { value: v, votes: Number(ld.aggregateRating.ratingCount) || 0, metacritic: mc ? Number(mc[1]) : null, critics: mc ? Number(mc[2]) : 0 };
    }
    errors.push(`imdb page: HTTP ${r.status}`);
  } catch (e) { errors.push(`imdb page: ${e}`); }
  // Optional: a free OMDb key set as OMDB_KEY on the server.
  if (env("OMDB_KEY")) {
    try {
      const r = await fetch(`https://www.omdbapi.com/?i=${id}&apikey=${env("OMDB_KEY")}`, { signal: AbortSignal.timeout(10_000) });
      const j = await r.json();
      const v = Number(j?.imdbRating);
      if (v > 0) {
        const ms = Number(j.Metascore);
        return { value: v, votes: Number(String(j.imdbVotes ?? "").replace(/,/g, "")) || 0, metacritic: ms > 0 ? ms : null, critics: 0 };
      }
      errors.push(`omdb: ${j?.Error ?? r.status}`);
    } catch (e) { errors.push(`omdb: ${e}`); }
  }
  return null;
}

async function malOf(names: string[], movie: boolean, year: string, errors: string[]) {
  const norm = (x: string) => x.toLowerCase().replace(/[^\p{L}\p{N}]/gu, "");
  // AniList first: free, quick, and it knows each show's MyAnimeList id.
  for (const n of names) {
    try {
      const r = await fetch("https://graphql.anilist.co", {
        method: "POST",
        headers: { "content-type": "application/json", "accept": "application/json" },
        body: JSON.stringify({
          query: "query($q:String){Page(perPage:8){media(search:$q,type:ANIME){idMal format seasonYear title{romaji english native} synonyms}}}",
          variables: { q: n },
        }),
        signal: AbortSignal.timeout(10_000),
      });
      const list: any[] = (await r.json())?.data?.Page?.media ?? [];
      if (!r.ok) errors.push(`anilist: HTTP ${r.status}`);
      const ok = list.filter((a) => a.idMal && (movie ? a.format === "MOVIE" : a.format !== "MOVIE"));
      const all = (a: any) => [a.title?.romaji, a.title?.english, a.title?.native, ...(a.synonyms ?? [])].filter(Boolean);
      const hit = ok.find((a) => all(a).some((t: string) => norm(t) === norm(n)))
        ?? ok.find((a) => year && String(a.seasonYear ?? "") === year);
      if (hit) return { malId: hit.idMal, title: hit.title?.romaji ?? n, english: hit.title?.english ?? null };
    } catch (e) { errors.push(`anilist: ${e}`); }
  }
  for (const n of names) {
    try {
      const u = `https://api.jikan.moe/v4/anime?limit=8&type=${movie ? "movie" : "tv"}&q=${encodeURIComponent(n)}`;
      const r = await fetch(u, { signal: AbortSignal.timeout(20_000) });
      if (!r.ok) { errors.push(`jikan: HTTP ${r.status}`); continue; }
      const list: any[] = (await r.json())?.data ?? [];
      const all = (a: any) => [a.title, a.title_english, a.title_japanese, ...(a.title_synonyms ?? []), ...((a.titles ?? []).map((t: any) => t.title))].filter(Boolean);
      const hit = list.find((a) => all(a).some((t: string) => norm(t) === norm(n)))
        ?? list.find((a) => year && String(a.aired?.prop?.from?.year ?? a.year ?? "") === year);
      if (hit) return { malId: hit.mal_id, title: hit.title, english: hit.title_english ?? null };
    } catch (e) { errors.push(`jikan: ${e}`); }
    await new Promise((res) => setTimeout(res, 400));
  }
  return null;
}

async function metaTitle(url: URL): Promise<Response> {
  const imdb = (url.searchParams.get("imdb") || "").trim();
  const names = (url.searchParams.get("q") || "").split("|").map((x) => x.trim()).filter(Boolean).slice(0, 4);
  const anime = url.searchParams.get("anime") === "1";
  const movie = url.searchParams.get("movie") === "1";
  const year = (url.searchParams.get("year") || "").trim();
  const key = url.search;
  const hit = metaCache.get(key);
  if (hit && Date.now() - hit.at < 6 * 3600_000) return json(hit.body);
  const errors: string[] = [];
  const [rating, mal] = await Promise.all([
    /^tt\d{5,10}$/.test(imdb) ? imdbRating(imdb, errors) : Promise.resolve(null),
    anime && names.length ? malOf(names, movie, year, errors) : Promise.resolve(null),
  ]);
  const body = { imdb: rating, mal, errors };
  if (rating || mal) metaCache.set(key, { at: Date.now(), body });
  if (metaCache.size > 3000) metaCache.clear();
  return json(body);
}

/** Public settings every device (phone, TV, browser) reads to sign in and sync. */
function config(): Response {
  const projectId = env("FIREBASE_PROJECT_ID");
  const apiKey = env("FIREBASE_API_KEY");
  if (!projectId || !apiKey) return json({ enabled: false });
  return json({
    enabled: true,
    firebase: {
      apiKey,
      projectId,
      appId: env("FIREBASE_APP_ID"),
      androidAppId: env("FIREBASE_ANDROID_APP_ID") || env("FIREBASE_APP_ID"),
      authDomain: `${projectId}.firebaseapp.com`,
    },
    googleWebClientId: env("GOOGLE_WEB_CLIENT_ID"),
    deviceLogin: Boolean(env("GOOGLE_TV_CLIENT_ID") && env("GOOGLE_TV_CLIENT_SECRET")),
    qrLogin: pairingReady(),
    // Only for testing against the local Firebase emulators (never set on the real site).
    ...(env("WATCHHUB_EMULATOR_HOST") ? { emulatorHost: env("WATCHHUB_EMULATOR_HOST") } : {}),
  });
}

/**
 * Sign-in with a code, for TVs (and any device): Google's "limited input device" flow.
 * start → the device shows user_code and google.com/device; poll → once approved, an ID token.
 */
async function deviceStart(): Promise<Response> {
  const clientId = env("GOOGLE_TV_CLIENT_ID");
  if (!clientId) return json({ error: "not_configured" }, 501);
  const res = await fetch("https://oauth2.googleapis.com/device/code", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ client_id: clientId, scope: "openid email profile" }),
  });
  const data = await res.json();
  if (!res.ok) return json({ error: data.error || "google_error" }, 502);
  return json({
    deviceCode: data.device_code,
    userCode: data.user_code,
    verificationUrl: data.verification_url,
    expiresIn: data.expires_in,
    interval: data.interval,
  });
}

async function devicePoll(req: Request): Promise<Response> {
  const clientId = env("GOOGLE_TV_CLIENT_ID");
  const secret = env("GOOGLE_TV_CLIENT_SECRET");
  if (!clientId || !secret) return json({ error: "not_configured" }, 501);
  let deviceCode = "";
  try {
    deviceCode = String((await req.json()).deviceCode || "");
  } catch { /* bad body */ }
  if (!deviceCode) return json({ status: "error" }, 400);
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      client_id: clientId,
      client_secret: secret,
      device_code: deviceCode,
      grant_type: "urn:ietf:params:oauth:grant-type:device_code",
    }),
  });
  const data = await res.json();
  if (res.ok && data.id_token) return json({ status: "ok", idToken: data.id_token });
  const map: Record<string, string> = {
    authorization_pending: "pending",
    slow_down: "slow_down",
    access_denied: "denied",
    expired_token: "expired",
  };
  return json({ status: map[data.error] || "error" });
}

// ---------- "scan to sign in": a TV shows a QR code, a signed-in phone approves ----------
//
// TV:    POST /pair/start {device}            → {id, secret, url, expiresIn}
//        POST /pair/poll  {id, secret}        → {status: pending|approved|denied|expired, token?}
// Phone: GET  /pair/info?id=                  → {device, status}
//        POST /pair/approve {id, idToken, approve}
// The phone proves who it is with its Firebase ID token; once approved, this server mints a
// Firebase custom token for that same user (needs FIREBASE_SERVICE_ACCOUNT, the JSON key from
// Firebase › Project settings › Service accounts). Sessions live 10 minutes, in memory, used once.

interface Pairing {
  secret: string;
  device: string;
  created: number;
  status: "pending" | "approved" | "denied";
  uid?: string;
}
const pairings = new Map<string, Pairing>();
const PAIR_TTL_MS = 10 * 60 * 1000;

const randomId = (bytes: number) =>
  Array.from(crypto.getRandomValues(new Uint8Array(bytes)), (b) => b.toString(16).padStart(2, "0")).join("");

function livePairing(id: string): Pairing | null {
  const p = pairings.get(id);
  if (!p) return null;
  if (Date.now() - p.created > PAIR_TTL_MS) {
    pairings.delete(id);
    return null;
  }
  return p;
}

async function readJson(req: Request): Promise<Record<string, unknown>> {
  try {
    return await req.json();
  } catch {
    return {};
  }
}

const pairingReady = () => Boolean(env("FIREBASE_SERVICE_ACCOUNT") && env("FIREBASE_API_KEY"));

async function pairStart(req: Request, self: URL): Promise<Response> {
  if (!pairingReady()) return json({ error: "not_configured" }, 501);
  for (const [k, p] of pairings) if (Date.now() - p.created > PAIR_TTL_MS) pairings.delete(k);
  if (pairings.size > 500) return json({ error: "busy" }, 503);
  const body = await readJson(req);
  const id = randomId(16);
  const secret = randomId(24);
  const device = String(body.device || "جهاز").slice(0, 60);
  pairings.set(id, { secret, device, created: Date.now(), status: "pending" });
  const origin = env("PUBLIC_URL") || `https://${self.host}`;
  return json({ id, secret, url: `${origin}/pair?s=${id}`, expiresIn: PAIR_TTL_MS / 1000 });
}

async function pairPoll(req: Request): Promise<Response> {
  const body = await readJson(req);
  const p = livePairing(String(body.id || ""));
  if (!p || p.secret !== body.secret) return json({ status: "expired" });
  if (p.status === "pending") return json({ status: "pending" });
  pairings.delete(String(body.id)); // used once
  if (p.status === "denied" || !p.uid) return json({ status: "denied" });
  try {
    return json({ status: "approved", token: await customToken(p.uid) });
  } catch (e) {
    console.error("custom token failed", e);
    return json({ status: "error" }, 500);
  }
}

function pairInfo(self: URL): Response {
  const p = livePairing(self.searchParams.get("id") || "");
  if (!p) return json({ status: "expired" });
  return json({ status: p.status, device: p.device });
}

async function pairApprove(req: Request): Promise<Response> {
  const body = await readJson(req);
  const p = livePairing(String(body.id || ""));
  if (!p || p.status !== "pending") return json({ status: "expired" });
  if (body.approve === false) {
    p.status = "denied";
    return json({ status: "denied" });
  }
  const uid = await uidFromIdToken(String(body.idToken || ""));
  if (!uid) return json({ status: "unauthorized" }, 401);
  p.status = "approved";
  p.uid = uid;
  return json({ status: "approved" });
}

// ---------- remote re-login: sign a past device back in from the phone (no QR on it) ----------
//
// Phone:  POST /relogin/grant {idToken, deviceId}   → {status: ok|unauthorized|not_configured}
// Device: POST /relogin/poll  {deviceId}            → {token} once, else {status: none}
// The signed-out device keeps asking by its own deviceId; the owner (proven by idToken) grants
// a one-time Firebase custom token for that deviceId, which the device redeems to sign back in.

const relogins = new Map<string, { uid: string; name: string; created: number }>();

async function reloginGrant(req: Request): Promise<Response> {
  if (!pairingReady()) return json({ status: "not_configured" }, 501);
  for (const [k, g] of relogins) if (Date.now() - g.created > PAIR_TTL_MS) relogins.delete(k);
  const body = await readJson(req);
  const deviceId = String(body.deviceId || "").slice(0, 80);
  if (!deviceId) return json({ status: "bad_request" }, 400);
  const uid = await uidFromIdToken(String(body.idToken || ""));
  if (!uid) return json({ status: "unauthorized" }, 401);
  // The account name is shown on the target device's accept/reject prompt.
  const name = String(body.name || "").slice(0, 80);
  relogins.set(deviceId, { uid, name, created: Date.now() });
  return json({ status: "ok" });
}

async function reloginPoll(req: Request): Promise<Response> {
  const body = await readJson(req);
  const deviceId = String(body.deviceId || "");
  const g = relogins.get(deviceId);
  if (!g) return json({ status: "none" });
  if (Date.now() - g.created > PAIR_TTL_MS) {
    relogins.delete(deviceId);
    return json({ status: "none" });
  }
  relogins.delete(deviceId); // used once
  try {
    return json({ token: await customToken(g.uid), name: g.name });
  } catch (e) {
    console.error("relogin token failed", e);
    return json({ status: "error" }, 500);
  }
}

// ---------- account switching: a signed-in device gets a key for its account, and later signs back in without Google ----------
// POST /switch/issue  {idToken}   → {uid, key}      (the owner proves the account with a fresh ID token)
// POST /switch/redeem {uid, key}  → {token}         (a Firebase custom token, redeemed once by the app)
// The key is an HMAC of the uid under the service account's secret, so nothing is stored on the server.

async function switchKey(uid: string): Promise<string> {
  const sa = JSON.parse(env("FIREBASE_SERVICE_ACCOUNT"));
  const k = await crypto.subtle.importKey("raw", new TextEncoder().encode("wh-switch|" + String(sa.private_key)), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return b64url(new Uint8Array(await crypto.subtle.sign("HMAC", k, new TextEncoder().encode("switch|" + uid))));
}

async function switchIssue(req: Request): Promise<Response> {
  if (!pairingReady()) return json({ status: "not_configured" }, 501);
  const body = await readJson(req);
  const uid = await uidFromIdToken(String(body.idToken || ""));
  if (!uid) return json({ status: "unauthorized" }, 401);
  return json({ uid, key: await switchKey(uid) });
}

async function switchRedeem(req: Request): Promise<Response> {
  if (!pairingReady()) return json({ status: "not_configured" }, 501);
  const body = await readJson(req);
  const uid = String(body.uid || "").slice(0, 128);
  const key = String(body.key || "");
  const want = uid ? await switchKey(uid) : "";
  let diff = want.length ^ key.length;
  for (let i = 0; i < want.length && i < key.length; i++) diff |= want.charCodeAt(i) ^ key.charCodeAt(i);
  if (!uid || diff !== 0) return json({ status: "unauthorized" }, 401);
  try {
    return json({ token: await customToken(uid) });
  } catch (e) {
    console.error("switch token failed", e);
    return json({ status: "error" }, 500);
  }
}

// ---------- crash reports: the app sends its last crash so it can be fixed without a screenshot ----------
// Links (which may carry an Xtream user/password) are stripped on the device before sending.
interface CrashReport { device: string; version: string; at: number; text: string; got: number }
const crashes: CrashReport[] = [];

async function crashReport(req: Request): Promise<Response> {
  const b = await readJson(req);
  // Belt and braces: drop anything URL-shaped in case an old build sent one.
  const text = String(b.text || "").replace(/https?:\/\/\S+/gi, "[link]").slice(0, 8000);
  crashes.unshift({
    device: String(b.device || "").slice(0, 80),
    version: String(b.version || "").slice(0, 20),
    at: Number(b.at) || 0,
    text,
    got: Date.now(),
  });
  if (crashes.length > 50) crashes.length = 50;
  return json({ status: "ok" });
}

function crashList(): Response {
  return json(crashes);
}

/** The user behind a Firebase ID token (checked by Google), or null. */
async function uidFromIdToken(idToken: string): Promise<string | null> {
  if (!idToken) return null;
  const emu = env("WATCHHUB_EMULATOR_HOST");
  const base = emu ? `http://${emu}:9099/identitytoolkit.googleapis.com` : "https://identitytoolkit.googleapis.com";
  try {
    const res = await fetch(`${base}/v1/accounts:lookup?key=${encodeURIComponent(env("FIREBASE_API_KEY"))}`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ idToken }),
    });
    if (!res.ok) return null;
    const data = await res.json();
    return data.users?.[0]?.localId ?? null;
  } catch {
    return null;
  }
}

const b64url = (bytes: Uint8Array) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const b64urlText = (text: string) => b64url(new TextEncoder().encode(text));

let signingKey: CryptoKey | null = null;

/** A Firebase custom token for [uid], signed with the service account's key (RS256). */
async function customToken(uid: string): Promise<string> {
  const sa = JSON.parse(env("FIREBASE_SERVICE_ACCOUNT"));
  if (!signingKey) {
    const pem = String(sa.private_key).replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
    const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
    signingKey = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  }
  const now = Math.floor(Date.now() / 1000);
  const head = b64urlText(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = b64urlText(JSON.stringify({
    iss: sa.client_email,
    sub: sa.client_email,
    aud: "https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit",
    iat: now,
    exp: now + 3600,
    uid,
  }));
  const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", signingKey, new TextEncoder().encode(`${head}.${claims}`)));
  return `${head}.${claims}.${b64url(sig)}`;
}

/**
 * Android App Links: lets a phone with the app installed open /pair links straight in the app.
 * The fingerprint is the APK's signing key (SHA-256); ANDROID_CERT_SHA256 overrides it.
 */
function assetLinks(): Response {
  const sha = env("ANDROID_CERT_SHA256") ||
    "37:90:8B:06:67:09:2A:42:8D:D2:2A:7A:C4:06:5E:5C:CC:AA:FD:76:8F:50:02:12:19:FE:42:47:EA:69:BF:09";
  return json([{
    relation: ["delegate_permission/common.handle_all_urls"],
    target: { namespace: "android_app", package_name: "com.alyoushw.watchhub", sha256_cert_fingerprints: [sha] },
  }]);
}

warmFourU(); // populate the 4U lists at startup so the first visitor does not wait
Deno.serve({ port }, (req) => {
  const url = new URL(req.url);
  if (url.pathname === "/" || url.pathname === "/refresh") warmFourU();
  // Older offline shells deliberately ignore this navigation path. Load the current entry
  // without clearing IndexedDB/localStorage or touching the user's saved accounts.
  if (url.pathname === "/refresh") return Deno.readFile(`${PUBLIC_DIR}/index.html`).then((body) => new Response(body, {
    headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" },
  }));
  if (url.pathname.startsWith("/sources/")) return handleSources(req, url, proxy);
  if (url.pathname.startsWith("/football/")) return footballProxy(url);
  if (url.pathname === "/tv/day") return tvDay(url);
  if (url.pathname === "/extra/match") return extraMatch(url);
  if (url.pathname === "/clips") return clipsList();
  if (url.pathname === "/clips/diag") return clipsDiag();
  if (url.pathname === "/clips/admin") return clipsAdmin(req, url);
  // For an outside «keep awake» ping: a few bytes, nothing fetched.
  if (url.pathname === "/ping") return new Response("ok", { headers: { "cache-control": "no-store" } });
  if (url.pathname === "/clips/match") return clipsForMatch(url);
  if (url.pathname === "/meta/title") return metaTitle(url);
  if (url.pathname.startsWith("/fouru/")) return fourU(req, url);
  if (url.pathname === "/proxy") return proxy(req, url);
  if (url.pathname.startsWith("/remux/")) return fail(410, "تحويل الفيديو على السيرفر متوقف. افتحه في VLC.");
  if (req.method === "OPTIONS" && url.pathname.startsWith("/auth/")) return new Response(null, { status: 204, headers: CORS });
  if (url.pathname === "/config.json") return config();
  if (url.pathname === "/.well-known/assetlinks.json") return assetLinks();
  // A shared title («/t/tv/123»): the app opens it on a phone that has it; a browser lands on the site's page.
  { const t = url.pathname.match(/^\/t\/(movie|tv)\/(\d+)\/?$/); if (t) return new Response(null, { status: 302, headers: { location: `/#/title/${t[1]}/${t[2]}` } }); }
  // Opened by a phone's camera without the app: the web app's approval page.
  if (url.pathname === "/pair") return Response.redirect(`${url.origin}/#/pair?s=${encodeURIComponent(url.searchParams.get("s") || "")}`, 302);
  if (url.pathname === "/pair/start" && req.method === "POST") return pairStart(req, url);
  if (url.pathname === "/pair/poll" && req.method === "POST") return pairPoll(req);
  if (url.pathname === "/pair/info") return pairInfo(url);
  if (url.pathname === "/pair/approve" && req.method === "POST") return pairApprove(req);
  if (req.method === "OPTIONS" && url.pathname.startsWith("/pair/")) return new Response(null, { status: 204, headers: CORS });
  if (url.pathname === "/switch/issue" && req.method === "POST") return switchIssue(req);
  if (url.pathname === "/switch/redeem" && req.method === "POST") return switchRedeem(req);
  if (url.pathname === "/relogin/grant" && req.method === "POST") return reloginGrant(req);
  if (url.pathname === "/relogin/poll" && req.method === "POST") return reloginPoll(req);
  if (req.method === "OPTIONS" && url.pathname.startsWith("/relogin/")) return new Response(null, { status: 204, headers: CORS });
  if (url.pathname === "/crash" && req.method === "POST") return crashReport(req);
  if (url.pathname === "/crash/list") return crashList();
  if (url.pathname === "/auth/device/start" && req.method === "POST") return deviceStart();
  if (url.pathname === "/auth/device/poll" && req.method === "POST") return devicePoll(req);
  return serveDir(req, { fsRoot: PUBLIC_DIR, quiet: true });
});
