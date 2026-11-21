"""Minecraft history museum: one small build (a house, a garden, a pond, a row of era pedestals with signs) put on
each version's own generated terrain: Classic 0.30 survival, Indev 20100223, Alpha 1.1.2, Beta 1.7.3, Tekkit 1.12.2.
The plot is the flattest patch near the world's spawn (scored like a settlement generator scores building lots:
height spread, water and trees); it is levelled and the build is stamped on. Each version keeps only the blocks
it has, so what is missing shows what came later (no fence before Alpha, no farm before Indev...). Alpha, Beta and
Tekkit get signs; Classic and Indev have none, MUSEUM.txt says it for them.

    python museum.py classic|indev <generated level> <raw dump> <out level> [--jar <game jar>]
    python museum.py alpha|beta|tekkit <save COPY with generated terrain> [--template <Tekkit level.dat COPY>]

Classic and Indev go through OldLevels.java (the games' own reader and writer); the terrain comes from the games
themselves (Classic PT's "export" run for Classic, OldLevels genindev for Indev). Alpha, Beta and Tekkit saves are
edited in place, so give a copy whose spawn area the game has generated (opened once).
"""
import argparse, json, os, random, struct, subprocess, sys
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', 'worldconv'))
import regionfile as rf

JAVA = r'C:\Program Files\Eclipse Adoptium\jdk-25.0.4.101-hotspot\bin\java.exe'
LIB = r'%USERPROFILE%\Desktop\MultiMC\libraries\com\mojang\minecraft'
JARS = {'classic': LIB + r'\c0.30-s-1858\minecraft-c0.30-s-1858-client.jar',
        'indev': LIB + r'\in-20100223\minecraft-in-20100223-client.jar'}

# ---------------------------------------------------------------- what each version has (Beta numbering)
HAS = {
    'classic': set(range(1, 21)) | {35} | set(range(37, 50)),              # Classic 0.30: 1-49, cloth 21-36
    'indev': set(range(1, 21)) | {35} | set(range(37, 52)) | {54} | set(range(56, 63)),  # 52/53/55: infinite water/lava, gear then
    'alpha': set(range(1, 21)) | {35} | set(range(37, 86)),
    'beta': set(range(1, 97)) - {36, 95},
    'tekkit': None,
}
CLOTH_TO_WOOL = [14, 1, 4, 5, 13, 5, 9, 3, 11, 10, 10, 2, 6, 7, 8, 0]   # Classic cloth 21..36 as Beta wool colours
WOOL_TO_CLOTH = {}
for _i, _m in enumerate(CLOTH_TO_WOOL):
    WOOL_TO_CLOTH.setdefault(_m, 21 + _i)

W, L = 24, 19            # the plot, x by z; visitors come from the south (+z)
SOLID_TOP = {1, 2, 3, 4, 12, 13, 24, 82, 87, 88}
TRANSPARENT = {0, 6, 8, 9, 18, 20, 26, 27, 28, 30, 31, 32, 37, 38, 39, 40, 44, 50, 51, 53, 55, 59, 63, 64, 65, 66,
               67, 68, 69, 70, 71, 72, 75, 76, 77, 78, 79, 81, 83, 85, 90, 92, 93, 94, 96}
EMIT = {50: 14, 51: 15, 10: 15, 11: 15, 89: 15, 91: 15, 76: 7, 62: 13}

ERAS = [  # pedestal block, sign
    ((41, 0), ['CLASSIC 0.30', '2009: 49 blocks', 'one finite map', '']),
    ((57, 0), ['INDEV 20100223', '2010: torches,', 'chests, crafts,', 'furnaces, farms']),
    ((84, 0), ['ALPHA 1.1.2', '2010: endless', 'worlds, fences,', 'redstone']),
    ((22, 0), ['BETA 1.7.3', '2011: pistons,', 'lapis, beds,', 'wool colours']),
    (('appliedenergistics2:fluix_block', 0), ['TEKKIT 1.12.2', '2017 + mods:', 'machines, AE2,', 'space travel']),
]
TITLE = ['HISTORY MUSEUM', 'one house in', 'five versions', 'of Minecraft']


