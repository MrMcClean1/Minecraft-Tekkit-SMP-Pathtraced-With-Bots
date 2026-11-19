"""Minecraft history museum: the same 128 x 128 plot written for Classic 0.24, Indev 0.31, Alpha 1.1.2, Beta 1.7.3
and Tekkit (1.12.2). A house built only from Classic 0.24's blocks, and one row of pedestals per era with the
blocks that era brought; a version shows only the pedestals it has blocks for, so the empty ones say what came
later. Alpha, Beta and Tekkit get signs; Classic and Indev have none, MUSEUM.txt explains those.

    python museum.py <out folder> --template <a COPY of a Tekkit level.dat>

Writes (nothing in the game folders; install.py copies them in):
    <out>/classic/levels/level0.dat + levels.txt    (MCPHackers LaunchWrapper's "Load level" slot 1)
    <out>/indev/levels/level0.dat + levels.txt
    <out>/alpha/Museum/      (Alpha 1.1.2 opens saves/World1..World5 only: install.py picks a free one)
    <out>/beta/Museum/
    <out>/tekkit/Museum/
Classic needs Java 11+ (to run OldLevels.java) and the c0.24_st_03 jar from MultiMC's libraries.
"""
import argparse, copy, gzip, json, os, random, struct, subprocess, sys, zlib
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', 'worldconv'))
import regionfile as rf

W, HY, L = 128, 64, 128      # the plot: x, y, z (Classic/Indev worlds are exactly this)
G = 32                        # grass level in the plot
LIFT = 32                     # Alpha/Beta/Tekkit: the plot's y 0 sits at world y 32 (grass at 64)
SEED = 20090517               # Minecraft's first public build was 17 May 2009
SPAWN = (64, G + 1, 120)
MCJAR = os.path.expandvars(r'%USERPROFILE%\Desktop\MultiMC\libraries\com\mojang\minecraft\c0.24_st_03\minecraft-c0.24_st_03-client.jar')
JAVA = r'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot\bin\java.exe'

# ---------------------------------------------------------------- what each version has (Beta numbering)
HAS = {
    'classic': set(range(1, 21)) | {35} | set(range(37, 42)),               # 35 = any of Classic's 16 cloth colours
    'indev': set(range(1, 21)) | {35} | set(range(37, 52)) | {54, 56, 57, 58},  # 52, 53, 55 meant other things then
    'alpha': set(range(1, 21)) | {35} | set(range(37, 86)),
    'beta': set(range(1, 97)) - {36, 95},
    'tekkit': None,
}
ORDER = ['classic', 'indev', 'alpha', 'beta', 'tekkit']
# Classic's cloth ids 21..36 in order, as Beta wool colours
CLOTH_TO_WOOL = [14, 1, 4, 5, 13, 5, 9, 3, 11, 10, 10, 2, 6, 7, 8, 0]
WOOL_TO_CLOTH = {}
for i, m in enumerate(CLOTH_TO_WOOL):
    WOOL_TO_CLOTH.setdefault(m, 21 + i)
CLASSIC_CLOTH_ORDER = [(35, 16 + i) for i in range(16)]  # see for_version: 16 + i keeps all 16 Classic colours

