import { AR_NAMES, foldAr } from "./arnames.ts";
// Ties a clip to its match and to the exact goal it shows, from ESPN's own fixtures and goal events.
// Pure functions (no network) so they can be tested; the fetching lives in clipsources.ts.

export type Side = "home" | "away";
export type Team = { id: string; name: string; short: string; abbr: string };
export type Fixture = { id: string; league: string; home: Team; away: Team; start: number; state: string; score: [number, number] };
export type Goal = {
  /** order in the match (0-based) */ idx: number; minute: string; min: number; side: Side; player: string;
  own: boolean; pen: boolean; /** running score after this goal, home-away */ score: string; /** this club's n-th goal */ nth: number;
  /** rough wall-clock time of the goal */ approxAt: number;
};

/** Latin letters only, lower case, accents removed («Atlético» → «atletico»). */
export function en(s: string): string {
  return s.normalize("NFD").replace(/\p{Mn}+/gu, "").toLowerCase().replace(/ø/g, "o").replace(/ß/g, "ss").replace(/[^a-z0-9]+/g, " ").trim();
}
/** Arabic, with the letter forms that vary folded together and «ال» dropped from the start. */
export function ar(s: string): string {
  return s.replace(/ـ/g, "").replace(/[ً-ْ]/g, "").replace(/[أإآ]/g, "ا").replace(/ى/g, "ي").replace(/ة/g, "ه").trim();
}

// Words that say nothing about which club it is.
const GENERIC = new Set(["fc", "cf", "afc", "sc", "ac", "as", "ss", "us", "club", "de", "del", "la", "le", "real", "united", "city", "town", "athletic",
  "sporting", "calcio", "1", "04", "05", "07", "1899", "1846", "1909", "1913", "hotspur", "and", "hove", "albion", "wanderers", "rovers", "county", "the", "saint", "st", "olympique",
  // shared by two clubs: never enough on its own
  "manchester", "madrid", "milan", "sheffield", "bristol", "borussia", "nottingham", "west", "queens", "paris", "lyon"]);
// Names the clubs go by that ESPN does not give.
const ALIASES: Record<string, string[]> = {
  "paris saint germain": ["psg"], "internazionale": ["inter"], "tottenham hotspur": ["spurs", "tottenham"], "manchester united": ["man utd", "man united"],
  "manchester city": ["man city"], "wolverhampton wanderers": ["wolves"], "nottingham forest": ["forest", "nottm forest"], "atletico madrid": ["atleti", "atletico"],
  "borussia monchengladbach": ["gladbach", "monchengladbach"], "bayer leverkusen": ["leverkusen"], "bayern munich": ["bayern", "bayern munchen", "fc bayern"],
  "borussia dortmund": ["dortmund", "bvb"], "rb leipzig": ["leipzig"], "eintracht frankfurt": ["frankfurt"], "ac milan": ["milan"], "as roma": ["roma"],
  "ss lazio": ["lazio"], "ssc napoli": ["napoli"], "athletic club": ["athletic bilbao", "athletic club"], "real betis": ["betis"], "celta vigo": ["celta"],
  "brighton hove albion": ["brighton"], "west ham united": ["west ham"], "newcastle united": ["newcastle"], "leeds united": ["leeds"], "afc bournemouth": ["bournemouth"],
  "olympique de marseille": ["marseille", "om"], "olympique lyonnais": ["lyon", "ol"], "as monaco": ["monaco"], "losc lille": ["lille"], "stade rennais": ["rennes"],
  "1 fc union berlin": ["union berlin"], "vfb stuttgart": ["stuttgart"], "tsg hoffenheim": ["hoffenheim"], "fsv mainz 05": ["mainz"], "vfl wolfsburg": ["wolfsburg"],
};

/** The ways a title can name this club, longest first. */
export function teamKeys(t: Team): string[] {
  const out = new Set<string>();
  for (const n of [t.name, t.short]) {
    const k = en(n); if (k.length >= 3) out.add(k);
    for (const [full, al] of Object.entries(ALIASES)) if (k === full || en(full) === k) al.forEach((a) => out.add(a));
    // «Real Sociedad» → «sociedad»; «Leeds United» → «leeds»: the one telling word, when there is one.
    const words = k.split(" ").filter((w) => w.length >= 4 && !GENERIC.has(w));
    if (words.length === 1) out.add(words[0]);
  }
  return [...out].sort((a, b) => b.length - a.length);
}

