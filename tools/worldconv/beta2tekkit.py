"""Convert an Alpha 1.1.2 or Beta 1.7.3 save into a Tekkit SMP (Minecraft 1.12.2, Anvil) save.

    python -I beta2tekkit.py <old save COPY> <new save folder> --template <a Tekkit level.dat COPY>
                             [--usercache <Tekkit usercache.json>] [--name "World name"]

Never writes the input. The output folder must not exist yet.

What carries over:
  * terrain (blocks, metadata, light) of the overworld and, for Beta, the Nether (DIM-1)
  * chests, furnaces, dispensers, signs, spawners, note blocks, jukeboxes, pistons, with their items
  * animals, monsters, dropped items, paintings, minecarts, boats
  * the player (position, health, inventory, armour) as the single-player host
  * Classic Bots (entity "ClassicBot") become Tekkit bots: name, owner (followed, liked), home, farm,
    inventory, chores, and a diary line saying where they came from
The level.dat comes from the template, so the Forge id registry matches the pack; seed, spawn, time and
name come from the old save. Blocks and items Tekkit doesn't know (mod ids above vanilla's) become air or
are dropped, and are counted in the report.
"""
import argparse, collections, copy, hashlib, json, os, random, sys, uuid
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import regionfile as rf

DATA_VERSION = 1343  # Minecraft 1.12.2

# Block ids that mean something else (or nothing) in 1.12
BLOCK_FIX = {36: 0,   # moving piston: only exists while a piston moves
             95: 0}   # Beta's April Fools locked chest; 95 is stained glass in 1.12
MAX_OLD_BLOCK = 96    # Beta 1.7.3's last block (trapdoor)

TE_IDS = {'Chest': 'minecraft:chest', 'Furnace': 'minecraft:furnace', 'Sign': 'minecraft:sign',
          'MobSpawner': 'minecraft:mob_spawner', 'Music': 'minecraft:noteblock', 'Trap': 'minecraft:dispenser',
          'Piston': 'minecraft:piston', 'RecordPlayer': 'minecraft:jukebox'}
MOBS = {'Pig': 'pig', 'Cow': 'cow', 'Sheep': 'sheep', 'Chicken': 'chicken', 'Squid': 'squid', 'Wolf': 'wolf',
        'Creeper': 'creeper', 'Skeleton': 'skeleton', 'Spider': 'spider', 'Zombie': 'zombie', 'Slime': 'slime',
        'Ghast': 'ghast', 'PigZombie': 'zombie_pigman', 'Giant': 'giant', 'Item': 'item', 'Painting': 'painting',
        'Boat': 'boat', 'PrimedTnt': 'tnt', 'Arrow': 'arrow', 'Monster': 'zombie',
        'FallingSand': 'falling_block'}  # 1.12 still reads the old "Tile" byte
MINECARTS = {0: 'minecart', 1: 'chest_minecart', 2: 'furnace_minecart'}


def T(t, v):
    return (t, v)


def comp(**kw):
    return (10, dict(kw))


def lst(et, items):
    return (9, (et, items))


def offline_uuid(name):
    """Java's UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(UTF_8))."""
    h = bytearray(hashlib.md5(('OfflinePlayer:' + name).encode('utf8')).digest())
    h[6] = (h[6] & 0x0F) | 0x30
    h[8] = (h[8] & 0x3F) | 0x80
    return uuid.UUID(bytes=bytes(h))


def uuid_longs(u):
    i = u.int
    hi, lo = i >> 64, i & ((1 << 64) - 1)
    s = lambda v: v - (1 << 64) if v >= 1 << 63 else v
    return s(hi), s(lo)


def block_pos_long(x, y, z):
    v = ((x & 0x3FFFFFF) << 38) | ((y & 0xFFF) << 26) | (z & 0x3FFFFFF)
    return v - (1 << 64) if v >= 1 << 63 else v


