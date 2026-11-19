import java.io.*;
import java.lang.reflect.*;
import java.util.zip.GZIPInputStream;

/**
 * Classic 0.24 and Indev 0.31 levels through the games' own code (no window, no game running).
 * Run with the game jar on the class path (JDK 11+ runs a single source file):
 *
 *   java -cp <c0.24_st_03 jar> OldLevels.java tiles classic           block ids the version has
 *   java -cp <in-20100202-2330 jar> OldLevels.java tiles indev
 *   java -cp <c0.24 jar> OldLevels.java writeclassic <raw> <level.dat> <name>
 *        raw: int width (x), int depth (y), int height (z), then the blocks, index (y * height + z) * width + x
 *   java -cp <jar> OldLevels.java load classic|indev <level file>    loads it the way the game does, prints a summary
 */
public class OldLevels {
    static final String CLASSIC_TILE = "com.mojang.minecraft.level.tile.a", INDEV_TILE = "net.minecraft.a.a.a.r";

    public static void main(String[] a) throws Exception {
        switch (a[0]) {
            case "tiles": tiles(a[1]); break;
            case "writeclassic": writeClassic(new File(a[1]), new File(a[2]), a[3]); break;
            case "load": load(a[1], new File(a[2])); break;
            default: throw new IllegalArgumentException(a[0]);
        }
    }

    static void tiles(String v) throws Exception {
        Object[] t = (Object[]) Class.forName(v.equals("classic") ? CLASSIC_TILE : INDEV_TILE).getField("c").get(null);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < t.length; i++) if (t[i] != null) s.append(s.length() == 0 ? "" : " ").append(i);
        System.out.println(s);
    }

    static void writeClassic(File raw, File out, String name) throws Exception {
        DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(raw)));
        int w = in.readInt(), d = in.readInt(), h = in.readInt();
        byte[] blocks = new byte[w * d * h];
        in.readFully(blocks);
        in.close();
        Class<?> lc = Class.forName("com.mojang.minecraft.level.Level");
        Object level = lc.getConstructor().newInstance();
        lc.getMethod("setData", int.class, int.class, int.class, byte[].class).invoke(level, w, d, h, blocks);
        lc.getField("name").set(level, name);
        lc.getField("creator").set(level, "Museum");
        lc.getField("createTime").setLong(level, System.currentTimeMillis());
        lc.getField("waterLevel").setInt(level, d / 2);
        lc.getField("skyColor").setInt(level, 0x99CCFF);
        lc.getField("fogColor").setInt(level, 0xFFFFFF);
        lc.getField("cloudColor").setInt(level, 0xFFFFFF);
        // spawn: the museum's front door (the Python side puts a marker row of air there); face north
        lc.getMethod("setSpawnPos", int.class, int.class, int.class, float.class)
                .invoke(level, w / 2, d / 2 + 2, h - 8, 180f);
        lc.getField("blockMap").set(level, null); // entity map: not serializable, rebuilt by initTransient() on load
        Class<?> io = Class.forName("com.mojang.minecraft.level.a");
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(out))) {
            io.getMethod("a", lc, OutputStream.class).invoke(null, level, o); // prints and swallows its own errors
        }
        load("classic", out); // so check it reads back
        System.out.println("wrote " + out + " " + w + "x" + d + "x" + h);
    }

    static void load(String v, File f) throws Exception {
        Object level;
        if (v.equals("classic")) {
            Class<?> io = Class.forName("com.mojang.minecraft.level.a");
            Object loader = io.getConstructor(Class.forName("com.mojang.minecraft.h")).newInstance((Object) null);
            level = io.getMethod("a", InputStream.class).invoke(loader, new FileInputStream(f));
            if (level == null) throw new IllegalStateException("the game could not read it");
            Class<?> lc = level.getClass();
            byte[] b = (byte[]) lc.getField("blocks").get(level);
            report("classic", lc.getField("width").getInt(level), lc.getField("depth").getInt(level), lc.getField("height").getInt(level), b,
                    "name=" + lc.getField("name").get(level) + " spawn=" + lc.getField("xSpawn").get(level) + "," + lc.getField("ySpawn").get(level) + "," + lc.getField("zSpawn").get(level));
        } else {
            Class<?> io = Class.forName("net.minecraft.client.f");
            Constructor<?> c = io.getConstructors()[0];
            Object loader = c.newInstance(null, null);
            Method m = io.getSuperclass().getMethod("a", InputStream.class);
            level = m.invoke(loader, new FileInputStream(f));
            if (level == null) throw new IllegalStateException("the game could not read it");
            Class<?> lc = level.getClass();
            byte[] b = (byte[]) lc.getField("d").get(level);
            report("indev", lc.getField("a").getInt(level), lc.getField("c").getInt(level), lc.getField("b").getInt(level), b,
                    "name=" + lc.getField("f").get(level) + " spawn=" + lc.getField("i").get(level) + "," + lc.getField("j").get(level) + "," + lc.getField("k").get(level));
        }
    }

    static void report(String v, int x, int y, int z, byte[] b, String extra) {
        int[] n = new int[256];
        for (byte e : b) n[e & 255]++;
        StringBuilder s = new StringBuilder();
        for (int i = 1; i < 256; i++) if (n[i] > 0) s.append(' ').append(i).append(':').append(n[i]);
        System.out.println("LOADED " + v + " " + x + "x" + y + "x" + z + " " + extra + "\nblocks" + s);
    }
}
