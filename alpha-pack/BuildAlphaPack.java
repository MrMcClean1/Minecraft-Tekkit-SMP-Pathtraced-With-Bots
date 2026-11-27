import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/**
 * Builds the optional "Alpha 1.1.2_01" resource pack for Minecraft 1.12.2 (Tekkit SMP 2025) from Mojang's own Alpha
 * 1.1.2_01 and 1.12.2 client jars (downloaded from Mojang's launcher servers and checked against their SHA-1; nothing of
 * Mojang's is stored in this repo).
 *
 * What it changes: every block and item that existed in Alpha 1.1.2_01, the mobs, armour, chests, signs, minecarts,
 * arrows, paintings, font, hotbar, buttons, hearts, crafting/furnace/chest screens, particles, sun, moon, clouds, and one
 * flat grass and leaf colour for every biome (Alpha had no biome colours). Blocks, items and mobs added after Alpha, and
 * every modded block, keep their own textures. Water, lava and fire stay 1.12.2's (Alpha drew them in code).
 *
 * Run: java BuildAlphaPack.java [output.zip]   (default: "Alpha 1.1.2_01.zip" in the current folder). Needs Java 11+.
 * Then put the zip in the pack's resourcepacks folder and turn it on under Options, Resource Packs.
 */
public class BuildAlphaPack {
    static final String ALPHA = "daa4b9f192d2c260837d3b98c39432324da28e86", MC112 = "0f275bc1547d01fa5f56ba34bdc87d981ee12daf";
    static final String T = "assets/minecraft/textures/";
    /** 1.12.2's default leather colour (ItemArmor), which it multiplies the grey leather textures by. */
    static final int LEATHER = 0xA06540;

    /** terrain.png tile (16 per row) to 1.12.2 block texture. */
    static final Object[] BLOCKS = {
        1, "stone", 1, "furnace_top", 2, "dirt", 3, "grass_side", 4, "planks_oak", 5, "stone_slab_side", 6, "stone_slab_top", 7, "brick",
        8, "tnt_side", 9, "tnt_top", 10, "tnt_bottom", 11, "web", 12, "flower_rose", 13, "flower_dandelion", 15, "sapling_oak",
        16, "cobblestone", 17, "bedrock", 18, "sand", 19, "gravel", 20, "log_oak", 21, "log_oak_top", 22, "iron_block",
        23, "gold_block", 24, "diamond_block", 28, "mushroom_red", 29, "mushroom_brown", 32, "gold_ore", 33, "iron_ore", 34, "coal_ore", 35, "bookshelf",
        36, "cobblestone_mossy", 37, "obsidian", 43, "crafting_table_top", 44, "furnace_front_off", 45, "furnace_side",
        48, "sponge", 49, "glass", 50, "diamond_ore", 51, "redstone_ore", 59, "crafting_table_side", 60, "crafting_table_front",
        61, "furnace_front_on", 64, "wool_colored_white", 65, "mob_spawner", 66, "snow", 67, "ice", 68, "grass_side_snowed",
        69, "cactus_top", 70, "cactus_side", 71, "cactus_bottom", 72, "clay", 74, "jukebox_side", 75, "jukebox_top",
        80, "torch_on", 81, "door_wood_upper", 82, "door_iron_upper", 83, "ladder", 86, "farmland_wet", 87, "farmland_dry",
        96, "lever", 97, "door_wood_lower", 98, "door_iron_lower", 99, "redstone_torch_on", 112, "rail_normal_turned",
        115, "redstone_torch_off", 128, "rail_normal",
    };

