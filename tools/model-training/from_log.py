#!/usr/bin/env python3
"""Real planner calls from a game, as training data: reads logs/tekkitbots-prompts.log (logPrompts=true in
tekkitbots.cfg), keeps the planner's calls (the system prompt that says "JSON only"), reads each situation back out of
the prompt and labels it with planner_gen.judge, the same rules the made-up examples use. The model's own answer is
kept alongside, so the cases it got wrong can be counted.

  python from_log.py <prompts.log> [more logs] --out data/planner-real.jsonl
"""
import argparse, json, re, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import planner_gen as G

OPTION_KINDS = [("carry", r"^carry on with what it's doing"), ("quest", r"^work on the quest "), ("job", r"^do its job as the team's "),
                ("food", r"^get some food$"), ("home", r"^go home$"), ("shelter", r"^build a shelter to live in$"),
                ("explore", r"^explore for new places"), ("raid", r"^raid this place's dungeon"), ("rest", r"^rest somewhere safe"),
                ("bed", r"^go to bed$"), ("help", r"^go help ")]


def parse(user):
    """The situation and option kinds from a planner prompt (ModelPlanner.situation + options), or None."""
    if "\nOptions:\n" not in user: return None
    sit, opts = user.split("\nOptions:\n", 1)
    g = lambda p, d=None: (re.search(p, sit).group(1) if re.search(p, sit) else d)
    keys = []
    for line in opts.strip().splitlines():
        label = re.sub(r"^\d+\. ", "", line.strip())
        k = next((k for k, p in OPTION_KINDS if re.search(p, label)), None)
        if k is None: return None  # an option this script doesn't know: leave the case out
        keys.append(k)
    carrying = g(r"\nCarrying: (.*)", "")
    weapon = next((w for w in G.WEAPONS if w in carrying), None)
    armour = [a for a in G.ARMOUR if a in carrying]
    doing = g(r"\nDoing: (.*?)\.(?: Last problem:|$|\n)", "nothing")
    recently = g(r"\nRecently: (.*)\.", "")
    st = dict(health=int(g(r"Health (\d+)/20", 20)), food=int(g(r"food items (\d+)", 0)), night=" Night. " in sit,
              underground="Underground, " in sit, has_home=" blocks from home." in sit, home_dist=int(g(r"(\d+) blocks from home", 0)),
              mobs=int(g(r"(\d+) visible hostile mobs", 0)), doing=doing, last_problem=g(r"Last problem: (.*?)\.(?:\n|$)", "") or "",
              recently=[x for x in recently.split("; ") if x], quest=None,
              weapon=weapon, armour=armour, mate=None)
    if "quest" in keys: st["quest"] = re.search(r'work on the quest "([^"]+)"', opts).group(1) if re.search(r'work on the quest "([^"]+)"', opts) else None
    if "help" in keys: st["mate"] = re.search(r"go help (\S+)", opts).group(1) if re.search(r"go help (\S+)", opts) else None
    return st, keys


def entries(path):
    """(system, user, reply) for each call in the log LocalModel.logPrompt writes ("=== date model", SYSTEM:, USER:, REPLY:)."""
    text = Path(path).read_text(encoding="utf-8", errors="replace")
    for block in re.split(r"(?m)^=== ", text)[1:]:
        m = re.search(r"\nSYSTEM: (.*?)\nUSER: (.*?)\nREPLY: (.*)", block, re.S)
        if m: yield m.group(1), m.group(2), m.group(3).strip()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("logs", nargs="+")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    n = agree = skipped = 0
    with open(a.out, "w", encoding="utf-8") as f:
        for p in a.logs:
            for system, user, reply in entries(p):
                if "JSON only" not in system or "decide what a Minecraft bot does next" not in system: continue
                got = parse(user)
                if not got: skipped += 1; continue
                st, keys = got
                kind, best, ok, why, move = G.judge(st, keys)
                try: theirs = int(json.loads(reply[reply.index("{"):reply.rindex("}") + 1])["pick"])
                except Exception: theirs = None
                agree += theirs in ok
                n += 1
                ans = json.dumps({"pick": best, "why": why, "move": move, "say": ""})
                f.write(json.dumps({"messages": [{"role": "system", "content": G.SYSTEM}, {"role": "user", "content": user},
                                                 {"role": "assistant", "content": ans}], "ok": ok, "kind": kind, "model_pick": theirs}) + "\n")
    print(f"{n} planner calls ({skipped} left out), the model's own pick was right in {agree}")


if __name__ == "__main__":
    main()