def build(names):
    """The build, relative to the plot's corner and its ground level (dy 0 = the ground layer itself).
    Returns blocks [(dx, dy, dz, id or 1.12 name, meta)] and signs [(dx, dy, dz, lines)]."""
    b, signs = [], []
    put = lambda x, y, z, i, m=0: b.append((x, y, z, i, m))
    # house: x 2..10, z 2..8
    for x in range(2, 11):
        for z in range(2, 9):
            put(x, 0, z, 4)
            edge = x in (2, 10) or z in (2, 8)
            for y in range(1, 5):
                if not edge: put(x, y, z, 0)
                elif x in (2, 10) and z in (2, 8): put(x, y, z, 17)
                elif y in (2, 3) and (x in (4, 5, 7, 8) or z in (4, 6)): put(x, y, z, 20)
                else: put(x, y, z, 5)
    for y in (1, 2): put(6, y, 8, 0)                                       # doorway
    for i in range(4):                                                     # red cloth roof, stepped
        for x in range(1 + i, 12 - i):
            for z in range(1 + i, 10 - i):
                put(x, 5 + i, z, 35, 14)
    for y in range(5, 10): put(9, y, 3, 45)                                # brick chimney
    put(3, 1, 3, 58); put(4, 1, 3, 61, 3); put(9, 1, 7, 54)               # workbench, furnace, chest (Indev on)
    put(3, 1, 7, 50, 5); put(9, 1, 3, 50, 5)                               # torches inside (Indev on)
    # pond: x 14..20, z 2..7, sand rim
    for x in range(13, 22):
        for z in range(1, 9):
            rim = x in (13, 21) or z in (1, 8)
            put(x, 0, z, 12 if rim else 9)
            if not rim: put(x, -1, z, 9); put(x, -2, z, 12)
    # garden: flower beds, saplings, a fence (Alpha on), a small farm (Indev on), gravel path
    for x in range(13, 22):
        put(x, 1, 10, 37 if x % 2 else 38)
        put(x, 1, 11, 38 if x % 2 else 37)
    for x in (13, 16, 19): put(x, 1, 12, 6)
    for x in range(12, 23): put(x, 1, 9, 85); put(x, 1, 13, 85)
    for z in range(9, 14): put(12, 1, z, 85); put(22, 1, z, 85)
    for x in range(3, 9):
        for z in (10, 11):
            put(x, 0, z, 60, 7); put(x, 1, z, 59, 7)
    for x in range(2, 10, 3): put(x, 0, 12, 9)                             # water for the farm
    for z in range(9, 19): put(6, 0, z, 13)
    # the era row: a stone pedestal and its block, a sign in front (Alpha, Beta, Tekkit)
    for k, ((bid, m), lines) in enumerate(ERAS):
        x = 2 + k * 5
        put(x, 1, 15, 1)
        put(x, 2, 15, bid, m)
        signs.append((x, 1, 16, lines))
    signs.append((8, 1, 17, TITLE))
    out = []
    for (x, y, z, i, m) in b:
        if isinstance(i, str):
            if i not in names: continue
            i = names[i]
        out.append((x, y, z, i, m))
    return out, signs


def for_version(v, bid, meta):
    """(id, meta) as this version stores it; None where the version lacks the block (it's left as air)."""
    has = HAS[v]
    if has is not None and bid != 0 and bid not in has:
        return None
    if bid == 35:
        if v in ('classic', 'indev'): return WOOL_TO_CLOTH.get(meta, 36), 0
        if v == 'alpha': return 35, 0
    if v in ('classic', 'indev'): meta = 0
    return bid, meta


# ---------------------------------------------------------------- choosing the plot
def surface(ids):
    """Per column of a [x][y][z] block array: the top solid ground (not plants, trees or water), and flags."""
    H = ids.shape[1]
    solid = np.isin(ids, list(SOLID_TOP))
    has = solid.any(axis=1)
    top = np.where(has, H - 1 - np.argmax(solid[:, ::-1, :], axis=1), -1)
    above = np.arange(H)[None, :, None] > top[:, None, :]
    tree = (np.isin(ids, [17, 18]) & above).any(axis=1)
    water = (np.isin(ids, [8, 9]) & above).any(axis=1)
    return top, tree, water


