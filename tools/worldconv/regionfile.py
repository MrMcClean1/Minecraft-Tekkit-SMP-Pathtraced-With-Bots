# Region files (McRegion .mcr and Anvil .mca share the container) and Alpha's one-file-per-chunk saves.
# Values are nbt2's typed form: (type, value), compounds are dicts of name -> (type, value).
import os, struct, zlib, gzip, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'worldscan'))
import nbt2


def read_region(path):
    """{(local x, local z): (root name, root)} for every chunk in the file."""
    f = open(path, 'rb').read()
    out = {}
    for i in range(1024):
        off = int.from_bytes(f[i * 4:i * 4 + 3], 'big')
        if not off or len(f) < off * 4096 + 5:
            continue
        o = off * 4096
        ln, ct = struct.unpack_from('>ib', f, o)
        d = f[o + 5:o + 4 + ln]
        d = zlib.decompress(d) if ct == 2 else gzip.decompress(d)
        out[(i & 31, i >> 5)] = nbt2.load(d)
    return out


def write_region(path, chunks):
    """chunks: {(local x, local z): (root name, root)}. Writes a fresh region file."""
    out = bytearray(8192)
    sector = 2
    for (x, z), (name, root) in sorted(chunks.items(), key=lambda kv: kv[0][1] * 32 + kv[0][0]):
        raw = zlib.compress(nbt2.dump(name, root))
        blob = struct.pack('>ib', len(raw) + 1, 2) + raw
        ns = (len(blob) + 4095) // 4096
        i = x + z * 32
        out[i * 4:i * 4 + 3] = sector.to_bytes(3, 'big')
        out[i * 4 + 3] = ns
        out[4096 + i * 4:4096 + i * 4 + 4] = struct.pack('>i', 0)
        out += blob + bytes(ns * 4096 - len(blob))
        sector += ns
    os.makedirs(os.path.dirname(path) or '.', exist_ok=True)
    open(path, 'wb').write(out)


def b36(n):
    s, d = '', '0123456789abcdefghijklmnopqrstuvwxyz'
    neg = n < 0
    n = abs(n)
    while True:
        s = d[n % 36] + s
        n //= 36
        if n == 0:
            break
    return ('-' if neg else '') + s


def alpha_chunk_path(world, cx, cz):
    """Alpha's layout: <world>/<b36(cx mod 64)>/<b36(cz mod 64)>/c.<b36 cx>.<b36 cz>.dat (gzip NBT)."""
    return os.path.join(world, b36(cx % 64), b36(cz % 64), 'c.%s.%s.dat' % (b36(cx), b36(cz)))


def read_gzip_nbt(path):
    return nbt2.load(gzip.decompress(open(path, 'rb').read()))


def write_gzip_nbt(path, name, root):
    os.makedirs(os.path.dirname(path) or '.', exist_ok=True)
    open(path, 'wb').write(gzip.compress(nbt2.dump(name, root)))


def old_chunks(world, folder=None):
    """Every chunk of an Alpha (c.*.dat) or Beta (region/*.mcr) save, as (cx, cz, name, root)."""
    base = os.path.join(world, folder) if folder else world
    reg = os.path.join(base, 'region')
    if os.path.isdir(reg) and any(n.endswith('.mcr') for n in os.listdir(reg)):
        for n in os.listdir(reg):
            if not n.endswith('.mcr'):
                continue
            _, rx, rz, _ = n.split('.')
            for (x, z), (name, root) in read_region(os.path.join(reg, n)).items():
                yield int(rx) * 32 + x, int(rz) * 32 + z, name, root
        return
    for d, _, files in os.walk(base):
        if os.path.relpath(d, base).split(os.sep)[0].startswith('DIM'):
            continue  # other dimensions are read on their own
        for n in files:
            if n.startswith('c.') and n.endswith('.dat'):
                name, root = read_gzip_nbt(os.path.join(d, n))
                L = root[1]['Level'][1]
                yield L['xPos'][1], L['zPos'][1], name, root