/** Where in the (normalised) text this club is named, or -1. Whole words only; Arabic names too («وليدز» counts). */
export function mention(text: string, t: Team): number {
  const s = " " + en(text) + " ";
  for (const k of teamKeys(t)) {
    const i = s.indexOf(" " + k + " ");
    if (i >= 0) return i;
  }
  if (/[\u0600-\u06FF]/.test(text)) {
    const a = " " + foldAr(text).replace(/[^\u0621-\u064A\s]/g, " ") + " ";
    const names = [...(AR_NAMES[en(t.name)] ?? []), ...(AR_NAMES[en(t.short)] ?? [])].map(foldAr);
    for (const n of names.sort((x, y) => y.length - x.length)) {
      const re = new RegExp(`(?:^|\\s)(?:و|ل|ب|و?ل|ف|و?لل)?${n.replace(/^ال/, "(?:ال)?")}(?=\\s|$)`);
      const m = re.exec(a);
      if (m) return 1000 + m.index;
    }
  }
  return -1;
}

/**
 * The fixture a title is about: both clubs named (a highlights title), or, for a single-goal clip, one club plus the scorer
 * of one of that club's goals. Only fixtures in the time window are looked at; two fixtures matching is no answer.
 */
export function fixtureFor(title: string, at: number | null, fixtures: Fixture[], window = 40 * 3600_000): Fixture | null {
  const near = fixtures.filter((f) => at == null || (at >= f.start - 3600_000 && at <= f.start + window));
  const both = near.filter((f) => mention(title, f.home) >= 0 && mention(title, f.away) >= 0);
  if (both.length === 1) return both[0];
  if (both.length > 1) return both.sort((a, b) => Math.abs((at ?? b.start) - b.start) - Math.abs((at ?? a.start) - a.start)).pop()!;
  // A live goal post names one club only («بارنز يمنح نيوكاسل التقدم»): the one match of that club being played when it was posted.
  if (at != null) {
    const playing = fixtures.filter((f) => at >= f.start && at <= f.start + 3 * 3600_000 && (mention(title, f.home) >= 0 || mention(title, f.away) >= 0));
    if (playing.length === 1) return playing[0];
  }
  return null;
}

