// Every goal-clip / summary source in one place: on/off switch, request counts, backoff on failure, last good answer,
// and what each one found. Plus ESPN's fixtures and goals (to tie each clip to its match and its goal) and the new
// sources: official YouTube channels, Highlightly, GOALISE and ScoreBat (the last three only with a key set on the server).
import type { ClipItem } from "./clipstore.ts";
import { en, Fixture, fixtureFor, Goal, goalFor, goalsFrom, kindOf, Team } from "./goals.ts";

export type SourceStat = {
  name: string; label: string; enabled: boolean; needsKey?: string; status: string; requests: number; failures: number;
  lastOk: number | null; lastError: string | null; nextTry: number; lastRun: number; items: number; goals: number; summaries: number;
  tiedGoals: number; delaySum: number; delayN: number; probed: number; probeOk: number; badLinks: number; skippedRegion: number;
};
const stats = new Map<string, SourceStat>();
const lastGood = new Map<string, ClipItem[]>();
export function stat(name: string, label = name, needsKey?: string): SourceStat {
  let s = stats.get(name);
  if (!s) {
    s = { name, label, enabled: true, needsKey, status: "new", requests: 0, failures: 0, lastOk: null, lastError: null, nextTry: 0, lastRun: 0, items: 0, goals: 0,
      summaries: 0, tiedGoals: 0, delaySum: 0, delayN: 0, probed: 0, probeOk: 0, badLinks: 0, skippedRegion: 0 };
    stats.set(name, s);
  }
  if (needsKey) s.needsKey = needsKey;
  return s;
}
export const allStats = () => [...stats.values()];
export function setEnabled(name: string, on: boolean) { stat(name).enabled = on; }
export function disabledNames() { return allStats().filter((s) => !s.enabled).map((s) => s.name); }

/** A fetch that is counted against the source that made it. */
export function sfetch(source: string, url: string, init?: RequestInit): Promise<Response> {
  stat(source).requests++;
  return fetch(url, { ...init, signal: AbortSignal.timeout(20_000) });
}

/**
 * Runs one source: skipped while switched off, while backing off after failures, or when it ran less than [every] ago
 * (its last good answer is given instead). A failure or an empty answer never takes away what it found before.
 */
export async function runSource(name: string, every: number, fn: () => Promise<ClipItem[]>, label?: string): Promise<ClipItem[]> {
  const s = stat(name, label);
  const keep = lastGood.get(name) ?? [];
  if (!s.enabled) { s.status = "disabled"; return keep; }
  if (s.needsKey && !Deno.env.get(s.needsKey)) { s.status = "no-key"; return []; }
  const now = Date.now();
  if (now < s.nextTry || now - s.lastRun < every) return keep;
  s.lastRun = now;
  try {
    const items = await fn();
    s.status = "ok"; s.failures = 0; s.lastOk = Date.now(); s.lastError = null;
    if (items.length) lastGood.set(name, items);
    const all = items.length ? items : keep;
    s.items = all.length; s.goals = all.filter((c) => c.kind === "goal").length; s.summaries = all.filter((c) => c.kind.startsWith("summary")).length;
    return all;
  } catch (e) {
    s.failures++; s.lastError = String(e).slice(0, 120);
    // 1, 2, 4 … minutes, at most 30.
    s.nextTry = Date.now() + Math.min(30, 2 ** (s.failures - 1)) * 60_000; s.status = "backoff";
    return keep;
  }
}

// ---------------- ESPN fixtures and goals ----------------
/** Leagues followed, by priority (ESPN slugs). */
export const LEAGUES = ["eng.1", "esp.1", "uefa.champions", "ita.1", "ger.1", "fra.1", "ksa.1", "uefa.europa", "eng.fa", "uefa.europa.conf", "eng.league_cup",
  "esp.copa_del_rey", "ita.coppa_italia", "ger.dfb_pokal", "fra.coupe_de_france", "afc.champions", "ksa.kings.cup", "fifa.world", "uefa.nations", "fifa.friendly"];
