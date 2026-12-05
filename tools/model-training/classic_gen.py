#!/usr/bin/env python3
"""Generates synthetic training and held-out evaluation datasets for Classic, Indev, Alpha, Beta, and Beta Modpack bots.

Covers:
1. ModelPlanner PLAN_SYS (exact prompt format: ACTION: <cmd> | REASON: <short reason>)
2. ModelPlanner BP_SYS (validated 5x5x4 ASCII survival buildings matching Blueprint.fromCustomGrid)
3. Short in-character Classic/Alpha/Beta bot chat replies (matching Model.java rules)

Usage:
  python classic_gen.py --out ../../../training/data/classic-train.jsonl --test-out ../../../training/data/classic-test.jsonl
"""
import argparse, json, os, random

PLAN_SYS = (
    "You are the survival brain of an independent Minecraft player bot. "
    "Pick ONE next goal based on state, personality, time of day, and recent failures. "
    "Reply in exactly one line: ACTION: <cmd> | REASON: <short reason>. "
    "Valid <cmd>: mine, wood, farm, hunt, smelt, trade, explore, organize, shelter, "
    "build hut, build house, build barn, build greenhouse, build watchtower, build tower, build wall, build castle, custombuild."
)

BP_SYS = (
    "Design a compact Minecraft survival building as ASCII layers from bottom (y=0) to roof. "
    "Use 5x5 or 7x7 rows, 4 layers tall. Characters: '.' air, '#' cobblestone, '=' planks, '|' log. "
    "Leave interior hollow '.' and front center open. Format:\n"
    "NAME: <short name>\nLAYER 0:\n<rows>\nLAYER 1:\n<rows>\nLAYER 2:\n<rows>\nLAYER 3:\n<rows>"
)

CHAT_SYS = (
    "You are a friendly independent Minecraft player bot in Alpha/Beta/Classic survival. "
    "Reply in ONE short casual sentence (under 15 words), no quotes, no emojis, never say you are an AI."
)

ARCHETYPES = [
    ("architect", "loves designing bases, houses, barns, towers, paths and walls", ["house", "barn", "watchtower", "greenhouse", "tower", "wall", "castle"]),
    ("miner", "loves deep branch mining, lighting tunnels, smelting ores and crafting armour", ["watchtower", "house", "tower", "wall"]),
    ("farmer", "loves wheat farming, greenhouses, barns, baking bread and trading food", ["barn", "greenhouse", "house", "wall"]),
    ("explorer", "loves scouting distant terrain, bridging rivers, mapping caves and building outposts", ["watchtower", "house", "barn", "tower"]),
    ("tinkerer", "loves furnaces, smelting, crafting gear and running modded machines at base", ["house", "greenhouse", "tower", "barn"]),
]

NAMES = ["Tess", "Steve", "Ada", "Brock", "Cleo", "Dax", "Ash", "Bea", "Cody", "Dana", "Eli", "Fern", "Gus", "Hana"]

