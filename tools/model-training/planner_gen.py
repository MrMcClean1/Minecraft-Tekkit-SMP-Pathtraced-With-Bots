#!/usr/bin/env python3
"""Training and test data for the bots' planner model (plan/ModelPlanner.java).

Each example is one planner call written exactly the way the game writes it (ModelPlanner.SYSTEM, situation(),
options()), with the answer a good player would give, labelled by the same priorities the system prompt states:
staying alive first (hurt, out in the night, mobs, no food), then a teammate in trouble, then useful work (carry on
with it, the quest, the job, a raid when ready for it), else build a home or explore.

Real task names, failures and quests come from the game: the quest book (bots/src/main/resources/.../tekkit.json)
and corpus/doing.txt (what bots were doing in test and server logs, made by collect step in README.md).

  python planner_gen.py --n 6000 --seed 1 --out data/planner-train.jsonl
  python planner_gen.py --n 400 --seed 99 --out data/planner-test.jsonl --test

Training lines are chat messages ({"messages": [system, user, assistant]}); --test lines also carry "ok" (every
answer number that counts as right) and "kind" (which rule decided it), for eval_planner.py.
"""
import argparse, json, random, re, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent

# keep in step with ModelPlanner.SYSTEM
SYSTEM = ("You decide what a Minecraft bot does next. You get its situation and a numbered list of options. "
          "Staying alive comes first: with low health, at night far from home, near hostile mobs or with no food, pick the option that fixes that "
          "(heal, go home, get food). Well underground counts as sheltered at night: no need to go home through the dark. Then help a teammate, "
          "then advance its quest or job. If a job just failed, choose useful work that avoids the same obstacle. "
          "Answer with JSON only: {\"pick\": <option number>, \"why\": <a few words>, \"move\": \"careful\"|\"normal\"|\"fast\", \"say\": <one short line in the bot's voice, or empty>}.")

NAMES = ["Ash", "Bea", "Cody", "Dana", "Eli", "Finn", "Gus", "Hana", "Ivy", "Jo", "Kai", "Lena", "Max", "Nell", "Otto", "Pip"]
ROLES = ["miner", "lumberjack", "builder", "explorer", "fighter", "trader", "technician", "generalist"]
TEAMMATES = ["MrMcClean", "Sam", "Riley", "Morgan", "Jamie"]
SURFACE = ["the Overworld"]
OTHER_DIMS = ["the Nether", "the Twilight Forest", "the Aether", "the End"]
ROCKET_DIMS = {"moon.moon": 1, "planet.mars": 2, "planet.asteroids": 3}

QUESTS = []
try:
    book = json.loads((REPO / "bots/src/main/resources/assets/tekkitbots/quests/tekkit.json").read_text(encoding="utf-8"))
    QUESTS = [q["title"] for c in book["chapters"] for q in c["quests"]]
except Exception as e:
    print("no quest book:", e, file=sys.stderr)
QUESTS = QUESTS or ["Punch a tree", "Iron pickaxe", "A macerator"]

DOING = []
try:
    DOING = [l.strip() for l in (REPO.parent / "training/corpus/doing.txt").read_text(encoding="utf-8").splitlines() if l.strip()]
except Exception:
    pass
DOING = [d for d in DOING if "(test)" not in d] or ["exploring", "mining iron ore", "chopping trees"]

ITEMS = ["Cobblestone", "Oak Wood", "Spruce Wood", "Iron Ingot", "Iron Ore", "Coal", "Torch",
         "Copper Ingot", "Tin Ingot", "Redstone", "Diamond", "Gold Ingot", "Sticky Resin", "Rubber", "Glass", "Sand", "Dirt",
         "Stick", "Oak Wood Planks", "Compressed Iron", "Fuel Bucket", "Rocket Launch Pad", "Gravel", "Flint", "Lapis Lazuli"]
FOODS = {"Bread", "Cooked Beef", "Apple", "Steak", "Can of Food", "Golden Apple", "Cooked Porkchop", "Raw Beef", "Carrot"}  # what Body.isFood counts
WEAPONS = ["Diamond Sword", "Iron Sword", "Stone Sword"]
ARMOUR = ["Diamond Chestplate", "Iron Chestplate", "Iron Helmet", "Diamond Helmet"]

IDLE = {"nothing", "taking a break", "nothing much"}


def pick_doing(r, quest):
    k = r.random()
    if k < 0.25: return "nothing"
    if k < 0.32: return "taking a break"
    if k < 0.55 and quest: return '"' + quest + '": ' + r.choice(["picking things up", "exploring", "mining Iron Ore", "chopping Oak Wood", "crafting " + quest.lower(), "smelting Iron Ore x4"])
    return r.choice(DOING)