ROWS = [  # (era, z, sign lines, exhibits (id or 1.12 name, meta))
    ('classic', 104, ['CLASSIC 0.24', 'Sept 2009', '41 blocks, a', 'finite world'],
     [(1, 0), (2, 0), (3, 0), (4, 0), (5, 0), (12, 0), (13, 0), (14, 0), (15, 0), (16, 0), (17, 0), (18, 0),
      (19, 0), (20, 0), (41, 0), (6, 0), (37, 0), (38, 0)]),
    ('classic', 100, ['CLASSIC CLOTH', '16 colours in', '2009; Alpha has', 'white only'], CLASSIC_CLOTH_ORDER),
    ('indev', 92, ['INDEV 0.31', 'Feb 2010', 'torches, chests', 'diamond, brick'],
     [(50, 5), (54, 0), (56, 0), (57, 0), (58, 0), (42, 0), (43, 0), (44, 0), (45, 0), (46, 0), (47, 0), (48, 0), (49, 0)]),
    ('alpha', 84, ['ALPHA 1.1.2', 'Sept 2010', 'endless worlds', 'redstone, rails'],
     [(61, 3), (66, 0), (73, 0), (79, 0), (80, 0), (81, 0), (82, 0), (84, 0), (85, 0), (53, 2), (67, 2), (76, 5), (78, 0)]),
    ('beta', 76, ['BETA 1.7.3', 'July 2011', 'pistons, lapis', 'wool colours'],
     [(21, 0), (22, 0), (23, 3), (24, 0), (25, 0), (29, 1), (33, 1), (35, 14), (35, 11), (86, 0), (87, 0), (88, 0),
      (89, 0), (91, 0), (92, 0), (30, 0), (31, 1)]),
    ('tekkit', 68, ['TEKKIT 1.12.2', 'Minecraft 2017', 'plus mods: AE2,', 'Forestry, Aether'],
     [('minecraft:quartz_block', 0), ('minecraft:sea_lantern', 0), ('minecraft:prismarine', 0), ('minecraft:slime', 0),
      ('minecraft:purpur_block', 0), ('minecraft:concrete', 14), ('minecraft:concrete', 11), ('minecraft:magma', 0),
      ('minecraft:white_glazed_terracotta', 0), ('minecraft:stained_glass', 3), ('minecraft:end_stone', 0),
      ('appliedenergistics2:fluix_block', 0), ('appliedenergistics2:quartz_block', 0),
      ('appliedenergistics2:sky_stone_block', 0), ('appliedenergistics2:quartz_ore', 0),
      ('forestry:resource_storage', 0), ('aether_legacy:zanite_ore', 0)]),
]
SIGNS = [((66, G + 1, 118), ['HISTORY MUSEUM', 'one plot in', 'five versions', 'walk north']),
         ((61, G + 1, 37), ['THE HOUSE', 'built only from', 'Classic 0.24', 'blocks'])]
PLANTS = {6, 37, 38, 31}

TRANSPARENT = {0, 6, 8, 9, 18, 20, 26, 27, 28, 30, 31, 32, 37, 38, 39, 40, 44, 50, 51, 53, 55, 59, 63, 64, 65, 66,
               67, 68, 69, 70, 71, 72, 75, 76, 77, 78, 79, 81, 83, 85, 90, 92, 93, 94, 96}
EMIT = {50: 14, 51: 15, 10: 15, 11: 15, 89: 15, 91: 15, 76: 7, 62: 13}


class Plot:
    def __init__(self, names):
        self.id = np.zeros((W, HY, L), np.int16)   # Beta numbering; 1.12 ids for Tekkit-only blocks
        self.meta = np.zeros((W, HY, L), np.uint8)
        self.signs = []                             # (x, y, z, lines)
        self.names = names                          # 1.12 name -> id (from the Tekkit template)
        self.exhibit = np.zeros((W, HY, L), bool)   # removed (not replaced) where a version lacks the block

    def set(self, x, y, z, b, m=0, exhibit=False):
        if isinstance(b, str):
            if b not in self.names:
                print('not in this Tekkit pack, skipped:', b)
                return
            b = self.names[b]
        self.id[x, y, z] = b
        self.meta[x, y, z] = m
        self.exhibit[x, y, z] = exhibit

    def box(self, x0, y0, z0, x1, y1, z1, b, m=0):
        self.id[x0:x1 + 1, y0:y1 + 1, z0:z1 + 1] = b
        self.meta[x0:x1 + 1, y0:y1 + 1, z0:z1 + 1] = m