    /** gui/items.png tile to 1.12.2 item texture. Leather armour (0, 16, 32, 48) is handled apart, it is tinted. */
    static final Object[] ITEMS = {
        1, "chainmail_helmet", 2, "iron_helmet", 3, "diamond_helmet", 4, "gold_helmet", 5, "flint_and_steel", 6, "flint",
        7, "coal", 8, "string", 9, "seeds_wheat", 10, "apple", 11, "apple_golden", 12, "egg", 14, "snowball",
        17, "chainmail_chestplate", 18, "iron_chestplate", 19, "diamond_chestplate", 20, "gold_chestplate", 21, "bow_standby",
        22, "brick", 23, "iron_ingot", 24, "feather", 25, "wheat", 26, "painting", 27, "reeds", 30, "slimeball",
        33, "chainmail_leggings", 34, "iron_leggings", 35, "diamond_leggings", 36, "gold_leggings", 37, "arrow",
        39, "gold_ingot", 40, "gunpowder", 41, "bread", 42, "sign", 43, "door_wood", 44, "door_iron",
        49, "chainmail_boots", 50, "iron_boots", 51, "diamond_boots", 52, "gold_boots", 53, "stick", 55, "diamond",
        56, "redstone_dust", 57, "clay_ball", 58, "paper", 59, "book_normal",
        64, "wood_sword", 65, "stone_sword", 66, "iron_sword", 67, "diamond_sword", 68, "gold_sword", 69, "fishing_rod_uncast",
        71, "bowl", 72, "mushroom_stew", 74, "bucket_empty", 75, "bucket_water", 76, "bucket_lava", 77, "bucket_milk",
        80, "wood_shovel", 81, "stone_shovel", 82, "iron_shovel", 83, "diamond_shovel", 84, "gold_shovel",
        87, "porkchop_raw", 88, "porkchop_cooked",
        96, "wood_pickaxe", 97, "stone_pickaxe", 98, "iron_pickaxe", 99, "diamond_pickaxe", 100, "gold_pickaxe",
        103, "leather", 104, "saddle",
        112, "wood_axe", 113, "stone_axe", 114, "iron_axe", 115, "diamond_axe", 116, "gold_axe",
        128, "wood_hoe", 129, "stone_hoe", 130, "iron_hoe", 131, "diamond_hoe", 132, "gold_hoe",
        135, "minecart_normal", 136, "oak_boat", 151, "minecart_chest", 167, "minecart_furnace", 240, "record_13", 241, "record_cat",
    };

    /** Whole files that kept their layout from Alpha to 1.12.2. */
    static final String[] SAME = {
        "mob/zombie.png", "entity/zombie/zombie.png", "mob/pig.png", "entity/pig/pig.png", "mob/saddle.png", "entity/pig/pig_saddle.png",
        "mob/cow.png", "entity/cow/cow.png", "mob/sheep.png", "entity/sheep/sheep.png", "mob/sheep_fur.png", "entity/sheep/sheep_fur.png",
        "mob/chicken.png", "entity/chicken.png", "mob/creeper.png", "entity/creeper/creeper.png", "mob/skeleton.png", "entity/skeleton/skeleton.png",
        "mob/slime.png", "entity/slime/slime.png", "mob/spider.png", "entity/spider/spider.png", "mob/spider_eyes.png", "entity/spider_eyes.png",
        "item/arrows.png", "entity/projectiles/arrow.png", "item/cart.png", "entity/minecart.png", "item/sign.png", "entity/sign.png",
        "armor/chain_1.png", "models/armor/chainmail_layer_1.png", "armor/chain_2.png", "models/armor/chainmail_layer_2.png",
        "armor/iron_1.png", "models/armor/iron_layer_1.png", "armor/iron_2.png", "models/armor/iron_layer_2.png",
        "armor/diamond_1.png", "models/armor/diamond_layer_1.png", "armor/diamond_2.png", "models/armor/diamond_layer_2.png",
        "armor/gold_1.png", "models/armor/gold_layer_1.png", "armor/gold_2.png", "models/armor/gold_layer_2.png",
        "terrain/sun.png", "environment/sun.png", "clouds.png", "environment/clouds.png", "rain.png", "environment/rain.png",
        "snow.png", "environment/snow.png", "default.png", "font/ascii.png", "art/kz.png", "painting/paintings_kristoffer_zetterstrand.png",
        "misc/vignette.png", "misc/vignette.png", "shadow.png", "misc/shadow.png", "water.png", "misc/underwater.png",
        "dirt.png", "gui/options_background.png", "gui/crafting.png", "gui/container/crafting_table.png",
        "gui/furnace.png", "gui/container/furnace.png", "gui/container.png", "gui/container/generic_54.png",
    };

    static ZipFile mc;
    static final Set<String> missing = new TreeSet<>();

