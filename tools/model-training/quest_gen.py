#!/usr/bin/env python3
"""Quest objectives as chat training data: a player asks a bot about the pack's quests (what one needs, what comes
before it, what it opens up, what to do next) and the bot answers in the game's chat format (one short sentence,
then ACTION: none), with facts only from the quest book and the game's own item names.

The prompt is written the way ModelChat.reply writes it (SHARED_SYSTEM, "You are ... Personality ... Right now you
are ... Your current quest: ... Health ... It is day. <bag>", the memory line, "<player> says: ...").

  python quest_gen.py --items <instance>\\.minecraft\\tekkitbots-test\\<run>\\items.txt --n 3000 --out data\\quest-train.jsonl
  python quest_gen.py --items ... --n 300 --seed 99 --test --out data\\quest-test.jsonl

--test lines carry "must" (the words a right answer has to contain, for eval_chat.py). Both sets cover every quest;
the test set's ways of asking are its own (every 4th phrasing), so it checks the quest book was learned.
"""
import argparse, json, random, re, zlib
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent

# keep in step with ModelChat.SHARED_SYSTEM
SYSTEM = ("You play a character in a Minecraft 1.12.2 Tekkit modpack world (IndustrialCraft 2 Classic, BuildCraft, "
          "Galacticraft, Thaumcraft, ProjectE, Twilight Forest, Aether and more). You talk in the game's chat like a friendly human player: "
          "one short casual sentence, at most 20 words, no emojis, no quotation marks, never say you are an AI. "
          "Talk to the player, never to yourself or about yourself in the third person, and don't make up coordinates. "
          "If the player's message points back at the recent chat (it, that, the stuff), answer about what was said there, using what you are doing and carrying. "
          "Then on a new line write ACTION: and exactly one of: none, follow, stay, come, home, explore, build, sleep, team, "
          "bring <count> <item>, get <count> <item>, give <count> <item>. Choose none for small talk and questions; only pick an action when the player clearly asks you to do it.")

DIMS = {-1: "the Nether", 1: "the End", 7: "the Twilight Forest", 4: "the Aether", -28: "the Moon", -29: "Mars", -30: "the asteroids"}
ORE = {"ore:logWood": "logs", "ore:plankWood": "planks", "ore:ingotIron": "iron ingots", "ore:ingotCopper": "copper ingots",
       "ore:ingotTin": "tin ingots", "ore:ingotBronze": "bronze ingots", "ore:gemDiamond": "diamonds", "ore:dustRedstone": "redstone",
       "ore:cobblestone": "cobblestone", "ore:itemRubber": "rubber", "ore:gemLapis": "lapis lazuli", "ore:ingotGold": "gold ingots",
       "ore:blockGlass": "glass", "ore:stone": "stone", "ore:sand": "sand", "ore:gravel": "gravel"}
NAMES = ["Ash", "Bea", "Cody", "Dana", "Eli", "Finn", "Gus", "Hana"]
PLAYERS = ["MrMcClean", "Sam", "Riley", "Morgan", "Jamie"]
PERSONAS = ["miner", "lumberjack, talkative", "builder, careful", "explorer, brave", "technician, helpful", "generalist", "trader, quiet"]
DOING = ["idle", "exploring", "mining iron ore at 120 40 -30", "chopping trees", "picking things up", "smelting Iron Ore x4", "farming the town field: farming (3 wheat so far)"]


def load_names(path):
    names = {}
    if path and Path(path).is_file():
        for line in open(path, encoding="utf-8", errors="replace"):
            p = line.rstrip("\n").split("\t")
            if len(p) >= 2: names.setdefault(p[0], p[1])
    return names


def item_name(names, iid):
    if iid in ORE: return ORE[iid]
    if ":" not in iid: return {"food": "pieces of food"}.get(iid, iid.replace("_", " "))
    if iid.startswith("ore:"): return re.sub(r"(?<!^)([A-Z])", r" \1", iid[4:]).lower()
    k = iid if iid.count(":") == 2 else iid + ":0"
    n = names.get(k) or names.get(iid)
    return n or iid.split(":")[1].replace("_", " ")


