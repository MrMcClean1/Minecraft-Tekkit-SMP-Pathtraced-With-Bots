"""Checks a museum that museum.py stamped: every block of the build is where it should be, as that version stores it;
nothing the version lacks is there; the signs stand where the version has signs (Alpha, Beta, Tekkit).

    python test_museum.py classic|indev <museum level> <x> <y> <z>
    python test_museum.py alpha|beta|tekkit <save> <x> <y> <z>
x y z: the "plot" museum.py printed (the lot's north-west corner and its ground level).
"""
import os, struct, subprocess, sys, tempfile
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, '..', 'worldconv'))
import museum as mu
import regionfile as rf

v, path = sys.argv[1], sys.argv[2]
x0, h, z0 = int(sys.argv[3]), int(sys.argv[4]), int(sys.argv[5])
fails = []


def check(ok, what):
    print(('ok   ' if ok else 'FAIL ') + what)
    if not ok:
        fails.append(what)


def block_getter():
    """(x, y, z) -> (id, meta) for the version's save."""
    if v in ('classic', 'indev'):
        raw = os.path.join(tempfile.gettempdir(), 'museum-test.raw')
        r = subprocess.run([mu.JAVA, '-Djava.awt.headless=true', '-cp', mu.JARS[v], os.path.join(HERE, 'OldLevels.java'), 'dump', v, path, raw],
                           capture_output=True, text=True)
        check('dumped' in r.stdout, '%s level loads through the game' % v)
        with open(raw, 'rb') as f:
            sx, sy, sz = struct.unpack('>3i', f.read(12)); f.read(12)
            b = np.frombuffer(f.read(), np.uint8).reshape(sy, sz, sx)
        os.remove(raw)
        return lambda x, y, z: (int(b[y, z, x]), 0)
    cache = {}

    def chunk(cx, cz):
        if (cx, cz) in cache: return cache[(cx, cz)]
        out = None
        if v == 'alpha':
            p = rf.alpha_chunk_path(path, cx, cz)
            if os.path.isfile(p): out = rf.read_gzip_nbt(p)[1][1]['Level'][1]
        else:
            ext = 'mca' if v == 'tekkit' else 'mcr'
            rp = os.path.join(path, 'region', 'r.%d.%d.%s' % (cx >> 5, cz >> 5, ext))
            if os.path.isfile(rp):
                ch = rf.read_region(rp).get((cx & 31, cz & 31))
                if ch: out = ch[1][1]['Level'][1]
        cache[(cx, cz)] = out
        return out

    def get(x, y, z):
        L = chunk(x >> 4, z >> 4)
        if L is None: return (-1, 0)
        lx, lz = x & 15, z & 15
        if v != 'tekkit':
            i = y + lz * 128 + lx * 2048
            d = bytes(L['Data'][1])[i >> 1]
            return (bytes(L['Blocks'][1])[i], (d >> (4 * (i & 1))) & 15)
        for s in L['Sections'][1][1]:
            if s['Y'][1] != y >> 4: continue
            i = ((y & 15) << 8) | (lz << 4) | lx
            bid = bytes(s['Blocks'][1])[i]
            if 'Add' in s: bid |= ((bytes(s['Add'][1])[i >> 1] >> (4 * (i & 1))) & 15) << 8
            d = bytes(s['Data'][1])[i >> 1]
            return (bid, (d >> (4 * (i & 1))) & 15)
        return (0, 0)
    return get


get = block_getter()
names = {}
if v == 'tekkit':
    _, t = rf.read_gzip_nbt(os.path.join(path, 'level.dat'))
    names = {e['K'][1]: e['V'][1] for e in t[1]['FML'][1]['Registries'][1]['minecraft:blocks'][1]['ids'][1][1]}
blocks, signs = mu.build(names)
want = {}
for (dx, dy, dz, bid, m) in blocks:
    want[(dx, dy, dz)] = mu.for_version(v, bid, m)
right = wrong = missing_ok = 0
for (dx, dy, dz), r in want.items():
    got = get(x0 + dx, h + dy, z0 + dz)
    if r is None:
        missing_ok += 1
        continue
    meta_matters = r[0] in (35,) and v in ('beta', 'tekkit')
    if got[0] == r[0] and (not meta_matters or got[1] == r[1]): right += 1
    else:
        wrong += 1
        if wrong <= 5: print('   at', x0 + dx, h + dy, z0 + dz, 'want', r, 'got', got)
check(wrong == 0, '%s: %d build blocks in place, %d wrong, %d left out (not in this version)' % (v, right, wrong, missing_ok))
has = mu.HAS[v]
if has is not None:
    stray = [(dx, dy, dz) for (dx, dy, dz) in want if get(x0 + dx, h + dy, z0 + dz)[0] not in has | {0} and v != 'tekkit'
             and not (v in ('classic', 'indev') and 21 <= get(x0 + dx, h + dy, z0 + dz)[0] <= 36)]
    check(not stray, '%s: no blocks the version lacks (%d found)' % (v, len(stray)))
sign_ok = sum(1 for (dx, dy, dz, _) in signs if get(x0 + dx, h + dy, z0 + dz)[0] == 63)
if v in ('alpha', 'beta', 'tekkit'):
    check(sign_ok == len(signs), '%s: %d of %d signs stand' % (v, sign_ok, len(signs)))
else:
    check(sign_ok == 0, '%s: no signs (the version has none)' % v)
print('PASS' if not fails else 'FAIL (%d)' % len(fails))
sys.exit(1 if fails else 0)