def build(names):
    p = Plot(names)
    rnd = random.Random(SEED)
    p.box(0, 0, 0, W - 1, 0, L - 1, 7)
    p.box(0, 1, 0, W - 1, G - 4, L - 1, 1)
    p.box(0, G - 3, 0, W - 1, G - 1, L - 1, 3)
    p.box(0, G, 0, W - 1, G, L - 1, 2)
    # ore here and there in the stone, for cutaways and caves later
    for _ in range(300):
        x, y, z = rnd.randrange(W), rnd.randrange(2, G - 5), rnd.randrange(L)
        p.set(x, y, z, rnd.choice([14, 15, 16, 16, 16, 13]))
    # pond (west) with sand banks
    p.box(6, G - 2, 54, 26, G, 94, 12)
    p.box(8, G - 2, 56, 24, G, 92, 9)
    # lava basin (east): cobblestone bowl
    p.box(102, G - 1, 38, 114, G, 46, 4)
    p.box(104, G, 40, 112, G, 44, 11)
    # gravel path from the entrance to the house
    p.box(63, G, 36, 65, G, 122, 13)
    # the house: cobblestone floor, plank walls, log corners, glass windows, a red cloth roof
    x0, x1, z0, z1 = 52, 76, 14, 34
    p.box(x0, G, z0, x1, G, z1, 4)
    for y in range(G + 1, G + 6):
        p.box(x0, y, z0, x1, y, z0, 5); p.box(x0, y, z1, x1, y, z1, 5)
        p.box(x0, y, z0, x0, y, z1, 5); p.box(x1, y, z0, x1, y, z1, 5)
        for cx, cz in ((x0, z0), (x0, z1), (x1, z0), (x1, z1)):
            p.set(cx, y, cz, 17)
    for x in range(x0 + 3, x1 - 2, 4):
        p.box(x, G + 2, z0, x + 1, G + 3, z0, 20); p.box(x, G + 2, z1, x + 1, G + 3, z1, 20)
    for z in range(z0 + 3, z1 - 2, 4):
        p.box(x0, G + 2, z, x0, G + 3, z + 1, 20); p.box(x1, G + 2, z, x1, G + 3, z + 1, 20)
    p.box(63, G + 1, z1, 65, G + 3, z1, 0)  # doorway
    for i in range(0, 8):
        y = G + 6 + i
        if x0 - 1 + i > x1 + 1 - i or z0 - 1 + i > z1 + 1 - i:
            break
        p.box(x0 - 1 + i, y, z0 - 1 + i, x1 + 1 - i, y, z1 + 1 - i, 35, 14)
        if x0 + i <= x1 - i and z0 + i <= z1 - i:
            p.box(x0 + i, y, z0 + i, x1 - i, y, z1 - i, 0)
    p.box(x0 + 1, G + 6, z0 + 1, x1 - 1, G + 6, z1 - 1, 5)  # ceiling
    p.box(72, G + 6, 18, 73, G + 12, 19, 41)                # gold chimney, Classic had no bricks
    for (tx, tz) in ((x0 + 2, z0 + 2), (x1 - 2, z0 + 2), (x0 + 2, z1 - 2), (x1 - 2, z1 - 2)):
        p.set(tx, G + 1, tz, 50, 5, exhibit=True)            # torches inside, from Indev on
    # trees (east) and flowers
    for (tx, tz) in ((92, 20), (100, 28), (110, 18), (96, 60), (112, 66), (100, 92), (118, 100), (88, 108), (16, 20), (30, 12)):
        h = rnd.randint(4, 6)
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                for dy in range(h - 2, h + 2):
                    if abs(dx) + abs(dz) + max(0, dy - h) * 2 <= 3:
                        p.set(tx + dx, G + 1 + dy, tz + dz, 18)
        p.box(tx, G + 1, tz, tx, G + h, tz, 17)
    for _ in range(140):
        x, z = rnd.randrange(2, W - 2), rnd.randrange(2, L - 2)
        if p.id[x, G, z] == 2 and p.id[x, G + 1, z] == 0 and not (18 <= x <= 70 and 64 <= z <= 108):
            p.set(x, G + 1, z, rnd.choice([37, 38, 37, 38, 6]))
    # the era rows: stone pedestals (grass under plants, sand under cactus), the block on top
    for era, z, lines, items in ROWS:
        for i, (b, m) in enumerate(items):
            x = 22 + i * 2
            base = 2 if b in PLANTS else 12 if b == 81 else 1
            p.set(x, G + 1, z, base)
            p.set(x, G + 2, z, b, m, exhibit=True)
        p.signs.append((19, G + 1, z, lines))
    for pos, lines in SIGNS:
        p.signs.append(pos + (lines,))
    return p