BLUEPRINT_LIBRARY = [
    ("stone cottage", "architect", [
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["#####", "#...#", "=...=", "#...#", "#####"],
        ["=====", "=====", "=====", "=====", "====="],
    ]),
    ("timber cabin", "architect", [
        ["|=|=|", "=...=", "=...=", "=...=", "|===|"],
        ["|=|=|", "=...=", ".....", "=...=", "|===|"],
        ["|===|", "=...=", "=...=", "=...=", "|===|"],
        ["|===|", "=====", "=====", "=====", "|===|"],
    ]),
    ("mini barn", "farmer", [
        ["|#.#|", "#...#", "#...#", "#...#", "|###|"],
        ["|=|=|", "=...=", "=...=", "=...=", "|===|"],
        ["|===|", "=...=", ".....", "=...=", "|===|"],
        ["=====", "=====", "=====", "=====", "====="],
    ]),
    ("sun greenhouse", "farmer", [
        ["|#.#|", "#...#", "#...#", "#...#", "|###|"],
        ["|...|", ".....", ".....", ".....", "|...|"],
        ["|...|", ".....", ".....", ".....", "|...|"],
        ["=====", "=...=", "=====", "=...=", "====="],
    ]),
    ("stone watchpost", "explorer", [
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["#####", "#...#", ".....", "#...#", "#####"],
        ["#.#.#", ".....", ".....", ".....", "#.#.#"],
    ]),
    ("minehead shack", "miner", [
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["#####", "#...#", "#...#", "#...#", "#####"],
        ["#####", "#===#", "#===#", "#===#", "#####"],
    ]),
    ("forge workshop", "tinkerer", [
        ["|#.#|", "#...#", "#...#", "#...#", "|###|"],
        ["|#.#|", "#...#", ".....", "#...#", "|###|"],
        ["|###|", "=...=", "=...=", "=...=", "|###|"],
        ["#####", "#===#", "#===#", "#===#", "#####"],
    ]),
    ("outpost lodge", "explorer", [
        ["|=|=|", "=...=", "=...=", "=...=", "|===|"],
        ["|=|=|", "=...=", "=...=", "=...=", "|===|"],
        ["|===|", "=...=", ".....", "=...=", "|===|"],
        ["|###|", "#===#", "#===#", "#===#", "|###|"],
    ]),
    ("granary shed", "farmer", [
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["|=|=|", "=...=", "=...=", "=...=", "|===|"],
        ["|===|", "=...=", "=...=", "=...=", "|===|"],
        ["=====", "=====", "=====", "=====", "====="],
    ]),
    ("brick bastion", "miner", [
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["##.##", "#...#", ".....", "#...#", "#####"],
        ["#####", "#...#", "#...#", "#...#", "#####"],
        ["#.#.#", "=.=.=", ".....", "=.=.=", "#.#.#"],
    ]),
    ("tinker lab", "tinkerer", [
        ["|#.#|", "#...#", "#...#", "#...#", "|###|"],
        ["|=|=|", ".....", "=...=", ".....", "|===|"],
        ["|===|", "=...=", "=...=", "=...=", "|===|"],
        ["|===|", "=...=", "=====", "=...=", "|===|"],
    ]),
    ("woodland house", "architect", [
        ["|#.#|", "#...#", "#...#", "#...#", "|###|"],
        ["|=|=|", "=...=", ".....", "=...=", "|===|"],
        ["|===|", "=...=", "=...=", "=...=", "|===|"],
        ["=====", "=====", "=====", "=====", "====="],
    ]),
    ("island lighthouse", "explorer", [
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["##.##", "#...#", ".....", "#...#", "#####"],
        ["|###|", "#...#", ".....", "#...#", "|###|"],
        ["#.#.#", ".....", ".....", ".....", "#.#.#"],
    ]),
    ("hardcore bunker", "miner", [
        ["##.##", "#...#", "#...#", "#...#", "#####"],
        ["#####", "#...#", "#...#", "#...#", "#####"],
        ["#####", "#...#", "#...#", "#...#", "#####"],
        ["#####", "#####", "#####", "#####", "#####"],
    ]),
    ("aether shrine", "architect", [
        ["|#.#|", "#...#", "#...#", "#...#", "|###|"],
        ["|...|", ".....", ".....", ".....", "|...|"],
        ["|===|", "=...=", "=...=", "=...=", "|===|"],
        ["=====", "=...=", "=...=", "=...=", "====="],
    ]),
    ("harbor boathouse", "farmer", [
        ["|=|=|", "=...=", "=...=", "=...=", "|===|"],
        ["|...|", ".....", ".....", ".....", "|...|"],
        ["|===|", "=...=", "=...=", "=...=", "|===|"],
        ["=====", "=====", "=====", "=====", "====="],
    ]),
]


def clean_layer(rows):
    return [r.strip()[:5] for r in rows]