def choose_plot(ids, sx, sz, radius=40, known=None):
    """The best W x L lot within radius of (sx, sz) in the array: least height spread, then water, then trees."""
    top, tree, water = surface(ids)
    X, Z = top.shape
    best = None
    for x0 in range(max(1, sx - radius), min(X - W - 1, sx + radius - W), 2):
        for z0 in range(max(1, sz - radius), min(Z - L - 1, sz + radius - L), 2):
            t = top[x0:x0 + W, z0:z0 + L]
            if (t < 0).any() or (known is not None and not known[x0:x0 + W, z0:z0 + L].all()):
                continue
            score = float(np.std(t)) * 3 + water[x0:x0 + W, z0:z0 + L].mean() * 20 + tree[x0:x0 + W, z0:z0 + L].mean() * 4 \
                    + 0.01 * ((x0 + W / 2 - sx) ** 2 + (z0 + L / 2 - sz) ** 2) ** 0.5
            if best is None or score < best[0]:
                best = (score, x0, z0, int(np.median(t)))
    if best is None:
        raise SystemExit('no room for the plot near spawn')
    return best[1], best[2], best[3]


def stamp(ids, meta, v, names, x0, z0, h, ground):
    """Levels the lot (and a one-block margin) to height h and puts the build on it. Returns the sign positions."""
    H = ids.shape[1]
    stone, dirt, grass = ground
    for x in range(x0 - 1, x0 + W + 1):
        for z in range(z0 - 1, z0 + L + 1):
            col_top = h
            ids[x, max(0, h - 3):h, z] = dirt
            ids[x, 1:max(1, h - 3), z] = np.where(ids[x, 1:max(1, h - 3), z] == 0, stone, ids[x, 1:max(1, h - 3), z])
            ids[x, h, z] = grass
            meta[x, h - 3:h + 1, z] = 0
            ids[x, h + 1:min(H, h + 14), z] = 0
            meta[x, h + 1:min(H, h + 14), z] = 0
    blocks, signs = build(names)
    for (dx, dy, dz, bid, m) in blocks:
        r = for_version(v, bid, m)
        if r is None:
            continue
        ids[x0 + dx, h + dy, z0 + dz] = r[0]
        meta[x0 + dx, h + dy, z0 + dz] = r[1]
    return [(x0 + dx, h + dy, z0 + dz, lines) for (dx, dy, dz, lines) in signs]


def lighting(I):
    """Sky light and block light for a [x][y][z] array (enough for the game; it fixes the rest itself)."""
    clear = np.isin(I, list(TRANSPARENT))
    sky = np.zeros(I.shape, np.int8)
    sky[~np.maximum.accumulate((~clear)[:, ::-1, :], axis=1)[:, ::-1, :]] = 15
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
    return sky.clip(0, 15).astype(np.uint8), blk.clip(0, 15).astype(np.uint8)


def T(t, v): return (t, v)
def lst(et, l): return (9, (et, l))


def nib_unpack(raw, shape, order):
    raw = np.frombuffer(bytes(raw), np.uint8)
    out = np.empty(raw.size * 2, np.uint8)
    out[0::2] = raw & 15
    out[1::2] = raw >> 4
    return out.reshape(shape).transpose(order)


def nib_pack(a):
    f = a.reshape(-1).astype(np.uint8)
    return bytearray((f[0::2] | (f[1::2] << 4)).astype(np.uint8).tobytes())