# ---------------------------------------------------------------- one version's blocks
def for_version(p, v):
    """(ids, metas) arrays of the plot as this version stores them."""
    ids, meta = p.id.copy(), p.meta.copy()
    has = HAS[v]
    if has is not None:
        lacking = ~np.isin(ids, list(has | {0}))
        ids[lacking] = 0
        meta[lacking] = 0
    cloth = ids == 35
    classic_cloth = cloth & (meta >= 16)   # meta 16 + i: Classic's cloth id 21 + i exactly
    if v in ('classic', 'indev'):
        for wm, cid in WOOL_TO_CLOTH.items():
            ids[cloth & (meta == wm)] = cid
        ids[cloth & (meta < 16) & ~np.isin(meta, list(WOOL_TO_CLOTH))] = 36
        ids[classic_cloth] = 21 + meta[classic_cloth] - 16
        meta[:] = 0
    elif v == 'alpha':
        meta[cloth] = 0
    else:
        meta[classic_cloth] = np.array(CLOTH_TO_WOOL, np.uint8)[meta[classic_cloth] - 16]
    return ids, meta


def lift(ids, meta):
    """The 64-high plot into a 128-high world: stone below, bedrock at 0."""
    I = np.zeros((W, 128, L), np.int16)
    M = np.zeros((W, 128, L), np.uint8)
    I[:, 0] = 7
    I[:, 1:LIFT + 1] = 1
    I[:, LIFT + 1:LIFT + HY] = ids[:, 1:]
    M[:, LIFT + 1:LIFT + HY] = meta[:, 1:]
    return I, M


def lighting(I):
    """Sky light and block light, propagated (enough for the game to start; it fixes the rest itself)."""
    clear = np.isin(I, list(TRANSPARENT))
    sky = np.zeros(I.shape, np.int8)
    opaque_above = np.maximum.accumulate((~clear)[:, ::-1, :], axis=1)[:, ::-1, :]
    sky[~opaque_above] = 15
    blk = np.zeros(I.shape, np.int8)
    for b, lv in EMIT.items():
        blk[I == b] = lv
    for a in (sky, blk):
        for _ in range(15):
            n = a.copy()
            for ax in range(3):
                for s in (1, -1):
                    sh = np.roll(a, s, axis=ax)
                    edge = [slice(None)] * 3
                    edge[ax] = 0 if s == 1 else -1
                    sh[tuple(edge)] = 0
                    n = np.maximum(n, sh - 1)
            n[~clear] = a[~clear]
            if np.array_equal(n, a):
                break
            a[:] = n
    heights = np.where((~clear).any(axis=1), 128 - np.argmax((~clear)[:, ::-1, :], axis=1), 0)
    return sky.clip(0, 15).astype(np.uint8), blk.clip(0, 15).astype(np.uint8), heights


def nibbles(a):
    f = a.reshape(-1)
    return bytearray((f[0::2] | (f[1::2] << 4)).astype(np.uint8).tobytes())


def T(t, v):
    return (t, v)


def comp(**kw):
    return (10, dict(kw))


def lst(et, l):
    return (9, (et, l))


def sign_lines(lines, json_text):
    out = {}
    for i in range(4):
        s = lines[i] if i < len(lines) else ''
        out['Text%d' % (i + 1)] = T(8, json.dumps({'text': s}) if json_text else s)
    return out


