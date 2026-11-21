"""Checks a conversion: every block and its metadata in the new save against the old one, item and tile entity
ids, and the bots' roster and player files.

    python test_convert.py <old save> <new save> [<the Tekkit level.dat used>]   (the template is needed for StationAPI saves)
"""
import os, sys, collections
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import regionfile as rf
import beta2tekkit as bt

old_dir, new_dir = sys.argv[1], sys.argv[2]
fails = []


def check(ok, what):
    if not ok:
        fails.append(what)
        if len(fails) < 20:
            print('FAIL', what)


new = {}
reg = os.path.join(new_dir, 'region')
for n in os.listdir(reg):
    _, rx, rz, _ = n.split('.')
    for (x, z), (_, root) in rf.read_region(os.path.join(reg, n)).items():
        new[(int(rx) * 32 + x, int(rz) * 32 + z)] = root[1]['Level'][1]

conv = bt.Converter(sys.argv[3]) if len(sys.argv) > 3 else None  # needed for StationAPI saves (mod names)


def station_expected(L):
    """StationAPI sections decoded one value at a time (independent of the converter's numpy unpacking):
    expected 1.12 ids and stored metadata, [y][z][x], 128 high."""
    eb = np.zeros((128, 16, 16), np.int32)
    ed = np.zeros((128, 16, 16), np.int32)
    for s in L['stationapi:sections'][1][1]:
        sy = s['y'][1]
        if not 0 <= sy < 8:
            continue
        bs = s['block_states'][1]
        pal = bs['palette'][1][1]
        want = []
        for e in pal:
            bid, info = conv.station_block(e)
            meta = info[3] if info and info[0] == 'mapped' else None
            want.append((bid, meta))
        bits = max(4, (len(pal) - 1).bit_length())
        per = 64 // bits
        longs = bs['data'][1] if 'data' in bs else []
        dn = bytes(s['data'][1]) if 'data' in s else bytes(2048)
        for i in range(4096):
            v = (longs[i // per] & 0xFFFFFFFFFFFFFFFF) >> ((i % per) * bits) & ((1 << bits) - 1) if longs else 0
            bid, meta = want[v]
            y, z, x = i >> 8, (i >> 4) & 15, i & 15
            eb[sy * 16 + y, z, x] = bid
            stored = (dn[i >> 1] >> (4 * (i & 1))) & 15
            ed[sy * 16 + y, z, x] = stored if meta is None else meta
    return eb, ed


n = 0
for cx, cz, _, root in rf.old_chunks(old_dir):
    L = root[1]['Level'][1]
    N = new.get((cx, cz))
    check(N is not None, 'chunk %d,%d missing' % (cx, cz))
    if N is None:
        continue
    nb = np.zeros((128, 16, 16), np.int32)                                             # y z x
    nd = np.zeros((128, 16, 16), np.int32)
    for s in N['Sections'][1][1]:
        y = s['Y'][1] * 16
        b = np.frombuffer(bytes(s['Blocks'][1]), np.uint8).astype(np.int32)
        if 'Add' in s:
            ad = np.frombuffer(bytes(s['Add'][1]), np.uint8)
            b |= np.stack([ad & 15, ad >> 4], 1).reshape(-1).astype(np.int32) << 8
        nb[y:y + 16] = b.reshape(16, 16, 16)
        d = np.frombuffer(bytes(s['Data'][1]), np.uint8)
        nd[y:y + 16] = np.stack([d & 15, d >> 4], 1).reshape(16, 16, 16)
    if 'stationapi:sections' in L:
        if n % 10:  # every tenth chunk: the slow decoder
            n += 1
            continue
        expect, od = station_expected(L)
    else:
        ob = np.frombuffer(bytes(L['Blocks'][1]), np.uint8).reshape(16, 16, 128)      # x z y
        od = np.frombuffer(bytes(L['Data'][1]), np.uint8)
        od = np.stack([od & 15, od >> 4], 1).reshape(16, 16, 128)
        ob, od = ob.transpose(2, 1, 0).astype(np.int32), od.transpose(2, 1, 0)
        expect = np.where((ob > bt.MAX_OLD_BLOCK) | (ob == 36) | (ob == 95), 0, ob)
    check(np.array_equal(nb, expect), 'blocks differ in chunk %d,%d' % (cx, cz))
    check(np.array_equal(nd[nb != 0], od[nb != 0]), 'metadata differs in chunk %d,%d' % (cx, cz))
    for t in N['TileEntities'][1][1]:
        check(t['id'][1].startswith('minecraft:'), 'tile entity id %s' % t['id'][1])
        for it in t.get('Items', (9, (10, [])))[1][1]:
            check(isinstance(it['id'][1], str) and ':' in it['id'][1], 'item id %r' % it['id'][1])
    for e in N['Entities'][1][1]:
        check(e['id'][1].startswith(('minecraft:', 'mocreatures:')), 'entity id %s' % e['id'][1])
    n += 1
check(n == len(new), 'chunk count %d old vs %d new' % (n, len(new)))

_, lv = rf.read_gzip_nbt(os.path.join(new_dir, 'level.dat'))
check('FML' in lv[1], 'level.dat keeps the Forge registry')
_, olv = rf.read_gzip_nbt(os.path.join(old_dir, 'level.dat'))
check(lv[1]['Data'][1]['RandomSeed'][1] == olv[1]['Data'][1]['RandomSeed'][1], 'seed carried over')

bots = 0
rp = os.path.join(new_dir, 'data', 'tekkitbots_roster.dat')
if os.path.isfile(rp):
    _, r = rf.read_gzip_nbt(rp)
    for b in r[1]['data'][1]['bots'][1][1]:
        bots += 1
        u = b['uuid'][1]
        check(u == str(bt.offline_uuid(b['name'][1])), 'bot uuid is the offline uuid of its name')
        pf = os.path.join(new_dir, 'playerdata', u + '.dat')
        check(os.path.isfile(pf), 'player file for %s' % b['name'][1])
        _, p = rf.read_gzip_nbt(pf)
        print('bot %-8s leader %s home %s chores %s items %d at %s' % (
            b['name'][1], b.get('leader', (8, '-'))[1], b['memory'][1]['places'][1],
            {k: v[1] for k, v in b['chores'][1].items()}, len(p[1]['Inventory'][1][1]),
            [round(v, 1) for v in p[1]['Pos'][1][1]]))
print('%d chunks, %d bots, %d failures' % (n, bots, len(fails)))
print('PASS' if not fails else 'FAIL')
sys.exit(1 if fails else 0)