    public static void main(String[] a) throws Exception {
        Path out = Paths.get(a.length > 0 ? a[0] : "Alpha 1.1.2_01.zip");
        int n = 0;
        try (ZipFile alpha = jar(ALPHA); ZipFile m = jar(MC112); ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(out))) {
            mc = m;
            BufferedImage at = png(alpha, "terrain.png"), it = png(alpha, "gui/items.png");
            int grass = brightest(tile(at, 0)), leaves = brightest(tile(at, 52));

            for (int i = 0; i < BLOCKS.length; i += 2) n += put(z, T + "blocks/" + BLOCKS[i + 1] + ".png", tile(at, (Integer) BLOCKS[i]));
            // Alpha's grass, leaves and reeds are already green; 1.12.2 multiplies them by the biome colour. One flat colour
            // for every biome (the brightest of Alpha's own tile), and the tiles divided by it, so they come out as Alpha drew them.
            n += put(z, T + "blocks/grass_top.png", untint(tile(at, 0), grass));
            n += put(z, T + "blocks/leaves_oak.png", untint(tile(at, 52), leaves));
            n += put(z, T + "blocks/reeds.png", untint(tile(at, 73), grass));
            n += put(z, T + "blocks/grass_side_overlay.png", new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
            n += put(z, T + "colormap/grass.png", flat(grass));
            n += put(z, T + "colormap/foliage.png", flat(leaves));
            for (int s = 0; s < 8; s++) n += put(z, T + "blocks/wheat_stage_" + s + ".png", tile(at, 88 + s));
            for (int s = 0; s < 10; s++) n += put(z, T + "blocks/destroy_stage_" + s + ".png", tile(at, 240 + s));

            for (int i = 0; i < ITEMS.length; i += 2) n += put(z, T + "items/" + ITEMS[i + 1] + ".png", tile(it, (Integer) ITEMS[i]));
            String[] leather = {"helmet", "chestplate", "leggings", "boots"};
            for (int k = 0; k < 4; k++) {
                n += put(z, T + "items/leather_" + leather[k] + ".png", untint(tile(it, k * 16), LEATHER));
                n += put(z, T + "items/leather_" + leather[k] + "_overlay.png", new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
            }
            for (int l = 1; l <= 2; l++) {
                n += put(z, T + "models/armor/leather_layer_" + l + ".png", untint(png(alpha, "armor/cloth_" + l + ".png"), LEATHER));
                n += put(z, T + "models/armor/leather_layer_" + l + "_overlay.png", new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB));
            }

            for (int i = 0; i < SAME.length; i += 2) n += put(z, T + SAME[i + 1], fit(png(alpha, SAME[i]), T + SAME[i + 1]));
            n += put(z, T + "entity/steve.png", skin(png(alpha, "char.png")));

            // One moon in Alpha: the same moon in all eight phases.
            BufferedImage moon = new BufferedImage(128, 64, BufferedImage.TYPE_INT_ARGB), am = png(alpha, "terrain/moon.png");
            for (int p = 0; p < 8; p++) moon.getGraphics().drawImage(am, p % 4 * 32, p / 4 * 32, null);
            n += put(z, T + "environment/moon_phases.png", moon);

            // Hotbar, selected slot and buttons; crosshair, hearts, armour and air bubbles. 1.12.2's other icons stay.
            BufferedImage gui = png(alpha, "gui/gui.png"), w = base("gui/widgets.png");
            for (int[] r : new int[][]{{0, 0, 182, 22}, {0, 22, 24, 24}, {0, 46, 200, 60}}) rect(gui, w, r);
            n += put(z, T + "gui/widgets.png", w);
            BufferedImage ic = png(alpha, "gui/icons.png"), i2 = base("gui/icons.png");
            for (int[] r : new int[][]{{0, 0, 88, 9}, {0, 9, 52, 9}, {0, 18, 34, 9}}) rect(ic, i2, r);
            n += put(z, T + "gui/icons.png", i2);

            // Particles: Alpha's 8x8 cells where it drew one, 1.12.2's for the rest.
            BufferedImage ap = png(alpha, "particles.png"), pp = base("particle/particles.png");
            for (int cy = 0; cy < 16; cy++) for (int cx = 0; cx < 16; cx++) if (!empty(ap, cx * 8, cy * 8, 8, 8)) rect(ap, pp, new int[]{cx * 8, cy * 8, 8, 8});
            n += put(z, T + "particle/particles.png", pp);

            n += put(z, T + "entity/chest/normal.png", chest(at, false));
            n += put(z, T + "entity/chest/normal_double.png", chest(at, true));

            BufferedImage icon = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) icon.setRGB(x, y, at.getRGB(x / 4, y / 4));
            put(z, "pack.png", icon);
            z.putNextEntry(new ZipEntry("pack.mcmeta"));
            z.write("{\"pack\":{\"pack_format\":3,\"description\":\"Alpha 1.1.2_01 blocks, items, mobs and GUI\"}}\n".getBytes("UTF-8"));
            z.closeEntry();
        }
        if (!missing.isEmpty()) System.out.println("Not in 1.12.2 (skipped): " + missing);
        System.out.println("Wrote " + n + " textures to " + out.toAbsolutePath());
    }

    /**
     * A 1.12.2 chest model texture from Alpha's chest tiles (25 top, 26 side, 27 front; double: 41/42 front, 57/58 back).
     * Box layout per face at (u, v) for a box w x h x d: top (u+d, v), bottom (u+d+w, v), then at v+d: west, front, east, back.
     * The lid is the top 5 rows of a side tile, the base its bottom 10.
     */
    static BufferedImage chest(BufferedImage at, boolean dbl) throws IOException {
        BufferedImage im = base(dbl ? "entity/chest/normal_double.png" : "entity/chest/normal.png");
        int w = dbl ? 30 : 14, d = 14;
        // Alpha's chest was a plain block with the latch drawn on its front: no knob sticking out (1.12.2's 2x4x1 box at 0,0).
        for (int y = 0; y < 5; y++) for (int x = 0; x < 6; x++) im.setRGB(x, y, 0);
        BufferedImage top = strip(at, dbl ? new int[]{25, 25} : new int[]{25}, 1, 14), side = strip(at, new int[]{26}, 0, 16),
            front = strip(at, dbl ? new int[]{41, 42} : new int[]{27}, 0, 16), back = strip(at, dbl ? new int[]{57, 58} : new int[]{26}, 0, 16);
        for (int part = 0; part < 2; part++) {
            int v = part == 0 ? 0 : 19, h = part == 0 ? 5 : 10, sy = part == 0 ? 1 : 6;
            // The lid's outside and the base's underside; the lid's underside and the base's inside stay 1.12.2's dark wood.
            if (part == 0) draw(im, top, 0, 0, w, d, d, v);
            else draw(im, top, 0, 0, w, d, d + w, v);
            draw(im, side, 0, sy, d, h, 0, v + d);
            draw(im, front, 0, sy, w, h, d, v + d);
            draw(im, side, 0, sy, d, h, d + w, v + d);
            draw(im, back, 0, sy, w, h, d + w + d, v + d);
        }
        return im;
    }

    /** Tiles side by side, cropped to their inner columns (one px border off each end) and rows y0..y0+h. */
    static BufferedImage strip(BufferedImage at, int[] tiles, int y0, int h) {
        int w = tiles.length == 1 ? 14 : 30;
        BufferedImage s = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) {
            int t = tiles.length == 1 ? tiles[0] : tiles[x < 15 ? 0 : 1], tx = tiles.length == 1 ? x + 1 : (x < 15 ? x + 1 : x - 15);
            s.setRGB(x, y, at.getRGB(t % 16 * 16 + tx, t / 16 * 16 + Math.min(15, y0 + y)));
        }
        return s;
    }

    static void draw(BufferedImage to, BufferedImage from, int sx, int sy, int w, int h, int dx, int dy) {
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) to.setRGB(dx + x, dy + y, from.getRGB(Math.min(from.getWidth() - 1, sx + x), Math.min(from.getHeight() - 1, sy + y)));
    }

    /** Alpha's 64x32 player skin to 1.12.2's 64x64 one: the left arm and leg mirrored from the right, as the game does for old skins. */
    static BufferedImage skin(BufferedImage old) {
        BufferedImage s = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = s.createGraphics();
        g.drawImage(old, 0, 0, null);
        int[][] m = {{24, 48, 20, 52, 4, 16, 8, 20}, {28, 48, 24, 52, 8, 16, 12, 20}, {20, 52, 16, 64, 8, 20, 12, 32}, {24, 52, 20, 64, 4, 20, 8, 32},
            {28, 52, 24, 64, 0, 20, 4, 32}, {32, 52, 28, 64, 12, 20, 16, 32}, {40, 48, 36, 52, 44, 16, 48, 20}, {44, 48, 40, 52, 48, 16, 52, 20},
            {36, 52, 32, 64, 48, 20, 52, 32}, {40, 52, 36, 64, 44, 20, 48, 32}, {44, 52, 40, 64, 40, 20, 44, 32}, {48, 52, 44, 64, 52, 20, 56, 32}};
        for (int[] r : m) g.drawImage(old, r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], null);
        g.dispose();
        return s;
    }

    /** An Alpha image placed on a transparent canvas the size 1.12.2 uses (zombie: 64x32 into 64x64). */
    static BufferedImage fit(BufferedImage im, String path) throws IOException {
        BufferedImage b = base(path.substring(T.length()));
        if (b == null || (b.getWidth() == im.getWidth() && b.getHeight() == im.getHeight())) return im;
        BufferedImage c = new BufferedImage(b.getWidth(), b.getHeight(), BufferedImage.TYPE_INT_ARGB);
        c.getGraphics().drawImage(im, 0, 0, null);
        return c;
    }

    static BufferedImage tile(BufferedImage sheet, int i) {
        BufferedImage t = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) t.setRGB(x, y, sheet.getRGB(i % 16 * 16 + x, i / 16 * 16 + y));
        return t;
    }

    static void rect(BufferedImage from, BufferedImage to, int[] r) {
        for (int y = r[1]; y < r[1] + r[3]; y++) for (int x = r[0]; x < r[0] + r[2]; x++) to.setRGB(x, y, from.getRGB(x, y));
    }

    static boolean empty(BufferedImage im, int x0, int y0, int w, int h) {
        for (int y = y0; y < y0 + h; y++) for (int x = x0; x < x0 + w; x++) if ((im.getRGB(x, y) >>> 24) != 0) return false;
        return true;
    }

    /** Per channel, the brightest value among the visible pixels (RGB). */
    static int brightest(BufferedImage im) {
        int r = 1, g = 1, b = 1;
        for (int y = 0; y < im.getHeight(); y++) for (int x = 0; x < im.getWidth(); x++) {
            int c = im.getRGB(x, y);
            if ((c >>> 24) < 128) continue;
            r = Math.max(r, c >> 16 & 255); g = Math.max(g, c >> 8 & 255); b = Math.max(b, c & 255);
        }
        return r << 16 | g << 8 | b;
    }

    /** Divide an image by a colour, so the game's tint by that colour gives it back. */
    static BufferedImage untint(BufferedImage im, int tint) {
        int tr = tint >> 16 & 255, tg = tint >> 8 & 255, tb = tint & 255;
        BufferedImage o = new BufferedImage(im.getWidth(), im.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < im.getHeight(); y++) for (int x = 0; x < im.getWidth(); x++) {
            int c = im.getRGB(x, y);
            int r = Math.min(255, (c >> 16 & 255) * 255 / tr), g = Math.min(255, (c >> 8 & 255) * 255 / tg), b = Math.min(255, (c & 255) * 255 / tb);
            o.setRGB(x, y, c & 0xFF000000 | r << 16 | g << 8 | b);
        }
        return o;
    }

    static BufferedImage flat(int rgb) {
        BufferedImage im = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) im.setRGB(x, y, 0xFF000000 | rgb);
        return im;
    }

    /** A 1.12.2 texture (path under textures/), as an editable ARGB copy, or null. */
    static BufferedImage base(String path) throws IOException {
        ZipEntry e = mc.getEntry(T + path);
        if (e == null) return null;
        BufferedImage im;
        try (InputStream in = mc.getInputStream(e)) { im = ImageIO.read(in); }
        BufferedImage c = new BufferedImage(im.getWidth(), im.getHeight(), BufferedImage.TYPE_INT_ARGB);
        c.getGraphics().drawImage(im, 0, 0, null);
        return c;
    }

    static BufferedImage png(ZipFile z, String name) throws IOException {
        try (InputStream in = z.getInputStream(z.getEntry(name))) {
            BufferedImage im = ImageIO.read(in), c = new BufferedImage(im.getWidth(), im.getHeight(), BufferedImage.TYPE_INT_ARGB);
            c.getGraphics().drawImage(im, 0, 0, null);
            return c;
        }
    }

    /** Writes a texture, only if 1.12.2 has one at that path (or it is a colour map); returns 1 if written. */
    static int put(ZipOutputStream z, String name, BufferedImage im) throws IOException {
        if (name.startsWith(T) && mc.getEntry(name) == null) { missing.add(name.substring(T.length())); return 0; }
        z.putNextEntry(new ZipEntry(name));
        ImageIO.write(im, "png", z);
        z.closeEntry();
        return 1;
    }

    /** A Mojang client jar by SHA-1, downloaded once into the temp folder. */
    static ZipFile jar(String sha) throws Exception {
        Path f = Paths.get(System.getProperty("java.io.tmpdir"), "betapt-" + sha + ".jar");
        if (!Files.exists(f) || !sha1(f).equals(sha)) {
            System.out.println("Downloading " + sha + " from Mojang's launcher servers...");
            try (InputStream in = URI.create("https://launcher.mojang.com/v1/objects/" + sha + "/client.jar").toURL().openStream()) { Files.copy(in, f, StandardCopyOption.REPLACE_EXISTING); }
            if (!sha1(f).equals(sha)) throw new IOException("Downloaded file doesn't match its checksum");
        }
        return new ZipFile(f.toFile());
    }

    static String sha1(Path f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        StringBuilder s = new StringBuilder();
        for (byte b : md.digest(Files.readAllBytes(f))) s.append(String.format("%02x", b));
        return s.toString();
    }
}
