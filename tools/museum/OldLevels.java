import java.io.*;
import java.lang.reflect.*;

/**
 * Classic 0.30 (survival, c0.30-s-1858) and Indev 20100223 levels through the games' own code (no window, no game
 * running). Run with the game jar on the class path (JDK 11+ runs a single source file):
 *
 *   java -cp <jar> OldLevels.java tiles classic|indev                 block ids the version has
 *   java -cp <indev jar> OldLevels.java genindev <level out> <raw out> Indev's own generator (normal, 256 x 256)
 *   java -cp <jar> OldLevels.java dump classic|indev <level> <raw out>
 *   java -cp <jar> OldLevels.java stamp classic|indev <level in> <patch> <level out> <name>
 *   java -cp <jar> OldLevels.java load classic|indev <level>           loads it the way the game does, prints a summary
 *
 * raw:   int xSize, ySize, zSize, spawnX, spawnY, spawnZ, then the blocks, index (y * zSize + z) * xSize + x
 * patch: int count, spawnX, spawnY, spawnZ, then count x (int x, y, z, id)
 * Classic's generator draws its progress with OpenGL, so a Classic level comes from the game itself
 * (Classic PT's test "export" mode); its loader and writer work offline.
 */
public class OldLevels {
    static final String CLASSIC_TILE = "com.mojang.minecraft.level.tile.a", INDEV_TILE = "net.minecraft.a.a.b.x";

    public static void main(String[] a) throws Exception {
        switch (a[0]) {
            case "tiles": tiles(a[1]); break;
            case "genindev": { Object l = genIndev(); write("indev", l, new File(a[1])); dump("indev", l, new File(a[2])); break; }
            case "dump": dump(a[1], load(a[1], new File(a[2])), new File(a[3])); break;
            case "stamp": stamp(a[1], new File(a[2]), new File(a[3]), new File(a[4]), a[5]); break;
            case "load": report(a[1], load(a[1], new File(a[2]))); break;
            default: throw new IllegalArgumentException(a[0]);
        }
    }

    static void tiles(String v) throws Exception {
        Class<?> c = Class.forName(v.equals("classic") ? CLASSIC_TILE : INDEV_TILE);
        Object[] t = (Object[]) c.getField(v.equals("classic") ? "b" : "c").get(null);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < t.length; i++) if (t[i] != null) s.append(s.length() == 0 ? "" : " ").append(i);
        System.out.println(s);
    }

    /** Indev's generator: net.minecraft.a.a.c.a(progress).a(author, x size, z size, height). */
    static Object genIndev() throws Exception {
        Class<?> pc = Class.forName("a.b");
        Object progress = Proxy.newProxyInstance(pc.getClassLoader(), new Class<?>[]{pc}, (p, m, args) -> null);
        Class<?> gen = Class.forName("net.minecraft.a.a.c.a");
        Object g = gen.getConstructor(pc).newInstance(progress);
        // author, then the level's size: 256 x 256, 64 high (the menu's Normal, Square)
        return gen.getMethod("a", String.class, int.class, int.class, int.class).invoke(g, "Museum", 256, 256, 64);
    }

    static Field f(Object o, String name) throws Exception {
        for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass())
            try { Field x = k.getDeclaredField(name); x.setAccessible(true); return x; } catch (NoSuchFieldException ignored) {}
        throw new NoSuchFieldException(name);
    }

    // names of the fields: x size, y size, z size, blocks, spawn x/y/z
    static String[] names(String v) {
        return v.equals("classic") ? new String[]{"width", "depth", "height", "blocks", "xSpawn", "ySpawn", "zSpawn"}
                : new String[]{"a", "c", "b", "d", "i", "j", "k"};
    }

    static Object load(String v, File file) throws Exception {
        Object level;
        if (v.equals("classic")) {
            Class<?> io = Class.forName("com.mojang.minecraft.level.a");
            Object loader = io.getConstructor(Class.forName("com.mojang.minecraft.i")).newInstance((Object) null);
            level = io.getMethod("a", InputStream.class).invoke(loader, new FileInputStream(file));
        } else {
            Class<?> io = Class.forName("net.minecraft.client.f");
            Object loader = io.getConstructors()[0].newInstance(null, null);
            level = io.getSuperclass().getMethod("a", InputStream.class).invoke(loader, new FileInputStream(file));
        }
        if (level == null) throw new IllegalStateException("the game could not read " + file);
        return level;
    }

    static void write(String v, Object level, File out) throws Exception {
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(out))) {
            if (v.equals("classic")) {
                Class<?> lc = level.getClass();
                Object bm = f(level, "blockMap").get(level);
                Class.forName("com.mojang.minecraft.level.a").getMethod("a", lc, OutputStream.class).invoke(null, level, o);
            } else {
                Class<?> io = Class.forName("net.minecraft.client.f");
                Object writer = io.getConstructors()[0].newInstance(null, null);
                io.getSuperclass().getMethod("a", level.getClass(), OutputStream.class).invoke(writer, level, o);
            }
        }
        load(v, out); // the game must read back what it wrote
    }

    static void dump(String v, Object level, File out) throws Exception {
        String[] n = names(v);
        byte[] b = (byte[]) f(level, n[3]).get(level);
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(out)))) {
            o.writeInt(f(level, n[0]).getInt(level)); o.writeInt(f(level, n[1]).getInt(level)); o.writeInt(f(level, n[2]).getInt(level));
            o.writeInt(f(level, n[4]).getInt(level)); o.writeInt(f(level, n[5]).getInt(level)); o.writeInt(f(level, n[6]).getInt(level));
            o.write(b);
        }
        System.out.println("dumped " + out);
    }

    static void stamp(String v, File in, File patch, File out, String name) throws Exception {
        Object level = load(v, in);
        String[] n = names(v);
        byte[] b = (byte[]) f(level, n[3]).get(level);
        int sx = f(level, n[0]).getInt(level), sz = f(level, n[2]).getInt(level);
        try (DataInputStream p = new DataInputStream(new BufferedInputStream(new FileInputStream(patch)))) {
            int count = p.readInt();
            int spx = p.readInt(), spy = p.readInt(), spz = p.readInt();
            for (int i = 0; i < count; i++) {
                int x = p.readInt(), y = p.readInt(), z = p.readInt(), id = p.readInt();
                b[(y * sz + z) * sx + x] = (byte) id;
            }
            f(level, n[4]).setInt(level, spx); f(level, n[5]).setInt(level, spy); f(level, n[6]).setInt(level, spz);
            System.out.println("stamped " + count + " blocks, spawn " + spx + " " + spy + " " + spz);
        }
        f(level, v.equals("classic") ? "name" : "f").set(level, name);
        write(v, level, out);
        report(v, load(v, out));
    }

    static void report(String v, Object level) throws Exception {
        String[] n = names(v);
        byte[] b = (byte[]) f(level, n[3]).get(level);
        int[] c = new int[256];
        for (byte e : b) c[e & 255]++;
        StringBuilder s = new StringBuilder();
        for (int i = 1; i < 256; i++) if (c[i] > 0) s.append(' ').append(i).append(':').append(c[i]);
        System.out.println("LOADED " + v + " " + f(level, n[0]).getInt(level) + "x" + f(level, n[1]).getInt(level) + "x" + f(level, n[2]).getInt(level)
                + " spawn " + f(level, n[4]).getInt(level) + "," + f(level, n[5]).getInt(level) + "," + f(level, n[6]).getInt(level) + "\nblocks" + s);
    }
}