TE_OLD = {54: 'Chest', 61: 'Furnace', 62: 'Furnace', 84: 'RecordPlayer', 25: 'Music', 23: 'Trap'}
TE_NEW = {'Chest': 'minecraft:chest', 'Furnace': 'minecraft:furnace', 'RecordPlayer': 'minecraft:jukebox',
          'Music': 'minecraft:noteblock', 'Trap': 'minecraft:dispenser', 'Sign': 'minecraft:sign'}


def tile_entities(I, signs, new_ids):
    tes = []
    for b, kind in TE_OLD.items():
        for x, y, z in zip(*np.nonzero(I == b)):
            t = {'id': T(8, TE_NEW[kind] if new_ids else kind), 'x': T(3, int(x)), 'y': T(3, int(y)), 'z': T(3, int(z))}
            if kind in ('Chest', 'Furnace', 'Trap'):
                t['Items'] = lst(10, [])
            if kind == 'Furnace':
                t['BurnTime'] = T(2, 0); t['CookTime'] = T(2, 0)
            if kind == 'RecordPlayer':
                t['Record'] = T(3, 0)
            if kind == 'Music':
                t['note'] = T(1, 0)
            tes.append(t)
    for x, y, z, lines in signs:
        t = {'id': T(8, TE_NEW['Sign'] if new_ids else 'Sign'), 'x': T(3, x), 'y': T(3, y + LIFT), 'z': T(3, z)}
        t.update(sign_lines(lines, new_ids))
        tes.append(t)
    return tes


def place_signs(I, M, signs):
    for x, y, z, _ in signs:
        I[x, y + LIFT, z] = 63
        M[x, y + LIFT, z] = 0   # standing, text towards +z (south), where visitors come from


# ---------------------------------------------------------------- writers
def write_classic(p, out):
    ids, _ = for_version(p, 'classic')
    d = os.path.join(out, 'classic', 'levels')
    os.makedirs(d, exist_ok=True)
    raw = os.path.join(d, 'museum.raw')
    yzx = np.ascontiguousarray(ids.astype(np.uint8).transpose(1, 2, 0))  # index (y * L + z) * W + x
    open(raw, 'wb').write(struct.pack('>iii', W, HY, L) + yzx.tobytes())
    subprocess.check_call([JAVA, '-cp', MCJAR, os.path.join(HERE, 'OldLevels.java'), 'writeclassic', raw,
                           os.path.join(d, 'level0.dat'), 'History Museum'])
    os.remove(raw)
    open(os.path.join(d, 'levels.txt'), 'w').write('History Museum;-;-;-;-')


def write_indev(p, out):
    ids, _ = for_version(p, 'indev')
    d = os.path.join(out, 'indev', 'levels')
    os.makedirs(d, exist_ok=True)
    yzx = bytearray(np.ascontiguousarray(ids.astype(np.uint8).transpose(1, 2, 0)).tobytes())
    root = comp(
        About=comp(CreatedOn=T(4, 1265151046000), Name=T(8, 'History Museum'), Author=T(8, 'Museum')),
        Environment=comp(TimeOfDay=T(2, 6000), SkyBrightness=T(1, 100), SkyColor=T(3, 0x99CCFF), FogColor=T(3, 0xFFFFFF),
                         CloudColor=T(3, 0xFFFFFF), CloudHeight=T(2, HY + 2), SurroundingGroundType=T(1, 2),
                         SurroundingGroundHeight=T(2, G), SurroundingWaterType=T(1, 8), SurroundingWaterHeight=T(2, G - 1)),
        Map=comp(Width=T(2, W), Length=T(2, L), Height=T(2, HY), Blocks=T(7, yzx), Data=T(7, bytearray(len(yzx))),
                 Spawn=lst(2, list(SPAWN))),
        Entities=lst(10, []), TileEntities=lst(10, []))
    rf.write_gzip_nbt(os.path.join(d, 'level0.dat'), 'MinecraftLevel', root)
    open(os.path.join(d, 'levels.txt'), 'w').write('History Museum;-;-;-;-')


