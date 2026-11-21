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
import modmap as mm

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
    def __init__(self, template, usercache=None, ic2cfg=None):
        self.tname, self.tmpl = rf.read_gzip_nbt(template)
        reg = self.tmpl[1]['FML'][1]['Registries'][1]
        self.item_names = {}
        for e in reg['minecraft:items'][1]['ids'][1][1]:
            self.item_names.setdefault(e['V'][1], e['K'][1])
        self.item_ids = {e['K'][1] for e in reg['minecraft:items'][1]['ids'][1][1]}
        self.block_by_name = {e['K'][1]: e['V'][1] for e in reg['minecraft:blocks'][1]['ids'][1][1]}
        self.block_ids = set(self.block_by_name.values())
        self.ic2_blocks, self.ic2_items = mm.read_ic2_cfg(ic2cfg) if ic2cfg else ({v: k for k, v in mm.IC2_BLOCK_DEFAULTS.items()}, {})
        self.facing_at = {}
        self.entity_ids = {e['K'][1] for e in reg['minecraft:entities'][1]['ids'][1][1]} if 'minecraft:entities' in reg else set()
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
        """Old item compound {id short (or StationAPI's stationapi:id name), Count, Damage, Slot?} -> 1.12, or None."""
        damage = it.get('Damage', (2, 0))[1]
        if 'stationapi:id' in it:
            sname = it['stationapi:id'][1]
            got = self.station_item(sname, damage, it.get('Count', (1, 1))[1])
            if got is None:
                self.report[('item', 'dropped', sname)] += it.get('Count', (1, 1))[1]
                return None
            name, damage = got
        else:
            old = it['id'][1]
            name = self.item_names.get(old)
            if name is None or (old < 256 and old > MAX_OLD_BLOCK) or old in BLOCK_FIX:
                self.report[('item', 'dropped', 'id %d' % old)] += 1
                return None
        out = {'id': T(8, name), 'Count': T(1, it['Count'][1]), 'Damage': T(2, damage)}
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
    def station_item(self, sname, damage, it_count=1):
        """A StationAPI item name -> (1.12 name, damage), or None."""
        if sname in mm.STATION_ITEM_NUM:
            n = self.item_names.get(mm.STATION_ITEM_NUM[sname])
            return (n, damage) if n else None
        if sname.startswith('mod_IC2:') and sname[8:].isdigit():
            num = int(sname[8:])
            key = self.ic2_items.get(num) or self.ic2_blocks.get(num)
            to = mm.IC2_ITEMS.get(key) or mm.IC2_BLOCKS.get(key)
            if to is None:
                return None
            name, meta = to
            if isinstance(meta, dict):
                meta = meta.get(damage)
                if meta is None:
                    return None
            self.report[('item', 'mapped', '%s (%s) -> %s:%d' % (sname, key, name, meta))] += it_count
            return (name, meta) if name in self.item_ids else None
        to = mm.STATION_MOD_ITEMS.get(sname)
        if to and to[0] in self.item_ids:
            self.report[('item', 'mapped', '%s -> %s:%d' % (sname, to[0], to[1]))] += it_count
            return to
        return None

    def tile(self, t):
        old = t['id'][1]
        new = TE_IDS.get(old) or {'ironchests:iron_chest': 'minecraft:ironchest.iron'}.get(old)
        if not new:
            self.report[('tile entity', 'dropped', old)] += 1
            return None
        t = {k: v for k, v in t.items() if k not in ('attachments', 'ManagedTankData', 'ManagedInventoryData', 'Material')}
        t['id'] = T(8, new)
        if old == 'ironchests:iron_chest':
            t['facing'] = T(1, self.facing_at.get((t['x'][1], t['y'][1], t['z'][1]), 3))
            self.report[('tile entity', 'mapped', 'ironchests:iron_chest -> minecraft:ironchest.iron')] += 1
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
        if not new and old.startswith('mocreatures:'):
            low = old.split(':', 1)[1].lower()
            low = mm.MOCREATURES.get(low, low)
            if 'mocreatures:' + low in self.entity_ids:
                e = dict(e)
                e['id'] = T(8, 'mocreatures:' + low)
                self.report[('entity', 'mapped', '%s -> mocreatures:%s' % (old, low))] += 1
                return e
        if not new:
            self.report[('entity', 'dropped', old)] += 1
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
    def station_block(self, entry):
        """A StationAPI palette entry -> (1.12 id, meta or None to keep the stored one), (0, 0) if dropped."""
        name = entry['Name'][1]
        key = name
        if name in mm.STATION_BLOCK_NUM:
            n = mm.STATION_BLOCK_NUM[name]
            n = BLOCK_FIX.get(n, n)
            return (n if n in self.block_ids else 0), None
        props = {k: v[1] for k, v in entry.get('Properties', (10, {}))[1].items()}
        to = None
        if name.startswith('mod_IC2:') and name[8:].isdigit():
            key = self.ic2_blocks.get(int(name[8:]))
            to = mm.IC2_BLOCKS.get(key)
            key = '%s (%s)' % (name, key)
        else:
            to = mm.STATION_MOD_BLOCKS.get(name)
        if to is None or to[0] not in self.block_by_name:
            return 0, ('dropped', name)
        meta = to[1]
        if meta == 'facing':
            meta = mm.HORIZONTAL_META.get(props.get('facing'), 0)
        return self.block_by_name[to[0]], ('mapped', key, to[0], meta)

    def chunk(self, root, dim):
        L = root[1]['Level'][1]
        cx, cz = L['xPos'][1], L['zPos'][1]
        if 'stationapi:sections' in L:
            blocks, data, sky, blk = self.station_columns(L, cx, cz)
        else:
            blocks, data, sky, blk = self.old_columns(L)
        return self.anvil_chunk(L, cx, cz, dim, blocks, data, sky, blk)

    def station_columns(self, L, cx, cz):
        """StationAPI sections (palette + packed longs, then Beta's metadata and light nibbles, index y<<8|z<<4|x)
        -> arrays [x][z][y], 128 high, ids as 1.12 numbers."""
        blocks = np.zeros((16, 16, 128), np.int16)
        data = np.zeros((16, 16, 128), np.uint8)
        sky = np.full((16, 16, 128), 15, np.uint8)
        blk = np.zeros((16, 16, 128), np.uint8)

        def nib(raw):
            raw = np.frombuffer(bytes(raw), np.uint8)
            out = np.empty(raw.size * 2, np.uint8)
            out[0::2] = raw & 15
            out[1::2] = raw >> 4
            return out.reshape(16, 16, 16).transpose(2, 1, 0)  # [y][z][x] -> [x][z][y]

        for s in L['stationapi:sections'][1][1]:
            sy = s['y'][1]
            if not 0 <= sy < 8:
                continue
            ys = slice(sy * 16, sy * 16 + 16)
            bs = s['block_states'][1]
            pal = bs['palette'][1][1]
            ids = np.zeros(len(pal), np.int16)
            metas = np.full(len(pal), -1, np.int16)
            for i, e in enumerate(pal):
                bid, info = self.station_block(e)
                ids[i] = bid
                if info and info[0] == 'mapped':
                    metas[i] = -1 if info[3] is None else info[3]
                if info:
                    e['_info'] = info
            if 'data' in bs and len(pal) > 1:
                bits = max(4, (len(pal) - 1).bit_length())
                per = 64 // bits
                longs = np.array([v & 0xFFFFFFFFFFFFFFFF for v in bs['data'][1]], np.uint64)
                shifts = (np.arange(per, dtype=np.uint64) * np.uint64(bits))
                idx = ((longs[:, None] >> shifts[None, :]) & np.uint64((1 << bits) - 1)).reshape(-1)[:4096].astype(np.int64)
            else:
                idx = np.zeros(4096, np.int64)
            idx = idx.reshape(16, 16, 16).transpose(2, 1, 0)  # -> [x][z][y]
            meta = nib(s['data'][1]) if 'data' in s else np.zeros((16, 16, 16), np.uint8)
            m = metas[idx]
            meta = np.where(m >= 0, m, meta).astype(np.uint8)
            b = ids[idx]
            blocks[:, :, ys] = b
            data[:, :, ys] = meta
            if 'sky_light' in s:
                sky[:, :, ys] = nib(s['sky_light'][1])
            if 'block_light' in s:
                blk[:, :, ys] = nib(s['block_light'][1])
            # the report, counted per block
            counts = np.bincount(idx.reshape(-1), minlength=len(pal))
            for i, e in enumerate(pal):
                info = e.get('_info')
                if info and counts[i]:
                    if info[0] == 'dropped':
                        self.report[('block', 'dropped', info[1])] += int(counts[i])
                    else:
                        self.report[('block', 'mapped', '%s -> %s:%s' % (info[1], info[2], 'kept' if info[3] is None else info[3]))] += int(counts[i])
                if e['Name'][1] == 'ironchests:iron_chest':
                    f = mm.FACING_BYTE.get({k: v[1] for k, v in e.get('Properties', (10, {}))[1].items()}.get('facing'), 3)
                    for x, z, y in zip(*np.nonzero(idx == i)):
                        self.facing_at[(cx * 16 + int(x), sy * 16 + int(y), cz * 16 + int(z))] = f
        return blocks, data, sky, blk

    def old_columns(self, L):
        # old layout: index = y + z*128 + x*2048  ->  arrays [x][z][y]
        raw = np.frombuffer(bytes(L['Blocks'][1]), np.uint8).reshape(16, 16, 128)
        blocks = self.lut[raw].astype(np.int16)
        changed = int(np.count_nonzero(blocks != raw))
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

        return blocks, nib('Data', 0), nib('SkyLight', 15), nib('BlockLight', 0)

    def anvil_chunk(self, L, cx, cz, dim, blocks, data, sky, blk):
        data = data.copy()
        data[blocks == 0] = 0

        def pack(a):  # [y][z][x] flat -> nibbles, low first
            f = a.reshape(-1).astype(np.uint8)
            return bytearray((f[0::2] | (f[1::2] << 4)).astype(np.uint8).tobytes())

        sections = []
        for sy in range(8):
            sl = slice(sy * 16, sy * 16 + 16)
            if not blocks[:, :, sl].any():
                continue
            tr = lambda a: np.ascontiguousarray(a[:, :, sl].transpose(2, 1, 0))  # -> [y][z][x]
            b = tr(blocks)
            s = {'Y': T(1, sy), 'Blocks': T(7, bytearray((b & 255).astype(np.uint8).tobytes())),
                 'Data': T(7, pack(tr(data))), 'SkyLight': T(7, pack(tr(sky))), 'BlockLight': T(7, pack(tr(blk)))}
            if (b > 255).any():
                s['Add'] = T(7, pack((b >> 8) & 15))
            sections.append(s)
        solid = blocks != 0  # top non-air block + 1, per column, index z << 4 | x
        top = np.where(solid.any(axis=2), 128 - np.argmax(solid[:, :, ::-1], axis=2), 0)  # [x][z]
        hm = [int(v) for v in top.T.reshape(-1)]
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
    ap.add_argument('--ic2cfg', help="the modpack's config/IC2.cfg, for IC2's block and item numbers")
    a = ap.parse_args()
    rep = Converter(a.template, a.usercache, a.ic2cfg).convert(a.src, a.dst, a.name)
    print_report(rep)


def print_report(rep):
    plain = sorted((k, v) for k, v in rep.items() if isinstance(k, str))
    for k, v in plain:
        print('%-60s %d' % (k, v))
    for what in ('block', 'item', 'tile entity', 'entity'):
        for kind in ('mapped', 'dropped'):
            rows = sorted(((k[2], v) for k, v in rep.items() if isinstance(k, tuple) and k[0] == what and k[1] == kind),
                          key=lambda r: -r[1])
            if rows:
                print()
                print('%s %s:' % (what, kind))
                for name, n in rows:
                    print('  %-70s %s' % (name, n if n else ''))


if __name__ == '__main__':
    main()
