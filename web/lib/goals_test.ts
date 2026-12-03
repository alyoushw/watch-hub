// deno test web/lib — regression checks for tying clips to matches and goals.
import { assertEquals } from "jsr:@std/assert@1";
import { Fixture, fixtureFor, goalFor, goalsFrom, kindOf, mention, namesPlayer } from "./goals.ts";
import { ClipItem, mergeClips } from "./clipstore.ts";

const T = (id: string, name: string, short = name) => ({ id, name, short, abbr: "" });
const city: Fixture = { id: "1", league: "eng.1", home: T("382", "Manchester City", "Man City"), away: T("357", "Leeds United", "Leeds"), start: Date.parse("2026-12-02T19:30Z"), state: "post", score: [2, 0] };
const utd: Fixture = { id: "2", league: "eng.1", home: T("361", "Newcastle United", "Newcastle"), away: T("360", "Manchester United", "Man United"), start: Date.parse("2026-12-02T20:15Z"), state: "post", score: [1, 1] };
const rso: Fixture = { id: "3", league: "esp.1", home: T("89", "Real Sociedad"), away: T("86", "Real Madrid"), start: Date.parse("2026-12-02T18:00Z"), state: "post", score: [0, 4] };
const atm: Fixture = { id: "4", league: "esp.1", home: T("83", "Barcelona"), away: T("1068", "Atlético Madrid", "Atlético"), start: Date.parse("2026-12-02T20:00Z"), state: "post", score: [2, 1] };
const fx = [city, utd, rso, atm];
const ev = (min: string, team: string, player: string, type = "goal") => ({ scoringPlay: true, type: { type, text: type }, team: { id: team }, clock: { displayValue: min }, participants: [{ athlete: { displayName: player } }] });

Deno.test("clubs sharing a city word are not mixed up", () => {
  assertEquals(mention("Manchester United vs Newcastle highlights", city.home), -1);
  assertEquals(fixtureFor("Real Sociedad 0-4 Real Madrid | LaLiga Highlights", Date.parse("2026-12-02T21:00Z"), fx)?.id, "3");
  assertEquals(fixtureFor("Barcelona 2-1 Atletico Madrid highlights", Date.parse("2026-12-02T22:30Z"), fx)?.id, "4");
  assertEquals(fixtureFor("NEWCASTLE - MAN UNITED | HIGHLIGHTS", Date.parse("2026-12-02T22:30Z"), fx)?.id, "2");
  // Arabic titles
  assertEquals(fixtureFor("ملخص مباراة مانشستر سيتي وليدز يونايتد | الدوري الإنجليزي - الجولة 13", Date.parse("2026-12-02T22:02Z"), fx)?.id, "1");
  assertEquals(fixtureFor("ملخص مباراة ريال سوسييداد وريال مدريد | الدوري الإسباني", Date.parse("2026-12-02T21:50Z"), fx)?.id, "3");
  assertEquals(fixtureFor("ملخص مباراة نيوكاسل ومانشستر يونايتد", Date.parse("2026-12-02T22:50Z"), fx)?.id, "2");
  assertEquals(mention("ليلة كروية", T("9", "Lille")), -1);
  // one club named, posted while its match was on
  assertEquals(fixtureFor("⚽️ هارفي بارنز يمنح نيوكاسل هدف التقدم! 🔥", Date.parse("2026-12-02T20:50Z"), fx)?.id, "2");
  assertEquals(fixtureFor("⚽️ هارفي بارنز يمنح نيوكاسل هدف التقدم! 🔥", Date.parse("2026-12-05T20:50Z"), fx), null);
  // an old meeting of the same clubs (outside the window) is not this match
  assertEquals(fixtureFor("Man City 3-1 Leeds highlights", Date.parse("2026-10-02T22:30Z"), fx), null);
});

Deno.test("goals: order, running score, own goals, ruled-out goals", () => {
  const g = goalsFrom([ev("28'", "382", "Enzo Fernández"), { scoringPlay: false, type: { type: "substitution" } }, ev("40'", "382", "Erling Haaland"),
    ev("55'", "382", "X", "goal---disallowed"), ev("70'", "357", "Ethan Ampadu", "own-goal")], city);
  assertEquals(g.map((x) => [x.minute, x.side, x.score, x.nth, x.own]), [["28'", "home", "1-0", 1, false], ["40'", "home", "2-0", 2, false], ["70'", "away", "2-1", 1, true]]);
});

Deno.test("a clip goes to the goal it names, never a guess", () => {
  const g = goalsFrom([ev("28'", "382", "Enzo Fernández"), ev("40'", "382", "Erling Haaland")], city);
  assertEquals(goalFor("⚽️ شاهد هدف هالاند في شباك ليدز يونايتد! 🔥", Date.parse("2026-12-02T20:20Z"), g)?.minute, "40'");
  assertEquals(goalFor("Haaland makes it two! | Man City v Leeds", null, g)?.minute, "40'");
  assertEquals(goalFor("Enzo Fernández opens the scoring 28'", null, g)?.minute, "28'");
  // a clip naming a goal already tied gives nothing for the others
  assertEquals(goalFor("Haaland again", null, g, new Set([1])), null);
  // nothing said, no time: no tie
  assertEquals(goalFor("What a goal!", null, g), null);
  // the scorer is named before the one who set it up
  const rm = goalsFrom([ev("51'", "86", "Eduardo Camavinga"), ev("65'", "86", "Antonio Rüdiger"), ev("71'", "86", "Arda Güler")], rso);
  assertEquals(goalFor("🔥 روديغر يضاعف تقدم ريال مدريد برأسية قوية بعد عرضية متقنة من أردا غولر", null, rm)?.minute, "65'");
  // two goals by the same player: the minute decides
  const two = goalsFrom([ev("10'", "382", "Erling Haaland"), ev("80'", "382", "Erling Haaland")], city);
  assertEquals(goalFor("Haaland 80'", null, two)?.idx, 1);
});

Deno.test("Arabic names reach Latin ones", () => {
  assertEquals(namesPlayer("رافينيا يمنح برشلونة التقدم", "Raphinha"), true);
  assertEquals(namesPlayer("هدف هالاند", "Enzo Fernández"), false);
});

Deno.test("kinds", () => {
  assertEquals(kindOf("REAL SOCIEDAD 0 - 4 REAL MADRID | RESUMEN LALIGA EA SPORTS"), "summary");
  assertEquals(kindOf("ملخص مباراة مانشستر سيتي وليدز يونايتد | الدوري الإنجليزي"), "summary");
  assertEquals(kindOf("REAL SOCIEDAD vs REAL MADRID | RUEDA DE PRENSA"), "other");
  assertEquals(kindOf("Schick scores his 100th Bundesliga goal!"), "goal");
  assertEquals(kindOf("القائم يحرم اتلتيكو مدريد من تسجيل هدف امام برشلونة"), "other");
});

Deno.test("merge never loses a tie or a clip", () => {
  const store = new Map<string, ClipItem>();
  const c: ClipItem = { id: "a", platform: "x", kind: "goal", title: "t", thumb: null, slug: "", home: "", away: "", at: 1, date: null, matchId: "1", goalIdx: 0 };
  mergeClips(store, [c]);
  mergeClips(store, [{ ...c, matchId: undefined, goalIdx: undefined, title: "" }]);
  const s = store.get("x:a")!;
  assertEquals([s.matchId, s.goalIdx, s.title], ["1", 0, "t"]);
  mergeClips(store, []);
  assertEquals(store.size, 1);
});