def task_text(names, t):
    n = t.get("count", 1)
    if t["type"] in ("item", "craft", "smelt", "place"):
        what = item_name(names, t["item"])
        verb = {"item": "get", "craft": "craft", "smelt": "smelt", "place": "place"}[t["type"]]
        art = "an" if what[:1].lower() in "aeiou" else "a"
        return f"{verb} {n} {what}" if n > 1 else f"{verb} {art} {what}" if not what.endswith("s") else f"{verb} {what}"
    if t["type"] == "kill": return f"kill {n} {t.get('entity', 'mob').split(':')[-1].replace('_', ' ')}" + ("s" if n > 1 else "")
    if t["type"] == "visit": return "go to " + DIMS.get(t.get("dim"), "dimension " + str(t.get("dim")))
    if t["type"] == "depth": return f"dig down to y {t.get('y', t.get('depth', 12))}"
    return t["type"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--items", default="")
    ap.add_argument("--n", type=int, default=3000)
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--out", required=True)
    ap.add_argument("--test", action="store_true")
    a = ap.parse_args()
    names = load_names(a.items)
    book = json.loads((REPO / "bots/src/main/resources/assets/tekkitbots/quests/tekkit.json").read_text(encoding="utf-8"))
    quests, chapter_of = {}, {}
    for c in book["chapters"]:
        for q in c["quests"]: quests[q["id"]] = q; chapter_of[q["id"]] = c["title"]
    unlocks = {k: [q for q in quests.values() if k in q.get("requires", [])] for k in quests}
    # every quest is in both sets (the model has to know them all); the test set asks in its own words (every 4th
    # way of asking is only in the test set), so a right answer means it knows the quest, not the sentence
    pool = list(quests.values())
    PHR = {"needs": ["what does the {t} quest need?", "how do I finish {t}?", "what's {t} about", "what do i have to do for {t}",
                     "explain the {t} quest", "tell me what {t} wants", "what's required for {t}?", "{t} quest, what do I do"],
           "before": ["what do I need to do before {t}?", "what comes before {t}", "can I start {t} yet?", "what unlocks {t}?",
                      "which quests lead to {t}", "is {t} locked?", "what do I finish first to get {t}?", "{t} needs what done first"],
           "opens": ["what does {t} unlock?", "what's after {t}", "what comes next after {t}?", "what does finishing {t} open up?",
                     "once {t} is done what can I do", "where does {t} lead", "what follows {t} in the quest book?", "{t} leads to what"],
           "next": ["what should we do next?", "what's our next quest?", "what are you working on?", "what's next on the list",
                    "which quest now?", "what are we doing next", "any idea what's next for us?", "what quest are we on"],
           "chapter": ["which part of the quest book is {t} in?", "where's {t} in the quest book", "what chapter has {t}?", "which section is {t} under"]}
    PHR = {k: [x for i, x in enumerate(v) if (i % 4 == 3) == a.test] for k, v in PHR.items()}
    r = random.Random(a.seed)
    out, seen = [], set()
    while len(out) < a.n and len(seen) < a.n * 20:
        q = r.choice(pool)
        title, tasks = q["title"], "; ".join(task_text(names, t) for t in q["tasks"])
        reqs = [quests[x]["title"] for x in q.get("requires", []) if x in quests]
        opens = [x["title"] for x in unlocks[q["id"]]]
        kind = r.choice(["needs", "needs", "before", "opens", "next", "chapter"])
        current = title if kind == "next" or r.random() < 0.3 else r.choice(list(quests.values()))["title"]
        if kind == "needs":
            ask = r.choice(PHR["needs"]).format(t=title)
            say, must = f"For {title} you need to {tasks}.", [w for w in re.findall(r"[A-Za-z]{4,}", tasks)][:2]
        elif kind == "before":
            ask = r.choice(PHR["before"]).format(t=title)
            say = (f"{title} needs {', '.join(reqs[:-1]) + ' and ' + reqs[-1] if len(reqs) > 1 else reqs[0]} done first." if reqs else f"Nothing first, you can start {title} right away.")
            must = [w for r_ in reqs for w in re.findall(r"[A-Za-z]{4,}", r_)][:2] or ["right away"]
        elif kind == "opens":
            ask = r.choice(PHR["opens"]).format(t=title)
            say = (f"After {title} you can do {', '.join(opens[:3])}." if opens else f"{title} doesn't lead to another quest, it's an end of its line.")
            must = [w for o in opens[:1] for w in re.findall(r"[A-Za-z]{4,}", o)][:1] or ["end"]
        elif kind == "next":
            ask = r.choice(PHR["next"])
            say = f"I'm on {title}, we need to {tasks}." if "working on" in ask else f"Next is {title}: {tasks}."
            must = [w for w in re.findall(r"[A-Za-z]{4,}", title)][:1]
        else:
            ask = r.choice(PHR["chapter"]).format(t=title)
            say, must = f"{title} is in the {chapter_of[q['id']]} chapter.", [w for w in re.findall(r"[A-Za-z]{4,}", chapter_of[q["id"]])][:1]
        say = say[0].upper() + say[1:]
        bot, player = r.choice(NAMES), r.choice(PLAYERS)
        inv = r.choice(["Nothing, my pockets are empty.", "I've got 12 Cobblestone, 4 Bread, 3 Iron Ingot.", "I've got 32 Oak Wood, 6 Coal, 1 Iron Pickaxe."])
        ctx = (f"You are {bot}. Personality: {r.choice(PERSONAS)}. Right now you are {r.choice(DOING)}. Your current quest: {current}. "
               f"Health {r.choice([20, 20, 17, 12])}/20. It is {r.choice(['day', 'day', 'night'])}. {inv}"
               f"\nHow you feel about {player}: {r.choice(['friendly', 'neutral', 'good friends'])}. \n{player} says: {ask}")
        if ctx in seen: continue
        seen.add(ctx)
        e = {"messages": [{"role": "system", "content": SYSTEM}, {"role": "user", "content": ctx}, {"role": "assistant", "content": say + "\nACTION: none"}]}
        if a.test: e.update(kind=kind, must=must)
        out.append(e)
    Path(a.out).parent.mkdir(parents=True, exist_ok=True)
    with open(a.out, "w", encoding="utf-8") as f:
        for e in out: f.write(json.dumps(e, ensure_ascii=False) + "\n")
    print(a.out, len(out), "examples from", len(pool), "quests")


if __name__ == "__main__":
    main()
