"""Checks a museum set written by museum.py: each version's blocks are only ones that version has, every era row
shows exactly the exhibits that version can show, Classic keeps all 16 cloth colours, signs and their tile
entities are in Alpha/Beta/Tekkit, and the Classic and Indev levels load through the games' own code.

    python test_museum.py <out folder written by museum.py> --template <the same Tekkit level.dat copy>
"""
import argparse, os, subprocess, sys
import numpy as np
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, '..', 'worldconv'))
import museum as mu
import regionfile as rf

ap = argparse.ArgumentParser()
ap.add_argument('out')
ap.add_argument('--template', required=True)
a = ap.parse_args()
_, tmpl = rf.read_gzip_nbt(a.template)
names = {e['K'][1]: e['V'][1] for e in tmpl[1]['FML'][1]['Registries'][1]['minecraft:blocks'][1]['ids'][1][1]}
plot = mu.build(names)
fails = []


def check(ok, what):
    print(('ok   ' if ok else 'FAIL ') + what)
    if not ok:
        fails.append(what)


def old_world(base, alpha):
    """Blocks and metadata of an Alpha/Beta save's plot as [x][y][z] (128 high), plus tile entities."""
    I = np.zeros((mu.W, 128, mu.L), np.int16)
    M = np.zeros((mu.W, 128, mu.L), np.uint8)
    tes = []
    for cx, cz, _, root in rf.old_chunks(base):
        Lv = root[1]['Level'][1]
        b = np.frombuffer(bytes(Lv['Blocks'][1]), np.uint8).reshape(16, 16, 128).transpose(0, 2, 1)
        d = np.frombuffer(bytes(Lv['Data'][1]), np.uint8)
        d = np.stack([d & 15, d >> 4], 1).reshape(16, 16, 128).transpose(0, 2, 1)
        I[cx * 16:cx * 16 + 16, :, cz * 16:cz * 16 + 16] = b
        M[cx * 16:cx * 16 + 16, :, cz * 16:cz * 16 + 16] = d
        tes += Lv['TileEntities'][1][1]
    return I, M, tes


def anvil_world(base):
    I = np.zeros((mu.W, 128, mu.L), np.int16)
    M = np.zeros((mu.W, 128, mu.L), np.uint8)
    tes = []
    for (x, z), (_, root) in rf.read_region(os.path.join(base, 'region', 'r.0.0.mca')).items():
        Lv = root[1]['Level'][1]
        for s in Lv['Sections'][1][1]:
            y = s['Y'][1] * 16
            b = np.frombuffer(bytes(s['Blocks'][1]), np.uint8).astype(np.int16)
            if 'Add' in s:
                ad = np.frombuffer(bytes(s['Add'][1]), np.uint8)
                b |= np.stack([ad & 15, ad >> 4], 1).reshape(-1).astype(np.int16) << 8
            d = np.frombuffer(bytes(s['Data'][1]), np.uint8)
            d = np.stack([d & 15, d >> 4], 1).reshape(-1)
            I[x * 16:x * 16 + 16, y:y + 16, z * 16:z * 16 + 16] = b.reshape(16, 16, 16).transpose(2, 0, 1)
            M[x * 16:x * 16 + 16, y:y + 16, z * 16:z * 16 + 16] = d.reshape(16, 16, 16).transpose(2, 0, 1)
        tes += Lv['TileEntities'][1][1]
    return I, M, tes


def row_shown(I, v, lift):
    """Per era row: how many exhibits are there."""
    out = {}
    for era, z, _, items in mu.ROWS:
        out[(era, z)] = sum(1 for i in range(len(items)) if I[22 + i * 2, mu.G + 2 + lift, z] != 0)
    return out


def expected_rows(v):
    has = mu.HAS[v]
    out = {}
    for era, z, _, items in mu.ROWS:
        n = 0
        for b, m in items:
            bid = names.get(b) if isinstance(b, str) else b
            if bid is not None and (has is None or bid in has):
                n += 1
        out[(era, z)] = n
    return out


# Classic and Indev: through the games' code
L = r'%USERPROFILE%\Desktop\MultiMC\libraries\com\mojang\minecraft'
for v, jar in (('classic', r'c0.24_st_03\minecraft-c0.24_st_03-client.jar'), ('indev', r'in-20100202-2330\minecraft-in-20100202-2330-client.jar')):
    f = os.path.join(a.out, v, 'levels', 'level0.dat')
    r = subprocess.run([mu.JAVA, '-cp', os.path.join(L, jar), os.path.join(HERE, 'OldLevels.java'), 'load', v, f],
                       capture_output=True, text=True)
    check('LOADED %s 128x64x128' % v in r.stdout, '%s level loads through the game' % v)
    ids = {int(p.split(':')[0]) for p in r.stdout.split('blocks', 1)[-1].split()}
    allowed = set(range(1, 42)) if v == 'classic' else set(range(1, 52)) | {54, 56, 57, 58}
    check(ids <= allowed, '%s uses only its own blocks (extra: %s)' % (v, sorted(ids - allowed)))
    if v == 'classic':
        check(set(range(21, 37)) <= ids, 'classic keeps all 16 cloth colours')

for v in ('alpha', 'beta', 'tekkit'):
    base = os.path.join(a.out, v, 'Museum')
    I, M, tes = anvil_world(base) if v == 'tekkit' else old_world(base, v == 'alpha')
    got, want = row_shown(I, v, mu.LIFT), expected_rows(v)
    check(got == want, '%s era rows show %s' % (v, {k[0] + str(k[1]): n for k, n in got.items()}))
    signs = [t for t in tes if t['id'][1] in ('Sign', 'minecraft:sign')]
    check(len(signs) == len(mu.ROWS) + len(mu.SIGNS), '%s has %d signs' % (v, len(signs)))
    check(all(I[t['x'][1], t['y'][1], t['z'][1]] == 63 for t in signs), '%s signs stand on sign blocks' % v)
    if v != 'tekkit':
        check(int(I.max()) <= 96, '%s has no block ids above Beta' % v)
    if v == 'alpha':
        check(not np.isin(I, list(range(21, 35)) + [36]).any(), 'alpha has no Classic cloth ids')
        check(not M[I == 35].any(), 'alpha wool is white')
    if v == 'beta':
        wool = set(M[I == 35].tolist())
        check(len(wool) >= 12, 'beta shows cloth as wool colours (%d)' % len(wool))
    if v == 'tekkit':
        check((I > 255).any(), 'tekkit has mod blocks (ids above 255)')
print('PASS' if not fails else 'FAIL (%d)' % len(fails))
sys.exit(1 if fails else 0)