/** Minute written in a title: «23'», «45+2'», «min. 23», «في الدقيقة 23». */
export function titleMinute(title: string): number | null {
  const m = title.match(/(\d{1,3})(?:\s*\+\s*\d{1,2})?\s*['’′]/) || title.match(/\bmin\.?\s*(\d{1,3})\b/i) || title.match(/الدقيقه?\s*(\d{1,3})/);
  return m ? Number(m[1]) : null;
}
/** A score written in a title: «(2-1)», «2 - 1». */
export function titleScore(title: string): [number, number] | null {
  const m = title.match(/(?<!\d)(\d{1,2})\s*[-–:]\s*(\d{1,2})(?!\d)/);
  return m ? [Number(m[1]), Number(m[2])] : null;
}

/** The consonants of a name, so «Watkins» and «واتكينز» both read «tkns». */
export function skeleton(s: string): string {
  const t = s.normalize("NFD").replace(/\p{Mn}+/gu, "").toLowerCase();
  let out = "";
  for (let i = 0; i < t.length; i++) {
    const ch = t[i];
    let c: string | null = null;
    switch (ch) {
      case "ب": case "پ": case "b": c = "b"; break;
      case "p": c = t[i + 1] === "h" ? "f" : "b"; break;
      case "ت": case "ط": case "t": c = "t"; break;
      case "د": case "ض": case "ذ": case "d": c = "d"; break;
      case "ك": case "ق": case "غ": case "گ": case "خ": case "k": case "q": case "g": c = "k"; break;
      case "c": c = "eiy".includes(t[i + 1] ?? "") ? "s" : "k"; break;
      case "ج": case "j": c = "j"; break;
      case "س": case "ص": case "ز": case "ث": case "ش": case "s": case "z": case "x": c = "s"; break;
      case "ف": case "ڤ": case "f": case "v": c = "f"; break;
      case "ل": case "l": c = "l"; break;
      case "م": case "m": c = "m"; break;
      case "ن": case "n": c = "n"; break;
      case "ر": case "r": c = "r"; break;
    }
    if (c && !out.endsWith(c)) out += c;
  }
  return out;
}

/** Where the title names this player (word position, any of his names of 4+ letters, Latin or Arabic letters), or -1. */
export function playerPos(title: string, player: string): number {
  const keys = player.split(/[\s-]+/).filter((w) => w.length >= 4).map((w) => ({ en: en(w), sk: skeleton(w) }));
  if (!keys.length) return -1;
  const words = title.split(/[\s،,.:!؟"«»|()\-]+/).filter(Boolean);
  for (let i = 0; i < words.length; i++) {
    const w = words[i];
    if (/[\u0600-\u06FF]/.test(w)) {
      // The word as written and without a joined «و/ل/ب» in front: «بوتر» is Potter, «لويس» is Lewis (stripping alone lost them).
      const a = ar(w); const forms = new Set([skeleton(a), skeleton(a.replace(/^(لل|ل|ب|و)/, ""))]);
      const same = (sk: string) => sk.length >= 3 && keys.some((k) => k.sk.length >= 3 && (sk === k.sk || (sk.length >= 4 && k.sk.length >= 4 && (sk.startsWith(k.sk) || k.sk.startsWith(sk)))));
      if ([...forms].some(same)) return i;
    } else {
      const e = en(w);
      if (e.length >= 4 && keys.some((k) => k.en === e)) return i;
    }
  }
  return -1;
}
export const namesPlayer = (title: string, player: string) => playerPos(title, player) >= 0;

/** ESPN's key events → the match's goals, in order, with the running score and each club's count. */
export function goalsFrom(keyEvents: any[], f: Fixture): Goal[] {
  const out: Goal[] = [];
  let h = 0, a = 0; const nth = { home: 0, away: 0 };
  for (const k of keyEvents || []) {
    if (!k?.scoringPlay) continue;
    const type = String(k?.type?.type || "") + " " + String(k?.type?.text || "");
    if (/disallow|cancel|no goal|var/i.test(type)) continue;   // a goal ruled out is not a goal
    const teamId = String(k?.team?.id || "");
    const side: Side | null = teamId === f.home.id ? "home" : teamId === f.away.id ? "away" : null;
    if (!side) continue;
    const own = /own/i.test(type);
    if (side === "home") h++; else a++;
    nth[side]++;
    const minute = String(k?.clock?.displayValue || "");
    const nums = (minute.match(/\d+/g) || []).map(Number);
    const base = nums[0] ?? 0;
    out.push({
      idx: out.length, minute, min: base, side, player: String(k?.participants?.[0]?.athlete?.displayName || ""), own, pen: /penalty/i.test(type),
      score: `${h}-${a}`, nth: nth[side], approxAt: f.start + (base + (base > 45 ? 15 : 0) + (nums[1] ?? 0)) * 60_000,
    });
  }
  return out;
}

/**
 * Which goal a single-goal clip shows. In order: the scorer it names (then the minute or score it gives, then the
 * post time); the minute it gives; the score it gives; and only for a post that carries its own time and names no other
 * scorer, the goal just before it was posted. Null when none of that holds (it is never guessed).
 */
/**
 * «هدف النصر الأول» / «الهدف الثاني للهلال» / «ثالث أهداف الاتحاد»: which club's how-manyth goal a title names, or null.
 * The club must be named right by the ordinal, so «الشوط الأول» or a club only named elsewhere never counts.
 */
export function ordinalGoal(title: string, f: Fixture): { side: Side; nth: number } | null {
  const a = " " + foldAr(ar(title)).replace(/[^\u0621-\u064A\s]/g, " ").replace(/\s+/g, " ") + " ";
  const w = ["اول", "ثاني", "ثالث", "رابع", "خامس", "سادس", "سابع"];
  const o = "(اول|ثاني|ثالث|رابع|خامس|سادس|سابع)";
  const pats = [
    new RegExp(` هدف (\\S+(?: \\S+)?) ال${o}(?:ه)? `),          // هدف النصر الأول
    new RegExp(` الهدف ال${o}(?:ه)? (?:ل|لل)(\\S+(?: \\S+)?) `),  // الهدف الثاني للهلال
    new RegExp(` (?:ال)?${o} اهداف (\\S+(?: \\S+)?) `),           // ثالث أهداف الاتحاد
  ];
  for (const [i, re] of pats.entries()) {
    const m = re.exec(a); if (!m) continue;
    const [club, ord] = i === 0 ? [m[1], m[2]] : [m[2], m[1]];
    const words = club.split(" ");
    for (const n of [club, words[0]]) {
      const h = mention("ال" + n.replace(/^ال/, ""), f.home) >= 0 || mention(n, f.home) >= 0;
      const aw = mention("ال" + n.replace(/^ال/, ""), f.away) >= 0 || mention(n, f.away) >= 0;
      if (h !== aw) return { side: h ? "home" : "away", nth: w.indexOf(ord) + 1 };
    }
  }
  return null;
}

export function goalFor(title: string, at: number | null, goals: Goal[], used: Set<number> = new Set(), f?: Fixture): Goal | null {
  if (!goals.length) return null;
  const free = goals.filter((g) => !used.has(g.idx));
  const minute = titleMinute(title);
  const score = titleScore(title);
  const byScore = (l: Goal[]) => score ? l.filter((g) => g.score === `${score[0]}-${score[1]}` || g.score === `${score[1]}-${score[0]}`) : [];
  let named = free.filter((g) => g.player && namesPlayer(title, g.player));
  // «Rüdiger heads in from Arda Güler's cross»: the scorer is named first, the one who set it up after.
  if (new Set(named.map((g) => g.player)).size > 1) {
    const first = Math.min(...named.map((g) => playerPos(title, g.player)));
    named = named.filter((g) => playerPos(title, g.player) === first);
  }
  const scorers = new Set(named.map((g) => g.player));
  if (scorers.size === 1) {
    if (named.length === 1) return named[0];
    const m = minute != null ? named.find((g) => Math.abs(g.min - minute) <= 1) : null;
    if (m) return m;
    const s = byScore(named); if (s.length === 1) return s[0];
    if (at != null) { const before = named.filter((g) => g.approxAt <= at + 5 * 60_000); if (before.length) return before[before.length - 1]; }
    return named[0];
  }
  if (scorers.size > 1) return null;
  // A title that names a scorer of this match who is not among the free goals is about a goal already tied.
  if (goals.some((g) => g.player && namesPlayer(title, g.player))) return null;
  if (minute != null) { const m = free.filter((g) => Math.abs(g.min - minute) <= 1); if (m.length === 1) return m[0]; }
  if (f) { const o = ordinalGoal(title, f); if (o) return free.find((g) => g.side === o.side && g.nth === o.nth) ?? null; }
  const s = byScore(free); if (s.length === 1) return s[0];
  if (at != null) {
    const near = free.filter((g) => at >= g.approxAt - 5 * 60_000 && at <= g.approxAt + 30 * 60_000);
    if (near.length) return near[0];
  }
  return null;
}

/** What a clip's title says it is. */
export function kindOf(title: string): "goal" | "summary" | "other" {
  // «⚽️ | هدف …» / «🎥 ملخص …»: what is in front of the first letter (emoji, bars) says nothing.
  const t = en(title); const a = ar(title.replace(/^[^\p{L}\p{N}]+/u, ""));
  if (/^(اهداف|ملخص)|ملخص مباراه|اهداف مباراه/.test(a) || /\b(highlights|resumen|sintesi|extended|recap|zusammenfassung|resume)\b/.test(t)) {
    if (/\b(press conference|rueda de prensa|conferenza|reaction|interview|preview|previa)\b/.test(t)) return "other";
    return "summary";
  }
  if (/يهدر|اهدار|العارضه|القائم|يتصدي|تصدي|ينقذ|يحرم|الغاء|ملغي/.test(a) && !/يسجل|سجل/.test(a)) return "other";
  if (/^هدف|يسجل|يفتتح|يضاعف|يعادل|يدرك|يمنح|يقلص/.test(a) || /\b(goal|scores|golazo|gol|gool|rete|tor|but|strike|header|equaliser|equalizer|winner|brace|hat trick)\b/.test(t)) return "goal";
  return "other";
}