const UA = { "user-agent": "WatchHub/1.0 (personal app; cached)" };
const boards = new Map<string, { at: number; list: Fixture[] }>();
const day = (ms: number) => new Date(ms).toISOString().slice(0, 10).replace(/-/g, "");
function team(c: any): Team { const t = c?.team || {}; return { id: String(t.id || ""), name: String(t.displayName || ""), short: String(t.shortDisplayName || ""), abbr: String(t.abbreviation || "") }; }
async function board(league: string, d: string): Promise<Fixture[]> {
  const k = league + d; const c = boards.get(k);
  const live = c?.list.some((f) => f.state === "in" || (f.state === "pre" && f.start - Date.now() < 3600_000));
  const today = d === day(Date.now());
  const ttl = live ? 60_000 : today ? 10 * 60_000 : 3 * 3600_000;
  if (c && Date.now() - c.at < ttl) return c.list;
  const j = await sfetch("espn", `https://site.api.espn.com/apis/site/v2/sports/soccer/${league}/scoreboard?dates=${d}`, { headers: UA }).then((r) => r.ok ? r.json() : null).catch(() => null);
  if (!j) return c?.list ?? [];
  const list: Fixture[] = (j.events || []).map((e: any) => {
    const cs = e?.competitions?.[0]?.competitors || [];
    const h = cs.find((x: any) => x.homeAway === "home"), a = cs.find((x: any) => x.homeAway === "away");
    return { id: String(e.id), league, home: team(h), away: team(a), start: Date.parse(e.date), state: String(e?.status?.type?.state || ""), score: [Number(h?.score || 0), Number(a?.score || 0)] };
  });
  boards.set(k, { at: Date.now(), list });
  return list;
}
/** Fixtures of the followed leagues from [daysBack] days ago to today (UTC days). */
export async function fixtures(daysBack = 2): Promise<Fixture[]> {
  const days = Array.from({ length: daysBack + 1 }, (_, i) => day(Date.now() - i * 86400_000));
  const out: Fixture[] = [];
  for (const d of days) {
    const parts = await Promise.all(LEAGUES.map((l) => board(l, d)));
    parts.forEach((p) => out.push(...p));
  }
  return out;
}
/** Matches live now or finished in the last [hours]: these are searched first and most often. */
export function hot(fx: Fixture[], hours = 3): Fixture[] {
  const now = Date.now();
  return fx.filter((f) => f.state === "in" || (f.state === "post" && now - f.start < (hours + 2) * 3600_000) || (f.state === "pre" && f.start - now < 15 * 60_000));
}
const goalCache = new Map<string, { at: number; goals: Goal[] }>();
const byId = new Map<string, Fixture | null>();
/** A fixture known only by its id (an older match a source tied): from ESPN's match summary, kept; its goals too. */
export async function fixtureById(league: string, id: string): Promise<Fixture | null> {
  if (byId.has(id)) return byId.get(id)!;
  const j = await sfetch("espn", `https://site.api.espn.com/apis/site/v2/sports/soccer/${league}/summary?event=${id}`, { headers: UA }).then((r) => r.ok ? r.json() : null).catch(() => null);
  const comp = j?.header?.competitions?.[0];
  if (!comp) return null;
  const cs = comp.competitors || [];
  const h = cs.find((x: any) => x.homeAway === "home"), a = cs.find((x: any) => x.homeAway === "away");
  const f: Fixture = { id, league, home: team(h), away: team(a), start: Date.parse(comp.date), state: String(comp?.status?.type?.state || ""), score: [Number(h?.score || 0), Number(a?.score || 0)] };
  if (f.state === "post") { byId.set(id, f); goalCache.set(id, { at: Date.now() + 365 * 86400_000, goals: goalsFrom(j.keyEvents || [], f) }); }
  return f;
}
export async function goals(f: Fixture): Promise<Goal[]> {
  const c = goalCache.get(f.id);
  const ttl = f.state === "in" ? 45_000 : f.state === "post" ? (Date.now() - f.start < 4 * 3600_000 ? 5 * 60_000 : 6 * 3600_000) : 10 * 60_000;
  if (c && Date.now() - c.at < ttl) return c.goals;
  const j = await sfetch("espn", `https://site.api.espn.com/apis/site/v2/sports/soccer/${f.league}/summary?event=${f.id}`, { headers: UA }).then((r) => r.ok ? r.json() : null).catch(() => null);
  if (!j) return c?.goals ?? [];
  const g = goalsFrom(j.keyEvents || [], f);
  goalCache.set(f.id, { at: Date.now(), goals: g });
  return g;
}

