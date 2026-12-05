function assertEquals(a: unknown, b: unknown) { if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(`expected ${JSON.stringify(b)}, got ${JSON.stringify(a)}`); }
import { ClipItem, mergeClips, prune } from "./clipstore.ts";

const item = (over: Partial<ClipItem> = {}): ClipItem => ({ id: "1", platform: "x", kind: "goal", title: "t", thumb: null, slug: "", home: "A", away: "B", at: Date.now(), date: null, video: ["https://v/1.mp4"], ...over });

Deno.test("an empty source answer removes nothing", () => {
  const s = new Map<string, ClipItem>();
  mergeClips(s, [item(), item({ id: "2" })]);
  const r = mergeClips(s, []);
  assertEquals(s.size, 2); assertEquals(r.added + r.updated, 0);
});
Deno.test("a partial answer is merged with what was stored", () => {
  const s = new Map<string, ClipItem>();
  mergeClips(s, [item({ id: "1" }), item({ id: "2" })]);
  mergeClips(s, [item({ id: "3" })]);
  assertEquals([...s.keys()].sort(), ["x:1", "x:2", "x:3"]);
});
Deno.test("a null or empty field never replaces a good one", () => {
  const s = new Map<string, ClipItem>();
  mergeClips(s, [item({ team: "home", commentator: "سليمان" })]);
  mergeClips(s, [item({ team: "", commentator: null, video: [], thumb: null })]);
  const c = s.get("x:1")!;
  assertEquals(c.team, "home"); assertEquals(c.commentator, "سليمان"); assertEquals(c.video, ["https://v/1.mp4"]);
});
Deno.test("a fresh link renews an expired one", () => {
  const s = new Map<string, ClipItem>();
  mergeClips(s, [item({ video: ["https://v/old.mp4"] })]);
  mergeClips(s, [item({ video: ["https://v/new.mp4"] })]);
  assertEquals(s.get("x:1")!.video, ["https://v/new.mp4"]);
});
Deno.test("old items are pruned, undated ones kept", () => {
  const s = new Map<string, ClipItem>();
  const old = Date.now() - 60 * 86400_000;
  mergeClips(s, [item({ id: "a", at: old }), item({ id: "b", at: null, date: null })]);
  s.get("x:b")!.firstSeen = Date.now();
  assertEquals(prune(s, 45), 1); assertEquals([...s.keys()], ["x:b"]);
});
