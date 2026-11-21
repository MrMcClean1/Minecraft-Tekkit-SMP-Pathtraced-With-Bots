"""Test fixture: puts a Classic Bot into a COPY of a Beta save, next to its spawn, so the converter's bot path can be
tested on worlds that have none saved (the bot tests clean theirs up). Refuses anything inside MultiMC.

    python add_test_bot.py <save copy> [--name Tess] [--owner Mr_McClean]
"""
import argparse, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import regionfile as rf
import modmap as mm

ap = argparse.ArgumentParser()
ap.add_argument('save')
ap.add_argument('--name', default='Tess')
ap.add_argument('--owner', default='Mr_McClean')
a = ap.parse_args()
if 'multimc' in os.path.abspath(a.save).lower():
    raise SystemExit('refusing: that is inside MultiMC; give a copy')

_, lv = rf.read_gzip_nbt(os.path.join(a.save, 'level.dat'))
d = lv[1]['Data'][1]
sx, sy, sz = d['SpawnX'][1], d['SpawnY'][1], d['SpawnZ'][1]
cx, cz = sx >> 4, sz >> 4
name_of = {v: k for k, v in mm.STATION_ITEM_NUM.items()}
reg_path = os.path.join(a.save, 'region', 'r.%d.%d.mcr' % (cx >> 5, cz >> 5))
chunks = rf.read_region(reg_path)
key = (cx & 31, cz & 31)
name, root = chunks[key]
L = root[1]['Level'][1]
uses_names = 'stationapi:sections' in L
inv = []
for slot, num, count, dmg in ((0, 274, 1, 0), (1, 17, 12, 0), (2, 4, 40, 0), (3, 263, 9, 0), (4, 297, 3, 0)):
    it = {'Slot': (1, slot), 'Count': (1, count), 'Damage': (2, dmg)}
    if uses_names:
        it['stationapi:id'] = (8, name_of[num])
    else:
        it['id'] = (2, num)
    inv.append(it)
if uses_names:  # a modded item too: IC2 rubber (item 29960 + 256 in IC2.cfg)
    inv.append({'Slot': (1, 5), 'Count': (1, 6), 'Damage': (2, 0), 'stationapi:id': (8, 'mod_IC2:30216')})
bot = {'id': (8, 'ClassicBot'), 'Pos': (9, (6, [sx + 2.5, float(sy + 1), sz + 0.5])), 'Motion': (9, (6, [0.0, 0.0, 0.0])),
       'Rotation': (9, (5, [0.0, 0.0])), 'FallDistance': (5, 0.0), 'Fire': (2, -1), 'Air': (2, 300), 'OnGround': (1, 1),
       'Health': (2, 20), 'HurtTime': (2, 0), 'DeathTime': (2, 0), 'AttackTime': (2, 0),
       'BotName': (8, a.name), 'Owner': (8, a.owner), 'HasHome': (1, 1),
       'HomeX': (3, sx + 4), 'HomeY': (3, sy), 'HomeZ': (3, sz + 4), 'Inv': (9, (10, inv)), 'Mode': (8, 'FOLLOW'),
       'Chores': (9, (10, [{'What': (8, 'wood'), 'Count': (3, 16)}, {'What': (8, 'torch'), 'Count': (3, 8)}])),
       'HasFarm': (1, 0)}
old = L.get('Entities', (9, (10, [])))[1][1]  # an empty list may be typed as a byte list
L['Entities'] = (9, (10, [e for e in old if isinstance(e, dict) and e['id'][1] != 'ClassicBot'] + [bot]))
rf.write_region(reg_path, chunks)
print('added bot %s (owner %s) at %d %d %d in chunk %d,%d%s' % (a.name, a.owner, sx + 2, sy + 1, sz, cx, cz,
                                                                  ', StationAPI names' if uses_names else ''))
