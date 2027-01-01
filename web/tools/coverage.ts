// Before/after coverage of goal clips and summaries over recent finished matches (run by hand, not in CI):
//   deno run -A web/tools/coverage.ts <before.json> <after.json> [perLeague=20]
// before.json / after.json: a /clips answer ({items}). Both sets are tied to matches and goals by the same engine
// (lib/goals.ts), so the difference is the sources, not the matching. Direct links are checked for a real video answer.
import { fixtureById, goals, probe, tieClips } from "../lib/clipsources.ts";
import type { ClipItem } from "../lib/clipstore.ts";
import type { Fixture, Goal } from "../lib/goals.ts";

const [beforeFile, afterFile, per = "20"] = Deno.args;
const PER = Number(per);
const LEAGUES = ["eng.1", "esp.1", "uefa.champions", "ita.1", "ger.1", "fra.1", "ksa.1", "uefa.europa"];
const UA = { "user-agent": "WatchHub/1.0 (coverage check)" };

async function recent(league: string): Promise<Fixture[]> {
  const out: Fixture[] = [];
  for (let d = 0; d < 35 && out.length < PER; d++) {
    const day = new Date(Date.now() - d * 86400_000).toISOString().slice(0, 10).replace(/-/g, "");
    const j = await fetch(`https://site.api.espn.com/apis/site/v2/sports/soccer/${league}/scoreboard?dates=${day}`, { headers: UA }).then((r) => r.json()).catch(() => null);
    for (const e of j?.events || []) {
      if (e?.status?.type?.state !== "post") continue;
      const f = await fixtureById(league, String(e.id));
      if (f && out.length < PER) out.push(f);
    }
  }
  return out;
}

async function measure(items: ClipItem[], fx: Fixture[], gmap: Map<string, Goal[]>, check: boolean) {
  const copy = items.map((c) => ({ ...c, goalIdx: undefined, goalMinute: undefined, player: undefined, matchId: c.matchId && fx.some((f) => f.id === c.matchId) ? c.matchId : undefined })) as ClipItem[];
  await tieClips(copy, fx);
  let goalsAll = 0, covered = 0, summaries = 0, probed = 0, playable = 0, delaySum = 0, delayN = 0;
  const bySource: Record<string, number> = {};
  for (const f of fx) {
    const gs = gmap.get(f.id) ?? [];
    goalsAll += gs.length;
    const mine = copy.filter((c) => c.matchId === f.id);
    if (mine.some((c) => c.kind.startsWith("summary"))) summaries++;
    for (const g of gs) {
      const c = mine.find((c) => c.kind === "goal" && c.goalIdx === g.idx);
      if (!c) continue;
      covered++; bySource[c.source || "?"] = (bySource[c.source || "?"] ?? 0) + 1;
      if (c.at) { delaySum += Math.max(0, c.at - g.approxAt); delayN++; }
      if (check && c.video?.length) { probed++; if (await probe("check", c.video[0])) playable++; }
    }
  }
  return { goalsAll, covered, summaries, probed, playable, delayMin: delayN ? Math.round(delaySum / delayN / 60_000) : null, bySource };
}

const before = (JSON.parse(await Deno.readTextFile(beforeFile)).items ?? []) as ClipItem[];
const after = (JSON.parse(await Deno.readTextFile(afterFile)).items ?? []) as ClipItem[];
const rows: string[] = [];
for (const lg of LEAGUES) {
  const fx = await recent(lg);
  const gmap = new Map<string, Goal[]>();
  for (const f of fx) gmap.set(f.id, await goals(f));
  const b = await measure(before, fx, gmap, false);
  const a = await measure(after, fx, gmap, true);
  const pct = (x: number, y: number) => y ? Math.round(100 * x / y) + "%" : "—";
  rows.push([lg, fx.length, a.goalsAll, `${b.covered} (${pct(b.covered, b.goalsAll)})`, `${a.covered} (${pct(a.covered, a.goalsAll)})`,
    `${b.summaries}→${a.summaries}/${fx.length}`, a.probed ? `${a.playable}/${a.probed}` : "—", a.delayMin ?? "—", JSON.stringify(a.bySource)].join(" | "));
  console.error("done", lg);
}
console.log("league | matches | goals | before | after | summaries before→after | direct links OK | avg delay (min) | goals by source (after)");
console.log(rows.join("\n"));