/**
 * Ties every clip to its fixture (matchId, home/away as ESPN has them) and every goal clip to its goal (team, nth,
 * goalMinute, player). Never overwrites a tie a clip already has; ties nothing it is not sure of.
 */
export async function tieClips(items: ClipItem[], fx: Fixture[]): Promise<number> {
  let n = 0;
  const byMatch = new Map<string, ClipItem[]>();
  const fmap = new Map<string, Fixture>(fx.map((f) => [f.id, f]));
  for (const c of items) {
    let f = c.matchId ? fmap.get(c.matchId) ?? (c.league ? await fixtureById(c.league, c.matchId) ?? undefined : undefined) : undefined;
    if (f) fmap.set(f.id, f);
    if (!f) {
      const text = [c.title, c.slug?.replace(/-vs-/g, " vs ").replace(/-/g, " "), c.enHome && c.enAway ? `${c.enHome} vs ${c.enAway}` : "", c.home && c.away ? `${c.home} - ${c.away}` : ""].filter(Boolean).join(" | ");
      f = fixtureFor(text, c.at ?? (c.date ? Date.parse(c.date) + 12 * 3600_000 : null), fx) ?? undefined;
      if (!f) continue;
      c.matchId = f.id; c.league = f.league;
    }
    (byMatch.get(f.id) ?? byMatch.set(f.id, []).get(f.id)!).push(c);
  }
  for (const [id, list] of byMatch) {
    const f = fmap.get(id)!;
    const gs = await goals(f).catch(() => [] as Goal[]);
    const used = new Set<number>();
    for (const c of list) if (c.kind === "goal" && c.goalIdx != null) used.add(c.goalIdx);
    // Clips that carry their own time first, oldest first: the order goals were scored in.
    for (const c of list.filter((x) => x.kind === "goal" && x.goalIdx == null).sort((a, b) => (a.at ?? 9e15) - (b.at ?? 9e15))) {
      // A source that already says whose how-manyth goal it is (Thmanyah's «هدف التعاون الأول») is taken at its word.
      const g = goalFor(c.title, c.at, gs, used, f)
        ?? ((c.team === "home" || c.team === "away") && c.nth ? gs.find((x) => !used.has(x.idx) && x.side === c.team && x.nth === c.nth) ?? null : null);
      if (!g) continue;
      used.add(g.idx);
      c.goalIdx = g.idx; c.goalMinute = g.minute; c.player = g.player;
      if (!c.team) c.team = g.side;
      if (!c.nth) c.nth = g.nth;
      n++;
      if (c.source && c.at) { const s = stat(c.source); s.tiedGoals++; s.delaySum += Math.max(0, c.at - g.approxAt); s.delayN++; }
    }
  }
  return n;
}