# ---------------------------------------------------------------- Classic and Indev (through the games' code)
def classic_indev(v, level, raw, out, names):
    with open(raw, 'rb') as f:
        sx, sy, sz, spx, spy, spz = struct.unpack('>6i', f.read(24))
        b = np.frombuffer(f.read(), np.uint8).reshape(sy, sz, sx)
    ids = np.ascontiguousarray(b.transpose(2, 0, 1)).astype(np.int16)   # -> [x][y][z]
    meta = np.zeros(ids.shape, np.uint8)
    before = ids.copy()
    x0, z0, h = choose_plot(ids, spx, spz, radius=min(60, sx // 2 - W))
    stamp(ids, meta, v, names, x0, z0, h, (1, 3, 2))
    changed = np.argwhere(ids != before)
    spawn = (x0 + 6, h + 1, z0 + L + 1)
    patch = out + '.patch'
    with open(patch, 'wb') as f:
        f.write(struct.pack('>4i', len(changed), *spawn))
        for x, y, z in changed:
            f.write(struct.pack('>4i', int(x), int(y), int(z), int(ids[x, y, z])))
    r = subprocess.run([JAVA, '-Djava.awt.headless=true', '-cp', JARS[v], os.path.join(HERE, 'OldLevels.java'), 'stamp', v, level, patch, out, 'History Museum'],
                       capture_output=True, text=True)
    os.remove(patch)
    print(r.stdout.strip())
    if 'LOADED' not in r.stdout:
        raise SystemExit(r.stderr[-2000:])
    return {'plot': [x0, h, z0], 'spawn': spawn, 'changed': int(len(changed))}


# ---------------------------------------------------------------- Alpha and Beta (chunk NBT, 128 high)
def old_save(v, save, names):
    _, lv = rf.read_gzip_nbt(os.path.join(save, 'level.dat'))
    d = lv[1]['Data'][1]
    spx, spz = d['SpawnX'][1], d['SpawnZ'][1]
    R = 3  # chunks each way from the spawn chunk: a 112 x 112 box
    cx0, cz0 = (spx >> 4) - R, (spz >> 4) - R
    n = 2 * R + 1
    ids = np.zeros((n * 16, 128, n * 16), np.int16)
    meta = np.zeros(ids.shape, np.uint8)
    known = np.zeros((n * 16, n * 16), bool)
    chunks = {}
    regions = {}
    for cx in range(cx0, cx0 + n):
        for cz in range(cz0, cz0 + n):
            if v == 'alpha':
                p = rf.alpha_chunk_path(save, cx, cz)
                if not os.path.isfile(p): continue
                name, root = rf.read_gzip_nbt(p)
            else:
                key = (cx >> 5, cz >> 5)
                if key not in regions:
                    rp = os.path.join(save, 'region', 'r.%d.%d.mcr' % key)
                    regions[key] = rf.read_region(rp) if os.path.isfile(rp) else {}
                if (cx & 31, cz & 31) not in regions[key]: continue
                name, root = regions[key][(cx & 31, cz & 31)]
            Lv = root[1]['Level'][1]
            ox, oz = (cx - cx0) * 16, (cz - cz0) * 16
            ids[ox:ox + 16, :, oz:oz + 16] = np.frombuffer(bytes(Lv['Blocks'][1]), np.uint8).reshape(16, 16, 128).transpose(0, 2, 1)
            meta[ox:ox + 16, :, oz:oz + 16] = nib_unpack(Lv['Data'][1], (16, 16, 128), (0, 2, 1))
            known[ox:ox + 16, oz:oz + 16] = True
            chunks[(cx, cz)] = (name, root)
    lx, lz = spx - cx0 * 16, spz - cz0 * 16
    x0, z0, h = choose_plot(ids, lx, lz, radius=40, known=known)
    if h + 16 >= 128: raise SystemExit('the plot is too high for 128-block chunks')
    signs = stamp(ids, meta, v, names, x0, z0, h, (1, 3, 2))
    for (x, y, z, _) in signs: ids[x, y, z] = 63; meta[x, y, z] = 0
    sky, blk = lighting(ids)
    # write back every chunk within a chunk of the plot (light near the box's edge would be wrong)
    touch = {(cx0 + (x0 + dx) // 16, cz0 + (z0 + dz) // 16) for dx in range(-16, W + 17, 8) for dz in range(-16, L + 17, 8)}
    sign_tes = []
    for (x, y, z, lines) in signs:
        sign_tes.append(((cx0 * 16 + x) >> 4, (cz0 * 16 + z) >> 4,
                         {'id': T(8, 'Sign'), 'x': T(3, cx0 * 16 + x), 'y': T(3, y), 'z': T(3, cz0 * 16 + z),
                          **{'Text%d' % (i + 1): T(8, lines[i] if i < len(lines) else '') for i in range(4)}}))
    for (cx, cz) in touch:
        if (cx, cz) not in chunks: continue
        name, root = chunks[(cx, cz)]
        Lv = root[1]['Level'][1]
        ox, oz = (cx - cx0) * 16, (cz - cz0) * 16
        sl = (slice(ox, ox + 16), slice(None), slice(oz, oz + 16))
        t = lambda a: np.ascontiguousarray(a[sl].transpose(0, 2, 1)).reshape(-1)
        Lv['Blocks'] = T(7, bytearray(t(ids).astype(np.uint8).tobytes()))
        Lv['Data'] = T(7, nib_pack(t(meta)))
        Lv['SkyLight'] = T(7, nib_pack(t(sky)))
        Lv['BlockLight'] = T(7, nib_pack(t(blk)))
        solid = ~np.isin(ids[sl], list(TRANSPARENT))
        hm = np.where(solid.any(axis=1), 128 - np.argmax(solid[:, ::-1, :], axis=1), 0)  # [x][z]
        Lv['HeightMap'] = T(7, bytearray(np.ascontiguousarray(hm.T).reshape(-1).astype(np.uint8).tobytes()))
        tes = [te for te in Lv.get('TileEntities', (9, (10, [])))[1][1] if isinstance(te, dict)
               and not (ox <= te['x'][1] - cx0 * 16 < ox + 16 and oz <= te['z'][1] - cz0 * 16 < oz + 16
                        and x0 - 1 <= te['x'][1] - cx0 * 16 <= x0 + W and z0 - 1 <= te['z'][1] - cz0 * 16 <= z0 + L)]
        tes += [te for (scx, scz, te) in sign_tes if (scx, scz) == (cx, cz)]
        for (bid, kind) in ((54, 'Chest'), (61, 'Furnace')):
            for x, y, z in np.argwhere(ids[sl] == bid):
                te = {'id': T(8, kind), 'x': T(3, cx * 16 + int(x)), 'y': T(3, int(y)), 'z': T(3, cz * 16 + int(z)), 'Items': lst(10, [])}
                if kind == 'Furnace': te['BurnTime'] = T(2, 0); te['CookTime'] = T(2, 0)
                if not any(e['x'][1] == te['x'][1] and e['y'][1] == te['y'][1] and e['z'][1] == te['z'][1] for e in tes): tes.append(te)
        Lv['TileEntities'] = lst(10, tes)
        if v == 'alpha':
            rf.write_gzip_nbt(rf.alpha_chunk_path(save, cx, cz), name, root)
        else:
            regions[(cx >> 5, cz >> 5)][(cx & 31, cz & 31)] = (name, root)
    if v == 'beta':
        for key, ch in regions.items():
            if ch: rf.write_region(os.path.join(save, 'region', 'r.%d.%d.mcr' % key), ch)
    gx, gz = cx0 * 16 + x0, cz0 * 16 + z0
    d['SpawnX'] = T(3, gx + 6); d['SpawnY'] = T(3, h + 1); d['SpawnZ'] = T(3, gz + L + 1)
    d.pop('Player', None)  # a new player at the museum's gate
    rf.write_gzip_nbt(os.path.join(save, 'level.dat'), '', lv)
    return {'plot': [gx, h, gz], 'spawn': [gx + 6, h + 1, gz + L + 1]}


# ---------------------------------------------------------------- Tekkit (Anvil, 256 high, 12-bit ids)
def anvil_save(save, names):
    lvname, lv = rf.read_gzip_nbt(os.path.join(save, 'level.dat'))
    d = lv[1]['Data'][1]
    spx, spz = d['SpawnX'][1], d['SpawnZ'][1]
    R = 3
    cx0, cz0 = (spx >> 4) - R, (spz >> 4) - R
    n = 2 * R + 1
    ids = np.zeros((n * 16, 256, n * 16), np.int16)
    meta = np.zeros(ids.shape, np.uint8)
    known = np.zeros((n * 16, n * 16), bool)
    regions, chunks = {}, {}
    for cx in range(cx0, cx0 + n):
        for cz in range(cz0, cz0 + n):
            key = (cx >> 5, cz >> 5)
            if key not in regions:
                rp = os.path.join(save, 'region', 'r.%d.%d.mca' % key)
                regions[key] = rf.read_region(rp) if os.path.isfile(rp) else {}
            if (cx & 31, cz & 31) not in regions[key]: continue
            name, root = regions[key][(cx & 31, cz & 31)]
            Lv = root[1]['Level'][1]
            ox, oz = (cx - cx0) * 16, (cz - cz0) * 16
            for s in Lv['Sections'][1][1]:
                y = s['Y'][1] * 16
                b = np.frombuffer(bytes(s['Blocks'][1]), np.uint8).astype(np.int16)
                if 'Add' in s:
                    b |= nib_unpack(s['Add'][1], (4096,), (0,)).astype(np.int16) << 8
                ids[ox:ox + 16, y:y + 16, oz:oz + 16] = b.reshape(16, 16, 16).transpose(2, 0, 1)
                meta[ox:ox + 16, y:y + 16, oz:oz + 16] = nib_unpack(s['Data'][1], (16, 16, 16), (2, 0, 1))
            known[ox:ox + 16, oz:oz + 16] = True
            chunks[(cx, cz)] = (name, root)
    # Tekkit's grass/dirt/stone are the vanilla ids; its plants and mod trees count as trees here
    x0, z0, h = choose_plot(ids, spx - cx0 * 16, spz - cz0 * 16, radius=40, known=known)
    signs = stamp(ids, meta, 'tekkit', names, x0, z0, h, (1, 3, 2))
    for (x, y, z, _) in signs: ids[x, y, z] = 63; meta[x, y, z] = 0
    sky, blk = lighting(ids)
    touch = {(cx0 + (x0 + dx) // 16, cz0 + (z0 + dz) // 16) for dx in range(-16, W + 17, 8) for dz in range(-16, L + 17, 8)}
    for (cx, cz) in touch:
        if (cx, cz) not in chunks: continue
        name, root = chunks[(cx, cz)]
        Lv = root[1]['Level'][1]
        ox, oz = (cx - cx0) * 16, (cz - cz0) * 16
        secs = []
        for sy in range(16):
            sl = (slice(ox, ox + 16), slice(sy * 16, sy * 16 + 16), slice(oz, oz + 16))
            yzx = lambda a: np.ascontiguousarray(a[sl].transpose(1, 2, 0)).reshape(-1)
            b = yzx(ids)
            if not b.any(): continue
            s = {'Y': T(1, sy), 'Blocks': T(7, bytearray((b & 255).astype(np.uint8).tobytes())), 'Data': T(7, nib_pack(yzx(meta))),
                 'SkyLight': T(7, nib_pack(yzx(sky))), 'BlockLight': T(7, nib_pack(yzx(blk)))}
            if (b > 255).any(): s['Add'] = T(7, nib_pack((b >> 8) & 15))
            secs.append(s)
        Lv['Sections'] = lst(10, secs)
        solid = ~np.isin(ids[ox:ox + 16, :, oz:oz + 16], list(TRANSPARENT))
        hm = np.where(solid.any(axis=1), 256 - np.argmax(solid[:, ::-1, :], axis=1), 0)
        Lv['HeightMap'] = T(11, [int(v) for v in np.ascontiguousarray(hm.T).reshape(-1)])
        tes = [te for te in Lv.get('TileEntities', (9, (10, [])))[1][1] if isinstance(te, dict)
               and not (x0 - 1 <= te['x'][1] - cx0 * 16 <= x0 + W and z0 - 1 <= te['z'][1] - cz0 * 16 <= z0 + L)]
        for (x, y, z, lines) in signs:
            if (cx0 * 16 + x) >> 4 == cx and (cz0 * 16 + z) >> 4 == cz:
                tes.append({'id': T(8, 'minecraft:sign'), 'x': T(3, cx0 * 16 + x), 'y': T(3, y), 'z': T(3, cz0 * 16 + z),
                            **{'Text%d' % (i + 1): T(8, json.dumps({'text': lines[i] if i < len(lines) else ''})) for i in range(4)}})
        for (bid, kind) in ((54, 'minecraft:chest'), (61, 'minecraft:furnace')):
            for x, y, z in np.argwhere(ids[ox:ox + 16, :, oz:oz + 16] == bid):
                tes.append({'id': T(8, kind), 'x': T(3, cx * 16 + int(x)), 'y': T(3, int(y)), 'z': T(3, cz * 16 + int(z)), 'Items': lst(10, [])})
        Lv['TileEntities'] = lst(10, tes)
        Lv['LightPopulated'] = T(1, 1)
        regions[(cx >> 5, cz >> 5)][(cx & 31, cz & 31)] = (name, root)
    for key, ch in regions.items():
        if ch: rf.write_region(os.path.join(save, 'region', 'r.%d.%d.mca' % key), ch)
    gx, gz = cx0 * 16 + x0, cz0 * 16 + z0
    d['SpawnX'] = T(3, gx + 6); d['SpawnY'] = T(3, h + 1); d['SpawnZ'] = T(3, gz + L + 1)
    d['DayTime'] = T(4, 6000)
    d.pop('Player', None)
    rf.write_gzip_nbt(os.path.join(save, 'level.dat'), lvname, lv)
    return {'plot': [gx, h, gz], 'spawn': [gx + 6, h + 1, gz + L + 1]}


GUIDE = """History Museum (Classic 0.30 / Indev 20100223)

These versions have no signs, so here is what the museum's signs say elsewhere. The same house, garden and pond
stand on each version's own terrain; what a version doesn't have yet is simply missing.

Era row, west to east (south of the garden), each a stone pedestal with that era's block:
  gold block   CLASSIC 0.30 (2009): 49 blocks, one finite map
  diamond      INDEV 20100223 (2010): torches, chests, crafting, furnaces, farms
  jukebox      ALPHA 1.1.2 (2010): endless worlds, fences, redstone
  lapis        BETA 1.7.3 (2011): pistons, lapis, beds, wool colours
  fluix        TEKKIT 1.12.2 (2017 + mods): machines, Applied Energistics, space travel
In Classic the house has no torches, chest, furnace or crafting table, no fence and no farm: Indev brought those
(and Alpha the fence). Classic's red roof is red cloth; Alpha has only white wool; Beta brings the colours back.
"""


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('version', choices=['classic', 'indev', 'alpha', 'beta', 'tekkit'])
    ap.add_argument('paths', nargs='+')
    ap.add_argument('--template', help='a COPY of a Tekkit level.dat (for the 1.12 ids of the Tekkit era block)')
    a = ap.parse_args()
    names = {}
    if a.template:
        _, t = rf.read_gzip_nbt(a.template)
        names = {e['K'][1]: e['V'][1] for e in t[1]['FML'][1]['Registries'][1]['minecraft:blocks'][1]['ids'][1][1]}
    elif a.version == 'tekkit':
        _, t = rf.read_gzip_nbt(os.path.join(a.paths[0], 'level.dat'))
        names = {e['K'][1]: e['V'][1] for e in t[1]['FML'][1]['Registries'][1]['minecraft:blocks'][1]['ids'][1][1]}
    if a.version in ('classic', 'indev'):
        r = classic_indev(a.version, a.paths[0], a.paths[1], a.paths[2], names)
        open(os.path.join(os.path.dirname(os.path.abspath(a.paths[2])), 'MUSEUM.txt'), 'w').write(GUIDE)
    elif a.version == 'tekkit':
        r = anvil_save(a.paths[0], names)
    else:
        r = old_save(a.version, a.paths[0], names)
    print('MUSEUM', a.version, json.dumps(r))


if __name__ == '__main__':
    main()