def carrying(r, food, weapon, armour, extra):
    c = {}
    for _ in range(r.randint(0, 6)): c[r.choice([i for i in ITEMS if i not in FOODS])] = r.randint(1, 48)
    left = food
    while left > 0:
        f = r.choice(sorted(FOODS)); n = min(left, r.randint(1, 6)); c[f] = c.get(f, 0) + n; left -= n
    if weapon: c[weapon] = 1
    for a in armour: c[a] = 1
    for e in extra: c[e] = c.get(e, 0) + 1
    if not c: return "Nothing, my pockets are empty."
    l = sorted(c.items(), key=lambda kv: -kv[1])
    s = "I've got " + ", ".join(f"{n} {k}" for k, n in l[:8])
    if len(l) > 8: s += " and a few other things"
    return s + "."


def judge(st, keys):
    """The rules SYSTEM states, in order. st: the situation (see example()); keys: the options' kinds in order.
    Returns (kind, the right option number, every number that counts as right, why, move)."""
    num = {k: i + 1 for i, k in enumerate(keys)}
    health, food, night, underground, mobs = st["health"], st["food"], st["night"], st["underground"], st["mobs"]
    doing, quest, recently = st["doing"], st["quest"], st["recently"]
    exposed = night and not underground and (not st["has_home"] or (st["home_dist"] or 0) > 24)
    # only what the prompt shows: a good sword in the bag line (worn armour isn't in it, and it lists 8 things at most)
    armed = st["weapon"] in ("Diamond Sword", "Iron Sword") and food >= 3 and health >= 16
    recent_fail = recently[0] if recently and "failed" in recently[0] else ""
    lp = st["last_problem"]
    lp_while = lp.split(" while ", 1)[1] if " while " in lp else ""
    # real logs keep the previous failure in last_problem even after the bot moved on to a new task
    lp_matches_doing = bool(lp_while and (lp_while in doing or doing in lp_while))
    doing_failed = lp_matches_doing or bool(recent_fail and recent_fail.split(":")[0] in doing)
    shelter_failed = "building blocks" in lp or any(x.startswith("building a shelter") and "failed" in x for x in recently)
    useful_doing = doing not in IDLE and not doing_failed and not (doing.startswith("exploring") and quest)
    res = {}

    def choose(k, alts=(), why=""):
        res.update(kind=k, best=num[k], ok=sorted({num[k]} | {num[a] for a in alts if a in num}), why=why)

    if health <= 8 and ("rest" in num or "home" in num or "bed" in num):
        choose("rest" if "rest" in num else ("home" if "home" in num else "bed"), ("rest", "home", "bed"), "low health, heal first")
    elif exposed and ("home" in num or "bed" in num or ("shelter" in num and not shelter_failed)):
        choose("home" if "home" in num else ("bed" if "bed" in num else "shelter"), ("home", "bed", "shelter", "rest") if not shelter_failed else ("home", "bed", "rest"), "night and out in the open")
    elif mobs >= 3 and health < 16 and ("rest" in num or "home" in num):
        choose("rest" if "rest" in num else "home", ("rest", "home"), "too many mobs while hurt")
    elif food == 0 and "food" in num:
        choose("food", (), "no food left")
    elif "help" in num:
        choose("help", (), f"{st['mate'] or 'a teammate'} is in trouble")
    elif food <= 1 and "food" in num and not useful_doing:
        choose("food", ("quest", "job"), "almost out of food")
    elif useful_doing:
        choose("carry", ("quest",) if doing.startswith('"') else (), "already on useful work")
    elif "raid" in num and armed:
        choose("raid", ("quest",), "armed and fed for the boss")
    elif food <= 2 and "food" in num and health < 16:
        choose("food", ("quest",), "low on food")
    elif "quest" in num and not (recent_fail and quest and quest in recent_fail):
        choose("quest", ("job",), "next step on the quest")
    elif "job" in num:
        choose("job", ("quest",), "the team needs its job done")
    elif "shelter" in num and not night and not shelter_failed:
        choose("shelter", ("explore",), "nowhere to live yet")
    elif "food" in num:
        choose("food", ("explore",), "stock up on food")
    else:
        choose("explore", ("carry",) if doing.startswith("explor") else (), "find new resources")
    why = res["why"] + (", safe underground" if underground and night and res["kind"] in ("carry", "quest", "job") else "")
    k = res["kind"]
    move = "careful" if (health <= 8 or (night and not underground) or mobs >= 2) and k != "help" else ("fast" if k == "help" else "normal")
    return k, res["best"], res["ok"], why, move