def gen_plan_example(rng):
    name = rng.choice(NAMES)
    arch, trait, builds = rng.choice(ARCHETYPES)
    hp = rng.choice([6, 8, 10, 12, 14, 16, 18, 20, 20, 20])
    night = rng.random() < 0.25
    underground = rng.random() < 0.20
    has_shelter = rng.random() < 0.78
    food = rng.choice([0, 0, 1, 2, 4, 8, 12])
    wood = rng.choice([0, 2, 6, 12, 24, 48])
    cobble = rng.choice([0, 4, 16, 36, 72, 120])
    iron_ore = rng.choice([0, 0, 0, 4, 8, 16])
    coal = rng.choice([0, 2, 8, 16, 32])
    free_slots = rng.choice([1, 2, 6, 12, 20, 28])
    peer_near = rng.random() < 0.22
    built_count = rng.randint(0, 7)
    failed = rng.choice([None, None, None, "mine", "wood", "farm", "build", "explore"])

    # Decide optimal action following clear survival + archetype + reflection rules
    if not has_shelter and (night or (wood >= 12 or cobble >= 24)):
        if wood < 8 and cobble < 20:
            act, reason = "wood", "need logs to build first shelter"
        else:
            act, reason = "build hut", "need a safe starter shelter"
    elif night and has_shelter and not underground and (hp < 18 or rng.random() < 0.75):
        act, reason = "shelter", "night outside so stay safe indoors"
    elif (hp <= 12 or food == 0) and failed != "farm" and failed != "hunt":
        if arch == "farmer" or rng.random() < 0.55:
            act, reason = "farm", "low on food so harvest wheat for bread"
        else:
            act, reason = "hunt", "low health and food so hunt for meat"
    elif free_slots <= 2:
        act, reason = "organize", "inventory nearly full so store items at base"
    elif iron_ore >= 4 and coal >= 2 and (arch in ("tinkerer", "miner") or rng.random() < 0.65):
        act, reason = "smelt", "smelt raw ores at base furnace"
    elif wood < 6 and failed != "wood":
        act, reason = "wood", "low on timber for tools and builds"
    elif peer_near and (cobble >= 32 or food >= 8 or coal >= 16) and rng.random() < 0.5:
        act, reason = "trade", "nearby neighbour bot can swap surplus supplies"
    else:
        # Archetype-weighted productive work avoiding recent failure
        if arch == "architect":
            if cobble >= 40 and wood >= 16 and failed != "build":
                if rng.random() < 0.25:
                    act, reason = "custombuild", "design a unique building for the base"
                else:
                    b = builds[built_count % len(builds)]
                    act, reason = f"build {b}", f"expand base with a new {b}"
            elif failed != "mine":
                act, reason = "mine", "gather cobblestone for the next build"
            else:
                act, reason = "wood", "gather planks and logs for building"
        elif arch == "miner":
            if failed != "mine":
                act, reason = "mine", "branch mine for iron, coal and diamonds"
            elif iron_ore >= 2:
                act, reason = "smelt", "process mined ores while mine recovers"
            else:
                act, reason = "explore", "find a fresh cave or hillside to mine"
        elif arch == "farmer":
            if failed != "farm" and rng.random() < 0.65:
                act, reason = "farm", "tend crops and keep bread stocked"
            elif cobble >= 32 and wood >= 16 and failed != "build":
                b = rng.choice(["barn", "greenhouse"])
                act, reason = f"build {b}", f"add a {b} beside the farm"
            else:
                act, reason = "wood", "gather wood for farm buildings and tools"
        elif arch == "explorer":
            if failed != "explore" and rng.random() < 0.65:
                act, reason = "explore", "scout nearby terrain and spot ores"
            elif cobble >= 32 and failed != "build":
                act, reason = "build watchtower", "build a lookout watchtower"
            else:
                act, reason = "mine", "stock up on stone and iron for trips"
        else:  # tinkerer
            if iron_ore >= 2 and coal >= 1:
                act, reason = "smelt", "run base furnaces and machines"
            elif failed != "mine" and rng.random() < 0.6:
                act, reason = "mine", "mine ores and coal for smelting"
            elif cobble >= 36 and wood >= 16 and failed != "build":
                b = rng.choice(["house", "greenhouse", "tower"])
                act, reason = f"build {b}", f"expand workshop base with a {b}"
            else:
                act, reason = "wood", "collect fuel and planks for crafting"

    state = (
        f"Health: {hp}/20. Time: {'night' if night else 'day'}. "
        f"Location: {'underground mine' if underground else 'surface'}. "
        f"Shelter: {'yes' if has_shelter else 'none'} (built {built_count} structures). "
        f"Inventory: {wood} wood, {cobble} cobble, {coal} coal, {iron_ore} raw ore, {food} food, {free_slots} free slots. "
        f"Nearby peer bot: {'yes' if peer_near else 'no'}."
    )
    if failed:
        state += f" Recent failure: {failed} failed twice recently."
    user = f"Bot: {name} ({arch}, {trait}).\n{state}\nPick the smartest next action."
    reply = f"ACTION: {act} | REASON: {reason}"
    return {"messages": [
        {"role": "system", "content": PLAN_SYS},
        {"role": "user", "content": user},
        {"role": "assistant", "content": reply},
    ], "kind": "classic_plan", "expected_action": act}


def gen_blueprint_example(rng):
    bp_name, bp_arch, layers = rng.choice(BLUEPRINT_LIBRARY)
    bot_name = rng.choice(NAMES)
    clean = [clean_layer(l) for l in layers]
    lines = [f"NAME: {bp_name}"]
    for i, layer in enumerate(clean):
        lines.append(f"LAYER {i}:")
        lines.extend(layer)
    user = f"Design a neat small {bp_arch} survival building (5x5, 4 layers tall) for {bot_name}."
    return {"messages": [
        {"role": "system", "content": BP_SYS},
        {"role": "user", "content": user},
        {"role": "assistant", "content": "\n".join(lines)},
    ], "kind": "classic_blueprint"}