// ---------------- Official YouTube channels ----------------
/** Official league / club / broadcaster channels whose uploads are read (their public feed: the latest 15 videos). */
export const YT_CHANNELS: { id: string; name: string; region?: string }[] = [
  { id: "UCTv-XvfzLX3i4IGWAm4sbmA", name: "LALIGA" },
  { id: "UCBJeMCIeLQos7wacox4hmLQ", name: "Serie A" },
  { id: "UC6UL29enLNe4mqwTfAyeNuw", name: "Bundesliga" },
  { id: "UCQsH5XtIc9hONE1BQjucM0g", name: "Ligue 1" },
  { id: "UCyGa1YEx9ST66rYrJTGIKOw", name: "UEFA" },
  // Its match highlights are for the UK and Ireland only (checked on several): read, counted, never shown.
  { id: "UCZ7wY7MRDSygp63HIEfdQZA", name: "Sky Sports Football", region: "GB" },
  // Its uploads are short clips and shows, not match highlights (rights): read so a goal clip naming a scorer is caught.
  { id: "UCG5qGWdu8nIRZqJ_GgDwQ-w", name: "Premier League" },
];
const ytSeen = new Map<string, ClipItem | null>();
export async function youtubeChannel(ch: { id: string; name: string; region?: string }, fx: Fixture[]): Promise<ClipItem[]> {
  const src = "yt:" + ch.name;
  const r = await sfetch(src, `https://www.youtube.com/feeds/videos.xml?channel_id=${ch.id}`, { headers: UA });
  if (!r.ok) throw new Error("HTTP " + r.status);
  const feed = await r.text();
  const out: ClipItem[] = [];
  for (const m of feed.matchAll(/<entry>([\s\S]*?)<\/entry>/g)) {
    const vid = (m[1].match(/<yt:videoId>([^<]+)</) || [])[1]; if (!vid) continue;
    const title = ((m[1].match(/<title>([^<]*)<\/title>/) || [])[1] || "").replace(/&amp;/g, "&").replace(/&quot;/g, '"').replace(/&#39;/g, "'").trim();
    const at = Date.parse((m[1].match(/<published>([^<]+)</) || [])[1] || "");
    if (isNaN(at)) continue;
    const kind = kindOf(title);
    if (kind === "other") continue;
    if (ch.region) { stat(src).skippedRegion++; continue; }
    const f = fixtureFor(title, at, fx);
    // A single-goal clip with one club named: kept only once a fixture of that club, in that window, has a scorer it names.
    let fix = f;
    if (!fix && kind === "goal") {
      for (const x of fx.filter((x) => at >= x.start && at <= x.start + 36 * 3600_000)) {
        const gs = await goals(x).catch(() => [] as Goal[]);
        if (gs.length && goalFor(title, null, gs)?.player && /\b(goal|scores|golazo|gol|rete|tor|but|strike|header)\b/.test(en(title))) { fix = x; break; }
      }
    }
    if (!fix) continue;
    out.push({ id: vid, platform: "yt", kind, title, thumb: `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`, slug: `${en(fix.home.name).replace(/ /g, "")}-vs-${en(fix.away.name).replace(/ /g, "")}`,
      home: fix.home.name, away: fix.away.name, at, date: new Date(at + 3 * 3600_000).toISOString().slice(0, 10), source: src, matchId: fix.id, league: fix.league });
  }
  return out;
}

// ---------------- Keyed APIs (used only when their key is set on the server) ----------------
function ytId(u: string): string | null { return (u.match(/(?:youtube\.com\/(?:watch\?v=|embed\/|shorts\/)|youtu\.be\/)([A-Za-z0-9_-]{11})/) || [])[1] || null; }
function fromApi(src: string, id: string, title: string, url: string, embed: string, thumb: string | null, kind: string, home: string, away: string, at: number | null, fx: Fixture[]): ClipItem | null {
  const y = ytId(url) || ytId(embed);
  // Only what plays without a web page: a YouTube video (opened in the YouTube app). Anything else needs a WebView: skipped.
  if (!y) return null;
  const f = fixtureFor(`${home} vs ${away} | ${title}`, at, fx);
  return { id: y, platform: "yt", kind, title, thumb: thumb || `https://i.ytimg.com/vi/${y}/hqdefault.jpg`, slug: f ? `${en(f.home.name).replace(/ /g, "")}-vs-${en(f.away.name).replace(/ /g, "")}` : "",
    home: f?.home.name ?? home, away: f?.away.name ?? away, at, date: at ? new Date(at + 3 * 3600_000).toISOString().slice(0, 10) : null, source: src, matchId: f?.id, league: f?.league, enHome: home, enAway: away };
}

/** Highlightly (key HIGHLIGHTLY_KEY). Its free plan only returns some smaller leagues; Pro covers the big ones. */
export async function highlightly(fx: Fixture[]): Promise<ClipItem[]> {
  const key = Deno.env.get("HIGHLIGHTLY_KEY")!;
  const days = [...new Set(hot(fx, 30).map((f) => new Date(f.start).toISOString().slice(0, 10)))].slice(0, 2);
  const out: ClipItem[] = [];
  for (const d of days) {
    const r = await sfetch("highlightly", `https://soccer.highlightly.net/highlights?date=${d}&limit=40`, { headers: { "x-rapidapi-key": key } });
    if (!r.ok) throw new Error("HTTP " + r.status);
    const j = await r.json();
    for (const h of j?.data || []) {
      const cat = String(h.category || ""); const kind = cat === "goal-clip" ? "goal" : cat === "match-highlights" ? "summary" : kindOf(String(h.title || ""));
      if (kind === "other" || String(h.type) !== "VERIFIED" && kind === "summary") continue;
      const c = fromApi("highlightly", String(h.id), String(h.title || ""), String(h.url || ""), String(h.embedUrl || ""), h.imgUrl || null, kind,
        String(h.match?.homeTeam?.name || ""), String(h.match?.awayTeam?.name || ""), Date.parse(h.match?.date || "") || null, fx);
      if (c) out.push(c);
    }
  }
  return out;
}

/** GOALISE (token GOALISE_TOKEN; a 7-day trial, then paid). */
export async function goalise(fx: Fixture[]): Promise<ClipItem[]> {
  const tok = Deno.env.get("GOALISE_TOKEN")!;
  const from = new Date(Date.now() - 2 * 86400_000).toISOString().slice(0, 10), to = new Date().toISOString().slice(0, 10);
  const out: ClipItem[] = [];
  for (const cat of ["goal-clip", "match-highlights"]) {
    const r = await sfetch("goalise", `https://api.goalise.com/api/v3/highlights?date_from=${from}&date_to=${to}&category=${cat}&timezone=UTC`, { headers: { authorization: `Bearer ${tok}` } });
    if (!r.ok) throw new Error("HTTP " + r.status);
    const j = await r.json();
    for (const h of j?.response || j?.data || []) {
      const blocked: string[] = h.restriction?.blocked_countries || []; const allowed: string[] = h.restriction?.allowed_countries || [];
      if (blocked.includes("SA") || (allowed.length && !allowed.includes("SA"))) { stat("goalise").skippedRegion++; continue; }
      const c = fromApi("goalise", String(h.id), String(h.title || "") + (h.description ? " " + h.description : ""), String(h.url || ""), String(h.embed_url || ""), h.img_url || null,
        cat === "goal-clip" ? "goal" : "summary", String(h.match?.home_team?.name || ""), String(h.match?.away_team?.name || ""), h.match?.timestamp ? h.match.timestamp * 1000 : null, fx);
      if (c) out.push(c);
    }
  }
  return out;
}

/** ScoreBat (token SCOREBAT_TOKEN; the free plan reads its free feed). Its own player needs a web page, so only YouTube ones are kept. */
export async function scorebat(fx: Fixture[]): Promise<ClipItem[]> {
  const tok = Deno.env.get("SCOREBAT_TOKEN")!;
  const r = await sfetch("scorebat", `https://www.scorebat.com/video-api/v3/free-feed/?token=${encodeURIComponent(tok)}`, { headers: UA });
  if (!r.ok) throw new Error("HTTP " + r.status);
  const j = await r.json();
  const out: ClipItem[] = [];
  for (const m of j?.response || []) {
    const [home, away] = String(m.title || "").split(" - ");
    for (const v of m.videos || []) {
      const c = fromApi("scorebat", String(v.id), `${m.title} | ${v.title}`, "", String(v.embed || ""), m.thumbnail || null, /goal/i.test(v.title) ? "goal" : "summary",
        home || "", away || "", Date.parse(m.date || "") || null, fx);
      if (c) out.push(c);
    }
  }
  return out;
}

// ---------------- Link checks ----------------
const probed = new Map<string, { at: number; ok: boolean }>();
/** Is a direct video link still served (a real video answer, not just «200»)? Checked once per 6 hours per link. */
export async function probe(source: string, url: string): Promise<boolean> {
  const p = probed.get(url);
  if (p && Date.now() - p.at < 6 * 3600_000) return p.ok;
  let ok = false;
  try {
    const r = await sfetch(source, url, { headers: { range: "bytes=0-1023", "user-agent": "Mozilla/5.0" } });
    const ct = r.headers.get("content-type") || "";
    // Only the first bytes are read (a server that ignores the range would otherwise send the whole video).
    const reader = r.body?.getReader();
    const first = reader ? (await reader.read()).value ?? new Uint8Array() : new Uint8Array();
    reader?.cancel().catch(() => {});
    const head = new TextDecoder().decode(first.slice(0, 16));
    // MP4 has «ftyp» in its first bytes; an HLS list starts with «#EXTM3U».
    ok = (r.status === 200 || r.status === 206) && (head.includes("ftyp") || head.startsWith("#EXTM3U") || /video\/mp2t/.test(ct));
    if (!ok) stat(source).lastError = `link check: HTTP ${r.status} ${ct}`.slice(0, 120);
  } catch (e) { ok = false; stat(source).lastError = "link check: " + String(e).slice(0, 80); }
  probed.set(url, { at: Date.now(), ok });
  const s = stat(source); s.probed++; if (ok) s.probeOk++; else s.badLinks++;
  return ok;
}

// ---------------- beIN's own X account (its public embed timeline) ----------------
/** The latest posts of an official account, as X's own embedded timeline shows them; only posts with a video. */
export async function xTimeline(src: string, user: string, post: (id: string) => Promise<{ user: string; text: string; at: number; video: string[] } | null>): Promise<ClipItem[]> {
  const r = await sfetch(src, `https://syndication.twitter.com/srv/timeline-profile/screen-name/${user}`, { headers: { "user-agent": "Mozilla/5.0", "accept-language": "ar" } });
  if (!r.ok) throw new Error("HTTP " + r.status);
  const html = await r.text();
  const m = html.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/);
  if (!m) throw new Error("no timeline data");
  const entries = JSON.parse(m[1])?.props?.pageProps?.timeline?.entries ?? [];
  const out: ClipItem[] = [];
  for (const e of entries) {
    const t = e?.content?.tweet; if (!t?.id_str) continue;
    const hasVideo = (t.extended_entities?.media || t.entities?.media || []).some((x: any) => x.type === "video");
    if (!hasVideo) continue;
    const p = await post(t.id_str);
    if (!p || p.user.toLowerCase() !== user.toLowerCase() || !p.video.length) continue;
    const title = p.text.split("\n")[0].replace(/https:\/\/t\.co\/\S+/g, "").trim();
    const kind = kindOf(title);
    if (kind === "other") continue;
    out.push({ id: t.id_str, platform: "x", kind, title, thumb: null, slug: "", home: "", away: "", at: p.at, date: new Date(p.at + 3 * 3600_000).toISOString().slice(0, 10), source: src, video: p.video });
  }
  return out;
}