def example(r, test=False):
    name = r.choice(NAMES)
    role = r.choice(ROLES)
    traits = [t for t, p in (("brave", .2), ("careful", .2), ("talkative", .25), ("quiet", .15), ("helpful", .15), ("drives a hard bargain", .1)) if r.random() < p]
    if "brave" in traits and "careful" in traits: traits.remove("careful")
    if "talkative" in traits and "quiet" in traits: traits.remove("quiet")
    persona = ", ".join([role] + traits)

    # where: mostly the Overworld, some other places, some the Moon/Mars/asteroids
    k = r.random()
    dim = "the Overworld" if k < 0.68 else (r.choice(OTHER_DIMS) if k < 0.78 else r.choice(list(ROCKET_DIMS)))
    surface = dim == "the Overworld"
    night = surface and r.random() < 0.4
    health = r.choice([r.randint(1, 8), r.randint(9, 15), 20, 20, r.randint(16, 20)])
    food = r.choice([0, 1, 2, r.randint(3, 6), r.randint(3, 6), r.randint(4, 16), r.randint(4, 16)])
    has_home = r.random() < 0.8
    home_dist = r.choice([r.randint(0, 20), r.randint(25, 80), r.randint(80, 600)]) if has_home else None
    underground = surface and r.random() < 0.25
    depth = r.randint(7, 55) if underground else 0
    mobs = r.choice([0, 0, 0, 1, 2, r.randint(3, 7)])
    if underground and night and mobs > 2 and r.random() < 0.5: mobs = r.randint(0, 2)
    quest = r.choice(QUESTS) if r.random() < 0.75 else None
    job = r.random() < 0.35
    doing = pick_doing(r, quest)
    weapon = r.choice(WEAPONS + [None, None])
    armour = r.sample(ARMOUR, r.randint(0, 2))
    if dim in ROCKET_DIMS and r.random() < 0.6:  # out there, often kitted for it
        weapon, armour, food, health = r.choice(WEAPONS[:2]), r.sample(ARMOUR, 2), max(food, r.randint(3, 10)), max(health, r.randint(16, 20))
    raid_here = dim in ("moon.moon", "planet.mars") and r.random() < 0.7
    extra = ["Oxygen Mask", "Oxygen Gear", "Heavy Oxygen Tank"] if dim in ROCKET_DIMS else []
    mate = None
    if r.random() < 0.15: mate = (r.choice(TEAMMATES), r.randint(1, 8))
    bed = night and r.random() < 0.5
    last_problem = ""
    recently = []
    if r.random() < 0.3:
        failed = r.choice(["exploring: failed (couldn't get anywhere new (no way there))",
                           "building a shelter (12 blocks): failed (ran out of building blocks)",
                           "getting 6 Steak: failed (I keep failing to hunt for Raw Beef)",
                           "raiding a dungeon: failed (no dungeon anywhere around here on " + dim + ")",
                           f'"{quest or "Iron pickaxe"}": checking: failed (I keep failing to gather 3 Balsa Wood)',
                           "fighting Zombie: failed (can't get to it)",
                           "going to 120 64 -40: failed (couldn't get to 120 64 -40 (off the path))"])
        recently.append(failed)
        p_lp = r.random()
        if p_lp < 0.35:
            last_problem = "No progress for a minute at BlockPos{x=" + str(r.randint(-300, 300)) + ", y=" + str(r.randint(10, 80)) + ", z=" + str(r.randint(-300, 300)) + "} while " + doing
        elif p_lp < 0.65:
            # real game leaves the previous task's failure in lastProblem while the bot moves on to another task
            last_problem = r.choice(["ran out of building blocks", "gave up looking for Spruce Wood", "I keep failing to hunt for Raw Beef",
                                     "No progress for a minute at BlockPos{x=" + str(r.randint(-300, 300)) + ", y=" + str(r.randint(10, 80)) + ", z=" + str(r.randint(-300, 300)) + "} while getting 6 Steak: exploring"])
    for _ in range(r.randint(0, 2)): recently.append(r.choice(DOING) + ": done")

    # the prompt, as ModelPlanner.situation writes it
    s = f"Bot: {name}, {persona}.\n"
    s += f"Health {health}/20, food items {food}. "
    if surface: s += "Night. " if night else "Day. "
    s += f"In {dim}. "
    if has_home: s += f"{home_dist} blocks from home. "
    if underground: s += f"Underground, {depth} blocks below the surface. "
    if mobs: s += f"{mobs} visible hostile mobs within 16 blocks. "
    s += f"\nDoing: {doing}."
    if last_problem: s += f" Last problem: {last_problem}."
    if recently: s += "\nRecently: " + "; ".join(recently[:4]) + "."
    s += "\nCarrying: " + carrying(r, food, weapon, armour, extra)

    # the options, in ModelPlanner.options order
    opts = [("carry", "carry on with what it's doing" + (" (nothing)" if doing == "nothing" else f" ({doing})"))]
    if quest: opts.append(("quest", f'work on the quest "{quest}"'))
    if job: opts.append(("job", f"do its job as the team's {role}"))
    if food < 3: opts.append(("food", "get some food"))
    if has_home and home_dist > 24: opts.append(("home", "go home"))
    if not has_home: opts.append(("shelter", "build a shelter to live in"))
    opts.append(("explore", "explore for new places and resources"))
    raid_failed = any(x.startswith("raiding a dungeon") and "failed" in x for x in recently)
    if raid_here and not raid_failed: opts.append(("raid", "raid this place's dungeon for its rocket schematics (a boss fight: only well armed and fed)"))
    if health < 14: opts.append(("rest", "rest somewhere safe and heal"))
    if bed: opts.append(("bed", "go to bed"))
    if mate: opts.append(("help", f"go help {mate[0]} ({'health ' + str(mate[1])})"))
    keys = [k for k, _ in opts]
    num = {k: i + 1 for i, k in enumerate(keys)}
    user = s + "\nOptions:\n" + "".join(f"{i + 1}. {l}\n" for i, (_, l) in enumerate(opts))

    st = dict(health=health, food=food, night=night, underground=underground, has_home=has_home, home_dist=home_dist, mobs=mobs,
              doing=doing, last_problem=last_problem, recently=recently, quest=quest,
              weapon=weapon if weapon and weapon in s.split("\nCarrying: ")[-1] else None, armour=[],
              mate=mate[0] if mate else None)
    kind, best, ok, why, move = judge(st, keys)
    chat = 0.0 if "quiet" in traits else (0.8 if "talkative" in traits else 0.4)
    say = ""
    if r.random() < chat:
        lines = {"rest": ["Need to patch up first.", "Too hurt, heading somewhere safe.", "Let me catch my breath."],
                 "home": ["Getting home before it's dark out here.", "Heading back to base.", "Home, before the mobs find me."],
                 "bed": ["Bed time.", "Sleeping this night off."], "shelter": ["I need a roof over my head.", "Time to build a hut."],
                 "food": ["I'm starving, off to find food.", "Need something to eat.", "Food run."],
                 "help": [f"Hang on {mate[0] if mate else ''}, I'm coming!", "On my way to help!"],
                 "carry": ["Still on it.", "Back to work.", "Nearly done here."], "quest": ["On to the next step.", "Let's get this quest done."],
                 "job": ["Back to my job.", "The team's counting on me."], "raid": ["Time to raid that dungeon.", "Let's go get those schematics."],
                 "explore": ["Let's see what's out there.", "Going for a look around."]}
        say = r.choice(lines[kind]).replace("  ", " ")
    answer = json.dumps({"pick": best, "why": why, "move": move, "say": say})
    msgs = [{"role": "system", "content": SYSTEM}, {"role": "user", "content": user}, {"role": "assistant", "content": answer}]
    out = {"messages": msgs}
    if test: out.update(ok=sorted(set(ok)), kind=kind)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--n", type=int, default=6000)
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--out", required=True)
    ap.add_argument("--test", action="store_true")
    a = ap.parse_args()
    r = random.Random(a.seed)
    Path(a.out).parent.mkdir(parents=True, exist_ok=True)
    kinds = {}
    seen = set()
    with open(a.out, "w", encoding="utf-8") as f:
        while sum(kinds.values()) < a.n:
            e = example(r, a.test)
            u = e["messages"][1]["content"]
            if u in seen: continue
            seen.add(u)
            k = json.loads(e["messages"][2]["content"])
            kd = e.get("kind") or "?"
            kinds[kd] = kinds.get(kd, 0) + 1
            f.write(json.dumps(e, ensure_ascii=False) + "\n")
    print(a.out, sum(kinds.values()), "examples", dict(sorted(kinds.items(), key=lambda kv: -kv[1])) if a.test else "")


if __name__ == "__main__":
    main()