class Converter:
    def __init__(self, template, usercache=None):
        self.tname, self.tmpl = rf.read_gzip_nbt(template)
        reg = self.tmpl[1]['FML'][1]['Registries'][1]
        self.item_names = {}
        for e in reg['minecraft:items'][1]['ids'][1][1]:
            self.item_names.setdefault(e['V'][1], e['K'][1])
        self.block_ids = {e['V'][1] for e in reg['minecraft:blocks'][1]['ids'][1][1]}
        self.users = {}
        if usercache and os.path.isfile(usercache):
            for u in json.load(open(usercache, encoding='utf8')):
                self.users[u['name'].lower()] = uuid.UUID(u['uuid'])
        self.report = collections.Counter()
        self.bots = []  # (bot entity compound, dimension)
        lut = np.arange(256, dtype=np.uint8)
        for b in range(256):
            if b in BLOCK_FIX:
                lut[b] = BLOCK_FIX[b]
            elif b > MAX_OLD_BLOCK or b not in self.block_ids:
                lut[b] = 0
        self.lut = lut

    def uuid_of(self, name):
        return self.users.get(name.lower()) or offline_uuid(name)

    # ------------------------------------------------------------------ items
    def item(self, it, keep_slot=True):
        """Old item compound {id short, Count, Damage, Slot?} -> 1.12, or None if unknown."""
        old = it['id'][1]
        name = self.item_names.get(old)
        if name is None or (old < 256 and old > MAX_OLD_BLOCK) or old in BLOCK_FIX:
            self.report['items dropped (unknown id %d)' % old] += 1
            return None
        out = {'id': T(8, name), 'Count': T(1, it['Count'][1]), 'Damage': T(2, it.get('Damage', (2, 0))[1])}
        if keep_slot and 'Slot' in it:
            out['Slot'] = T(1, it['Slot'][1])
        return out

    def items(self, l):
        out = []
        for it in l[1][1] if l else []:
            c = self.item(it)
            if c:
                out.append(c)
        return lst(10, out)

    # ------------------------------------------------------------------ tile entities
    def tile(self, t):
        old = t['id'][1]
        new = TE_IDS.get(old)
        if not new:
            self.report['tile entities dropped (%s)' % old] += 1
            return None
        t = dict(t)
        t['id'] = T(8, new)
        if 'Items' in t:
            t['Items'] = self.items(t['Items'])
        if old == 'Sign':
            for i in range(1, 5):
                k = 'Text%d' % i
                t[k] = T(8, json.dumps({'text': t.get(k, (8, ''))[1]}))
        if old == 'MobSpawner':
            mob = MOBS.get(t.get('EntityId', (8, 'Pig'))[1], 'pig')
            t['SpawnData'] = comp(id=T(8, 'minecraft:' + mob))
            t.pop('EntityId', None)
        self.report['tile entities kept'] += 1
        return t

    # ------------------------------------------------------------------ entities
    def entity(self, e, dim):
        old = e['id'][1]
        if old == 'ClassicBot':
            self.bots.append((e, dim))
            return None
        if old == 'Minecart':
            new = MINECARTS.get(e.get('Type', (3, 0))[1], 'minecart')
        else:
            new = MOBS.get(old)
        if not new:
            self.report['entities dropped (%s)' % old] += 1
            return None
        e = dict(e)
        e['id'] = T(8, 'minecraft:' + new)
        if old == 'Item':
            it = self.item(e['Item'][1], keep_slot=False)
            if not it:
                return None
            e['Item'] = (10, it)
        if 'Items' in e:
            e['Items'] = self.items(e['Items'])
        if old == 'Wolf' and e.get('Owner', (8, ''))[1]:
            e['OwnerUUID'] = T(8, str(self.uuid_of(e['Owner'][1])))
        self.report['entities kept'] += 1
        return e

    # ------------------------------------------------------------------ chunks
    def chunk(self, root, dim):
        L = root[1]['Level'][1]
        cx, cz = L['xPos'][1], L['zPos'][1]
        # old layout: index = y + z*128 + x*2048  ->  arrays [x][z][y]
        blocks = self.lut[np.frombuffer(bytes(L['Blocks'][1]), np.uint8)].reshape(16, 16, 128)
        changed = int(np.count_nonzero(blocks != np.frombuffer(bytes(L['Blocks'][1]), np.uint8).reshape(16, 16, 128)))
        if changed:
            self.report['blocks turned to air or fixed'] += changed

        def nib(name, fill):
            if name not in L:
                return np.full((16, 16, 128), fill, np.uint8)
            raw = np.frombuffer(bytes(L[name][1]), np.uint8)
            out = np.empty(raw.size * 2, np.uint8)
            out[0::2] = raw & 15
            out[1::2] = raw >> 4
            return out.reshape(16, 16, 128)

        data, sky, blk = nib('Data', 0), nib('SkyLight', 15), nib('BlockLight', 0)
        data[blocks == 0] = 0

        def pack(a):  # [y][z][x] flat -> nibbles, low first
            f = a.reshape(-1)
            return bytearray((f[0::2] | (f[1::2] << 4)).astype(np.uint8).tobytes())

        sections = []
        for sy in range(8):
            sl = slice(sy * 16, sy * 16 + 16)
            b = blocks[:, :, sl]
            if not b.any():
                continue
            tr = lambda a: np.ascontiguousarray(a[:, :, sl].transpose(2, 1, 0))  # -> [y][z][x]
            sections.append({'Y': T(1, sy), 'Blocks': T(7, bytearray(tr(blocks).tobytes())),
                             'Data': T(7, pack(tr(data))), 'SkyLight': T(7, pack(tr(sky))),
                             'BlockLight': T(7, pack(tr(blk)))})
        if 'HeightMap' in L:
            hm = list(np.frombuffer(bytes(L['HeightMap'][1]), np.uint8).astype(int))
        else:
            hm = [0] * 256
        ents = [x for x in (self.entity(e, dim) for e in L.get('Entities', (9, (10, [])))[1][1]) if x]
        tes = [x for x in (self.tile(t) for t in L.get('TileEntities', (9, (10, [])))[1][1]) if x]
        level = {'xPos': T(3, cx), 'zPos': T(3, cz), 'LastUpdate': T(4, L.get('LastUpdate', (4, 0))[1]),
                 'LightPopulated': T(1, 1), 'TerrainPopulated': T(1, 1), 'V': T(1, 1), 'InhabitedTime': T(4, 0),
                 'Biomes': T(7, bytearray([1] * 256)), 'HeightMap': T(11, [int(v) for v in hm]),
                 'Sections': lst(10, sections), 'Entities': lst(10, ents), 'TileEntities': lst(10, tes)}
        self.report['chunks'] += 1
        return cx, cz, ('', comp(Level=(10, level), DataVersion=T(3, DATA_VERSION)))

    def dimension(self, src, dst, folder, dim):
        regions = collections.defaultdict(dict)
        for cx, cz, _, root in rf.old_chunks(src, folder):
            cx, cz, out = self.chunk(root, dim)
            regions[(cx >> 5, cz >> 5)][(cx & 31, cz & 31)] = out
        for (rx, rz), chunks in regions.items():
            rf.write_region(os.path.join(dst, folder or '', 'region', 'r.%d.%d.mca' % (rx, rz)), chunks)
        return len(regions)

    # ------------------------------------------------------------------ players and bots
    def player(self, p, dim=0):
        """Old player (or bot) compound -> 1.12 player NBT."""
        inv = []
        for it in p.get('Inventory', p.get('Inv', (9, (10, []))))[1][1]:
            s = it['Slot'][1] & 255
            if s >= 80 and s < 100:
                continue  # Beta's crafting grid
            c = self.item(it)
            if c:
                inv.append(c)
        pos = p.get('Pos', (9, (6, [0.0, 80.0, 0.0])))
        return {'Pos': pos, 'Motion': lst(6, [0.0, 0.0, 0.0]),
                'Rotation': p.get('Rotation', (9, (5, [0.0, 0.0]))),
                'FallDistance': T(5, 0.0), 'Fire': T(2, -20), 'Air': T(2, 300), 'OnGround': T(1, 1),
                'Dimension': T(3, dim), 'Invulnerable': T(1, 0), 'PortalCooldown': T(3, 0),
                'Health': T(5, float(max(1, p.get('Health', (2, 20))[1]))), 'HurtTime': T(2, 0), 'DeathTime': T(2, 0),
                'Inventory': lst(10, inv), 'SelectedItemSlot': T(3, 0), 'playerGameType': T(3, 0),
                'foodLevel': T(3, 20), 'foodSaturationLevel': T(5, 5.0), 'XpLevel': T(3, 0), 'XpP': T(5, 0.0),
                'XpTotal': T(3, 0), 'Score': T(3, p.get('Score', (3, 0))[1])}

    def bot(self, e, dim, dst, day):
        name = e.get('BotName', (8, 'Bot'))[1] or 'Bot'
        owner = e.get('Owner', (8, ''))[1]
        u = offline_uuid(name)
        rnd = random.Random(name)
        roles = ['MINER', 'LUMBERJACK', 'BUILDER', 'EXPLORER', 'FIGHTER', 'TRADER', 'TECHNICIAN', 'GENERALIST']
        pers = {k: T(5, rnd.random()) for k in ('mining', 'building', 'exploring', 'fighting', 'trading', 'chatty', 'bravery')}
        pers['helping'] = T(5, 0.3 + rnd.random() * 0.7)
        pers['greed'] = T(5, rnd.random() * 0.6)
        pers['role'] = T(8, rnd.choice(roles))
        places = {}
        if e.get('HasHome', (1, 0))[1]:
            places['home@%d' % dim] = T(4, block_pos_long(e['HomeX'][1], e['HomeY'][1], e['HomeZ'][1]))
        if e.get('HasFarm', (1, 0))[1]:
            places['farm@%d' % dim] = T(4, block_pos_long(e['FarmX'][1], e['FarmY'][1], e['FarmZ'][1]))
        chores, other = {}, []
        for c in e.get('Chores', (9, (10, [])))[1][1]:
            what, n = c['What'][1], c['Count'][1]
            w = what.lower()
            key = 'wood' if any(k in w for k in ('wood', 'log', 'plank')) else \
                  'mine' if any(k in w for k in ('ore', 'coal', 'iron', 'gold', 'diamond', 'cobble', 'stone', 'redstone')) else None
            if key:
                chores[key] = T(3, n)
            else:
                other.append('%s x%d' % (what, n))
        mode = e.get('Mode', (8, 'FOLLOW'))[1]
        diary = 'Came over from the old world with %s.' % (owner or 'nobody')
        if other:
            diary += ' I was still working on: ' + ', '.join(other) + '.'
        t = {'name': T(8, name), 'uuid': T(8, str(u)), 'personality': (10, pers),
             'memory': comp(places=(10, places), seen=comp(), visited=lst(4, []), depth=comp(), learned=comp()),
             'experience': comp(), 'talk': comp(diary=lst(10, [{'day': T(4, day), 't': T(8, diary)}])),
             'roleGiven': T(1, 0), 'questsOffUntil': T(4, 0), 'chores': (10, chores), 'perms': comp(),
             'opinion': comp(), 'stats': comp(), 'owned': T(11, [])}
        if owner:
            ou = self.uuid_of(owner)
            t['opinion'] = comp(**{str(ou): T(3, 60)})
            if mode == 'FOLLOW':
                t['leader'] = T(8, str(ou))
        pd = self.player(e, dim)
        hi, lo = uuid_longs(u)
        pd['UUIDMost'], pd['UUIDLeast'] = T(4, hi), T(4, lo)
        rf.write_gzip_nbt(os.path.join(dst, 'playerdata', '%s.dat' % u), '', (10, pd))
        self.report['bots carried over'] += 1
        return t

    # ------------------------------------------------------------------ the whole save
    def convert(self, src, dst, name=None):
        if os.path.exists(dst):
            raise SystemExit('%s exists; give a new folder' % dst)
        if os.path.abspath(src) == os.path.abspath(dst):
            raise SystemExit('input and output are the same folder')
        _, old = rf.read_gzip_nbt(os.path.join(src, 'level.dat'))
        od = old[1]['Data'][1]
        os.makedirs(dst)
        self.dimension(src, dst, None, 0)
        if os.path.isdir(os.path.join(src, 'DIM-1')):
            self.dimension(src, dst, 'DIM-1', -1)
        lv = copy.deepcopy(self.tmpl)
        d = lv[1]['Data'][1]
        for k in ('RandomSeed', 'SpawnX', 'SpawnY', 'SpawnZ', 'raining', 'rainTime', 'thundering', 'thunderTime'):
            if k in od:
                d[k] = od[k]
        d['Time'] = od.get('Time', (4, 0))
        d['DayTime'] = (4, od.get('Time', (4, 0))[1])
        d['LevelName'] = T(8, name or od.get('LevelName', (8, 'Converted'))[1])
        d['GameType'] = T(3, 0)
        d['hardcore'] = T(1, 0)
        d['initialized'] = T(1, 1)
        d['generatorName'] = T(8, 'default')
        d['generatorOptions'] = T(8, '')
        if 'Player' in od:
            d['Player'] = (10, self.player(od['Player'][1], od['Player'][1].get('Dimension', (3, 0))[1]))
        else:
            d.pop('Player', None)
        rf.write_gzip_nbt(os.path.join(dst, 'level.dat'), self.tname, lv)
        day = od.get('Time', (4, 0))[1] // 24000
        roster = [self.bot(e, dim, dst, day) for e, dim in self.bots]
        if roster:
            rf.write_gzip_nbt(os.path.join(dst, 'data', 'tekkitbots_roster.dat'), '',
                              comp(data=comp(bots=lst(10, roster), phrases=comp()), DataVersion=T(3, DATA_VERSION)))
        return self.report


def main():
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('src')
    ap.add_argument('dst')
    ap.add_argument('--template', required=True, help='a COPY of a Tekkit level.dat (for the Forge id registry)')
    ap.add_argument('--usercache', help="Tekkit's usercache.json, to find the owners' real UUIDs")
    ap.add_argument('--name')
    a = ap.parse_args()
    rep = Converter(a.template, a.usercache).convert(a.src, a.dst, a.name)
    for k, v in sorted(rep.items()):
        print('%-50s %d' % (k, v))


if __name__ == '__main__':
    main()