def old_chunks(v, p, new_ids=False):
    ids, meta = for_version(p, v)
    I, M = lift(ids, meta)
    place_signs(I, M, p.signs)
    sky, blk, hm = lighting(I)
    tes = tile_entities(I, p.signs, new_ids)
    for cx in range(W // 16):
        for cz in range(L // 16):
            sl = (slice(cx * 16, cx * 16 + 16), slice(None), slice(cz * 16, cz * 16 + 16))  # arrays are [x][y][z]
            mine = [t for t in tes if t['x'][1] >> 4 == cx and t['z'][1] >> 4 == cz]
            yield cx, cz, I[sl], M[sl], sky[sl], blk[sl], hm[sl[0], sl[2]], mine


def write_old(p, out, v):
    """Alpha (one gzip file per chunk) or Beta (McRegion)."""
    base = os.path.join(out, v, 'Museum')
    regions = {}
    for cx, cz, I, M, S, B, hm, tes in old_chunks(v, p):
        t = lambda a: np.ascontiguousarray(a.transpose(0, 2, 1)).reshape(-1)
        level = {'xPos': T(3, cx), 'zPos': T(3, cz), 'LastUpdate': T(4, 0), 'TerrainPopulated': T(1, 1),
                 'Blocks': T(7, bytearray(t(I).astype(np.uint8).tobytes())), 'Data': T(7, nibbles(t(M))),
                 'SkyLight': T(7, nibbles(t(S))), 'BlockLight': T(7, nibbles(t(B))),
                 'HeightMap': T(7, bytearray(np.ascontiguousarray(hm.T).reshape(-1).astype(np.uint8).tobytes())),
                 'Entities': lst(10, []), 'TileEntities': lst(10, tes)}
        root = comp(Level=(10, level))
        if v == 'alpha':
            rf.write_gzip_nbt(rf.alpha_chunk_path(base, cx, cz), '', root)
        else:
            regions.setdefault((cx >> 5, cz >> 5), {})[(cx & 31, cz & 31)] = ('', root)
    for (rx, rz), ch in regions.items():
        rf.write_region(os.path.join(base, 'region', 'r.%d.%d.mcr' % (rx, rz)), ch)
    data = {'RandomSeed': T(4, SEED), 'SpawnX': T(3, SPAWN[0]), 'SpawnY': T(3, SPAWN[1] + LIFT), 'SpawnZ': T(3, SPAWN[2]),
            'Time': T(4, 1000), 'LastPlayed': T(4, 0), 'SizeOnDisk': T(4, 0)}
    if v == 'beta':
        data.update({'version': T(3, 19132), 'LevelName': T(8, 'History Museum'), 'raining': T(1, 0),
                     'thundering': T(1, 0), 'rainTime': T(3, 999999), 'thunderTime': T(3, 999999)})
    rf.write_gzip_nbt(os.path.join(base, 'level.dat'), '', comp(Data=(10, data)))


def write_tekkit(p, out, tmpl_name, tmpl):
    base = os.path.join(out, 'tekkit', 'Museum')
    regions = {}
    for cx, cz, I, M, S, B, hm, tes in old_chunks("tekkit", p, new_ids=True):
        sections = []
        for sy in range(8):
            ys = slice(sy * 16, sy * 16 + 16)
            ids = I[:, ys, :]
            if not ids.any():
                continue
            yzx = lambda a: np.ascontiguousarray(a[:, ys, :].transpose(1, 2, 0)).reshape(-1)
            s = {'Y': T(1, sy), 'Blocks': T(7, bytearray((yzx(I) & 255).astype(np.uint8).tobytes())),
                 'Data': T(7, nibbles(yzx(M))), 'SkyLight': T(7, nibbles(yzx(S))), 'BlockLight': T(7, nibbles(yzx(B)))}
            if (I[:, ys, :] > 255).any():
                s['Add'] = T(7, nibbles((yzx(I) >> 8).astype(np.uint8)))
            sections.append(s)
        level = {'xPos': T(3, cx), 'zPos': T(3, cz), 'LastUpdate': T(4, 0), 'LightPopulated': T(1, 1),
                 'TerrainPopulated': T(1, 1), 'V': T(1, 1), 'InhabitedTime': T(4, 0), 'Biomes': T(7, bytearray([1] * 256)),
                 'HeightMap': T(11, [int(v) for v in np.ascontiguousarray(hm.T).reshape(-1)]),
                 'Sections': lst(10, sections), 'Entities': lst(10, []), 'TileEntities': lst(10, tes)}
        regions.setdefault((cx >> 5, cz >> 5), {})[(cx & 31, cz & 31)] = ('', comp(Level=(10, level), DataVersion=T(3, 1343)))
    for (rx, rz), ch in regions.items():
        rf.write_region(os.path.join(base, 'region', 'r.%d.%d.mca' % (rx, rz)), ch)
    lv = copy.deepcopy(tmpl)
    d = lv[1]['Data'][1]
    d.update({'RandomSeed': T(4, SEED), 'SpawnX': T(3, SPAWN[0]), 'SpawnY': T(3, SPAWN[1] + LIFT), 'SpawnZ': T(3, SPAWN[2]),
              'Time': T(4, 1000), 'DayTime': T(4, 1000), 'LevelName': T(8, 'History Museum'), 'GameType': T(3, 1),
              'generatorName': T(8, 'default'), 'generatorOptions': T(8, ''), 'initialized': T(1, 1),
              'raining': T(1, 0), 'thundering': T(1, 0), 'rainTime': T(3, 999999), 'thunderTime': T(3, 999999),
              'allowCommands': T(1, 1)})
    d.pop('Player', None)
    rf.write_gzip_nbt(os.path.join(base, 'level.dat'), tmpl_name, lv)


GUIDE = """History Museum (Classic 0.24 / Indev 0.31 copy)

Classic and Indev have no signs, so here is what the rows say. Stand at the spawn (south end) and walk north.
Exhibits a version doesn't have yet are left as empty stone pedestals.

z=104  Classic 0.24 (Sept 2009): 41 blocks, a finite world.
z=100  Classic's 16 cloth colours (Alpha 1.1.2 only has white wool; Beta brings colours back as wool).
z=92   Indev 0.31 (Feb 2010): torches, chests, crafting table, diamonds, bricks, TNT, bookshelves, obsidian.
z=84   Alpha 1.1.2 (Sept 2010): endless worlds, furnaces, rails, redstone, ice and snow, cactus, clay, fences.
z=76   Beta 1.7.3 (July 2011): pistons, lapis, dispensers, sandstone, note blocks, wool colours, the Nether's blocks.
z=68   Tekkit (Minecraft 1.12.2, 2017, plus mods): quartz, prismarine, concrete; AE2, Forestry, the Aether.
North: the house, built only from Classic 0.24 blocks (torches inside appear from Indev on).
West: a pond. East: a lava basin (a light source for the path tracers) and trees.

Load it: Classic 0.24 / Indev 0.31 > Load level > "History Museum". Classic puts you at the entrance; Indev
picks its own spawn when it loads a level, so walk to the gravel path's south end (x 64, z 120) to start.
"""


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('out')
    ap.add_argument('--template', required=True)
    ap.add_argument('--only', help='comma list of versions')
    a = ap.parse_args()
    tname, tmpl = rf.read_gzip_nbt(a.template)
    names = {e['K'][1]: e['V'][1] for e in tmpl[1]['FML'][1]['Registries'][1]['minecraft:blocks'][1]['ids'][1][1]}
    p = build(names)
    want = a.only.split(',') if a.only else ORDER
    if 'classic' in want: write_classic(p, a.out)
    if 'indev' in want: write_indev(p, a.out)
    for v in ('alpha', 'beta'):
        if v in want: write_old(p, a.out, v)
    if 'tekkit' in want: write_tekkit(p, a.out, tname, tmpl)
    for v in ('classic', 'indev'):
        if v in want: open(os.path.join(a.out, v, 'MUSEUM.txt'), 'w').write(GUIDE)
    print('written to', a.out)


if __name__ == '__main__':
    main()