CHAT_PAIRS = [
    ("who are you", "{name} here, an independent {arch} building up my own survival base."),
    ("what are you doing", "Working on my {task} right now while daylight holds."),
    ("diary", "Finished my {build}, lit up the mine tunnel, and stocked the chest."),
    ("what did you find", "Found iron ore and coal in my branch mine under the hill."),
    ("hi", "Hey there! Just expanding my base over this way."),
    ("good job", "Thanks! Next up I want to add a {build} and more torches."),
    ("careful at night", "Got it, I will head inside my shelter and shut the door at dusk."),
    ("trade?", "Sure, I have spare {item} if you want to swap."),
    ("how is your base", "Coming along well, got a chest, furnace, cobble path, and a {build}."),
    ("watch out for creepers", "Already backing off whenever one gets close!"),
    ("ready for the aether?", "Always ready for the Aether, let us stock up on Ambrosium and Zanite first."),
    ("should we raid a battle tower?", "Gear up with food and torches first, the Battle Tower Golem hits hard at the top."),
    ("have you seen tropicraft yet?", "Love Tropicraft, palm islands and bamboo make great beach outposts."),
    ("what about the twilight forest?", "Keep torches handy for Twilight Forest hollow hills and watch the boss lairs."),
    ("how do we form a party?", "Run /bot party to bring a three bot squad for bodyguard, base defense, and gathering."),
    ("are we playing hardcore?", "True one life in Hardcore, so stay indoors at night and check /hof for fallen heroes."),
    ("where do my items go if i die?", "Softcore saves your gear in a death chest where you fall unless you turned it off."),
    ("what is our next goal?", "Check the pinned goal line at the top or press K to see all pack goals."),
    ("how do i bring you to the next era?", "Use /bot export here, then /bot import in the next era so I keep my keepsake and diary."),
    ("remember classic and indev?", "Sure do, we built our first shelter in Classic and settled a finite island in Indev."),
    ("how do indev scenarios work?", "Press F8 or run /scenario to pick Castaway, Paradise, Sky, Woods, Hell, or Flat islands."),
    ("what comforts are in alpha golden age?", "Press G for waypoints, the top compass strip, /recipes, death chest, and optional /rest."),
    ("how do i set a waypoint in alpha?", "Use /wp add home to save your spot and follow it on the top compass strip."),
    ("can we write a journal in beta?", "Craft a Book and Quill to log coords, shrines, and boss runs right in game."),
    ("how do i craft copper tools?", "Smelt copper ore from Not Copper Tools and check Always More Items for the recipes."),
    ("found a mineshaft!", "Nice find, watch for cave spawners and grab rails and chests along the tunnels."),
    ("elemental arrows worth making?", "Definitely, fire and lightning arrows make quick work of Battle Towers and Aether bosses."),
    ("can we play on lan?", "BetaLAN lets you open a singleplayer Beta world straight to LAN from the pause menu."),
]


def gen_chat_example(rng):
    name = rng.choice(NAMES)
    arch, trait, builds = rng.choice(ARCHETYPES)
    q, tpl = rng.choice(CHAT_PAIRS)
    task = rng.choice(["wheat farm", "branch mine", "cobble path", "new barn", "iron smelting", "perimeter torches", "Aether gear prep", "island settlement"])
    build = rng.choice(builds)
    item = rng.choice(["bread", "coal", "cobblestone", "iron ingots", "wood logs", "torches", "Zanite", "copper ingots"])
    ans = tpl.format(name=name, arch=arch, task=task, build=build, item=item)
    user = f"Bot: {name} ({arch}). Player says: {q}"
    return {"messages": [
        {"role": "system", "content": CHAT_SYS},
        {"role": "user", "content": user},
        {"role": "assistant", "content": ans},
    ], "kind": "classic_chat"}


def write_jsonl(path, rows):
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=True) + "\n")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--test-out", required=True)
    ap.add_argument("--plans", type=int, default=4000)
    ap.add_argument("--blueprints", type=int, default=800)
    ap.add_argument("--chats", type=int, default=2200)
    ap.add_argument("--seed", type=int, default=42)
    a = ap.parse_args()

    rng = random.Random(a.seed)
    train_rows = (
        [gen_plan_example(rng) for _ in range(a.plans)]
        + [gen_blueprint_example(rng) for _ in range(a.blueprints)]
        + [gen_chat_example(rng) for _ in range(a.chats)]
    )
    rng.shuffle(train_rows)

    trng = random.Random(a.seed + 999)
    test_rows = (
        [gen_plan_example(trng) for _ in range(250)]
        + [gen_blueprint_example(trng) for _ in range(50)]
    )
    write_jsonl(a.out, train_rows)
    write_jsonl(a.test_out, test_rows)
    print(f"Wrote {len(train_rows)} train rows -> {a.out}")
    print(f"Wrote {len(test_rows)} test rows -> {a.test_out}")


if __name__ == "__main__":
    main()
