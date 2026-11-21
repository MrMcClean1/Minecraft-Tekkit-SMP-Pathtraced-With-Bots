package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import com.mrmcclean.tekkitbots.plan.Want;
import com.mrmcclean.tekkitbots.travel.Dimensions;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Building portals the way players do. Nether: a 4 x 5 obsidian frame lit with flint and steel. Aether: the same
 * frame in glowstone, lit by pouring a water bucket into it. Twilight Forest: a 2 x 2 pool of water dug into grass,
 * flowers all round the rim, and a diamond thrown in.
 */
public final class Portals {
    private Portals() {}

    /** Something that builds a portal from here towards dim, or null if bots can't build that kind. */
    public static Task builder(Bot b, int here, int dim) {
        Dimensions.Kind k = dim == 0 ? Dimensions.kind(here) : Dimensions.kind(dim);
        switch (k) {
            case NETHER: return new Frame(false, dim);
            case AETHER: return new Frame(true, dim);
            case TWILIGHT: return new Pool(dim);
            default: return null; // the End (a stronghold's portal) and rockets: not built by bots
        }
    }

    /**
     * Stand in the middle of the block: the walk ends up to half a block off, and a body hanging over into the
     * next block stops a block being put there.
     */
    static void centre(Bot b, BlockPos at) {
        double dx = at.getX() + 0.5 - b.entity.posX, dz = at.getZ() + 0.5 - b.entity.posZ;
        if (Math.abs(dx) > 0.15 || Math.abs(dz) > 0.15) b.entity.connection.setPlayerLocation(at.getX() + 0.5, b.entity.posY, at.getZ() + 0.5, b.entity.rotationYaw, b.entity.rotationPitch);
    }

    static boolean isEarthItem(ItemStack s) {
        if (s.isEmpty()) return false;
        net.minecraft.block.Block bl = net.minecraft.block.Block.getBlockFromItem(s.getItem());
        return bl == Blocks.DIRT && s.getMetadata() == 0 || bl == Blocks.GRASS;
    }

    static boolean isPlant(ItemStack s) {
        if (s.isEmpty()) return false;
        net.minecraft.block.Block bl = net.minecraft.block.Block.getBlockFromItem(s.getItem());
        if (bl == Blocks.AIR) return false;
        Material m = bl.getDefaultState().getMaterial();
        return (m == Material.PLANTS || m == Material.VINE) && (bl instanceof net.minecraft.block.BlockBush);
    }

    // ------------------------------------------------------------------ Nether and Aether: a frame

    public static final class Frame extends Task {
        final boolean aether; final int target;
        BlockPos origin, stand; EnumFacing along, front; final List<Object[]> todo = new ArrayList<>();
        int lightTries, placeFails, searched, sites;
        final java.util.Set<Long> badSites = new java.util.HashSet<>();

        Frame(boolean aether, int target) { this.aether = aether; this.target = target; }

        @Override public String describe() { return "building " + (aether ? "an Aether" : "a Nether") + " portal"; }

        Want frameBlock() { return Want.of(new ItemStack(aether ? Blocks.GLOWSTONE : Blocks.OBSIDIAN)); }

        @Override protected Status run(Bot b) {
            // what it takes
            int have = b.body.count(frameBlock());
            if (origin == null && have < 10) return start(new Obtain(frameBlock(), 10));
            if (aether ? b.body.count(Want.of(Items.WATER_BUCKET)) == 0 : b.body.count(Want.of(Items.FLINT_AND_STEEL)) == 0 && b.body.count(Want.of(Items.FIRE_CHARGE)) == 0)
                return start(new Obtain(Want.of(aether ? Items.WATER_BUCKET : Items.FLINT_AND_STEEL), 1));
            if (origin == null && b.body.throwawayCount() < 4) return start(new Obtain(Want.of(new ItemStack(Blocks.COBBLESTONE)), 4));
            if (origin == null) {
                if (!site(b)) {
                    if (++searched > 4) return fail("no flat ground for a portal");
                    return start(new Explore(24));
                }
                plan();
            }
            if (!b.body.feet().equals(stand)) {
                Navigator.Status s = b.nav.moveTo(stand, 0.4, true);
                if (s == Navigator.Status.FAILED) { origin = null; return Status.RUNNING; }
                if (s != Navigator.Status.ARRIVED) return Status.RUNNING;
            }
            b.nav.stop();
            centre(b, stand);
            if (age % 4 != 0) return Status.RUNNING;
            World w = b.entity.world;
            while (!todo.isEmpty()) {
                Object[] t = todo.get(0);
                BlockPos p = (BlockPos) t[0];
                boolean frame = (Boolean) t[1];
                IBlockState s = w.getBlockState(p);
                if (frame ? s.getBlock() == (aether ? Blocks.GLOWSTONE : Blocks.OBSIDIAN) : !s.getBlock().isReplaceable(w, p)) { todo.remove(0); continue; }
                Predicate<ItemStack> mat = frame ? frameBlock() : Body::throwaway;
                if (b.body.count(mat) == 0) { origin = null; return Status.RUNNING; }
                if (b.body.place(p, mat)) { todo.remove(0); return Status.RUNNING; }
                if (DEBUG) com.mrmcclean.tekkitbots.TekkitBots.LOG.info("[{}] portal frame: couldn't place {} at {} (there: {}, holding {}, at {})", b.name, frame ? "frame" : "corner", p, s, b.entity.getHeldItemMainhand(), b.body.feet());
                if (++placeFails > 12) {
                    // this spot won't take it (something in the way, a claim...): another spot, a few times
                    if (++sites > 3) return fail("couldn't put the frame together");
                    badSites.add(origin.toLong());
                    origin = null; placeFails = 0;
                    return Status.RUNNING;
                }
                todo.remove(0);
                todo.add(t);
                return Status.RUNNING;
            }
            // light it
            BlockPos inside = origin.offset(along).up();
            if (Dimensions.portalLeadsTo(w.getBlockState(inside), b.dim()) != null) {
                b.memory.place("portal>" + target, b.dim(), inside);
                b.say("Portal's open.");
                return Status.DONE;
            }
            if (++lightTries > 6) return fail("the portal wouldn't light");
            BlockPos floor = origin.offset(along);
            if (aether) {
                b.body.hold(Want.of(Items.WATER_BUCKET));
                b.body.lookAt(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
                b.body.useHeld();
            } else {
                if (!b.body.hold(Want.of(Items.FLINT_AND_STEEL))) b.body.hold(Want.of(Items.FIRE_CHARGE));
                b.body.use(floor, EnumFacing.UP);
            }
            return Status.RUNNING;
        }

        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (st == Status.FAILED && !(s instanceof Explore)) return super.subFinished(b, s, st);
            return null;
        }

        private boolean site(Bot b) {
            World w = b.entity.world;
            BlockPos at = b.body.feet();
            for (int r = 1; r <= 8; r++)
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy = -2; dy <= 2; dy++) {
                        BlockPos o = at.add(dx, dy, dz);
                        for (EnumFacing a : new EnumFacing[]{EnumFacing.EAST, EnumFacing.SOUTH}) {
                            EnumFacing n = a.rotateY();
                            for (EnumFacing f : new EnumFacing[]{n, n.getOpposite()}) {
                                if (!badSites.contains(o.toLong()) && fits(b, w, o, a, f)) { origin = o; along = a; front = f; stand = o.offset(a).offset(f); return true; }
                            }
                        }
                    }
                }
            return false;
        }

        private boolean fits(Bot b, World w, BlockPos o, EnumFacing a, EnumFacing f) {
            for (int i = 0; i < 4; i++) {
                BlockPos col = o.offset(a, i);
                if (!Terrain.floor(w, col.down())) return false;
                for (int j = 0; j < 5; j++) {
                    BlockPos p = col.up(j);
                    IBlockState s = Terrain.state(w, p);
                    if (!s.getBlock().isReplaceable(w, p) || Terrain.liquid(s) || !Protection.canBotPlace(b, p)) return false;
                }
            }
            return Terrain.standable(w, o.offset(a).offset(f)) && Terrain.standable(w, o.offset(a, 2).offset(f));
        }

        private void plan() {
            todo.clear();
            BlockPos o = origin;
            todo.add(new Object[]{o, false});
            todo.add(new Object[]{o.offset(along, 3), false});
            todo.add(new Object[]{o.offset(along, 1), true});
            todo.add(new Object[]{o.offset(along, 2), true});
            for (int j = 1; j <= 3; j++) { todo.add(new Object[]{o.up(j), true}); todo.add(new Object[]{o.offset(along, 3).up(j), true}); }
            todo.add(new Object[]{o.up(4), false});
            todo.add(new Object[]{o.offset(along, 3).up(4), false});
            todo.add(new Object[]{o.offset(along, 1).up(4), true});
            todo.add(new Object[]{o.offset(along, 2).up(4), true});
        }
    }

    // ------------------------------------------------------------------ Twilight Forest: a pool

    public static final class Pool extends Task {
        final int target;
        BlockPos corner, stand; int step, waited, searched, tossTicks = -1;
        final List<BlockPos> water = new ArrayList<>(), rim = new ArrayList<>();
        EntityItem diamond;

        Pool(int target) { this.target = target; }

        @Override public String describe() { return "making a Twilight Forest portal"; }

        @Override protected Status run(Bot b) {
            World w = b.entity.world;
            if (diamond == null && b.body.count(Want.of(Items.DIAMOND)) == 0) return start(new Obtain(Want.of(Items.DIAMOND), 1));
            if (corner == null && b.body.count(Portals::isPlant) < 8) return start(new Obtain(Want.of(new ItemStack(Blocks.YELLOW_FLOWER)), 8 - b.body.count(Portals::isPlant) + b.body.count(Want.of(new ItemStack(Blocks.YELLOW_FLOWER)))));
            if (corner == null && b.body.count(Want.of(Items.WATER_BUCKET)) == 0) return start(new Obtain(Want.of(Items.WATER_BUCKET), 1));
            if (corner == null) {
                if (!site(b, w)) { if (++searched > 5) return fail("no grassy spot for the pool"); return start(new Explore(32)); }
            }
            if (!b.body.feet().equals(stand) && step < 4) {
                Navigator.Status s = b.nav.moveTo(stand, 0.4, false);
                if (s == Navigator.Status.FAILED) { corner = null; return Status.RUNNING; }
                if (s != Navigator.Status.ARRIVED) return Status.RUNNING;
            }
            b.nav.stop();
            if (step < 4 && b.body.feet().equals(stand)) centre(b, stand);
            switch (step) {
                case 0: // dig the pool
                    for (BlockPos p : water) {
                        IBlockState s = w.getBlockState(p);
                        if (s.getMaterial() == Material.WATER) continue;
                        if (!s.getBlock().isReplaceable(w, p)) {
                            if (!earth(w, p)) { corner = null; step = 0; if (++searched > 5) return fail("no grassy spot for the pool"); return Status.RUNNING; } // the ground changed: somewhere else
                            return start(new Basic.Mine(p));
                        }
                    }
                    step = 1; return Status.RUNNING;
                case 1: { // water into two opposite corners: the other two fill themselves
                    { int f = mendRim(b, w); if (f > 0) return Status.RUNNING; if (f < 0) { corner = null; step = 0; waited = 0; return ++searched > 5 ? fail("couldn't mend the rim of the pool") : Status.RUNNING; } }
                    if (allSource(w)) { step = 2; waited = 0; return Status.RUNNING; } // the planting gets its own count
                    if (age % 10 != 0) return Status.RUNNING;
                    BlockPos p = null;
                    for (BlockPos q : new BlockPos[]{water.get(0), water.get(3), water.get(1), water.get(2)}) if (!isSource(w.getBlockState(q))) { p = q; break; }
                    if (b.body.count(Want.of(Items.WATER_BUCKET)) == 0) {
                        // fill it again from the pool itself
                        BlockPos src = null;
                        for (BlockPos q : water) if (isSource(w.getBlockState(q))) src = q;
                        if (src == null) return start(new Obtain(Want.of(Items.WATER_BUCKET), 1));
                        b.body.scoopWater(src);
                        return Status.RUNNING;
                    }
                    boolean ok = b.body.pourWater(p);
                    if (DEBUG) com.mrmcclean.tekkitbots.TekkitBots.LOG.info("[{}] pool: water at {} -> {} (now {})", b.name, p, ok, w.getBlockState(p));
                    if (++waited > 40) { // the water won't stay here (a gap it drains into, flowing ground): another spot, a few times
                        if (++searched > 5) return fail("couldn't fill the pool");
                        corner = null; step = 0; waited = 0; return Status.RUNNING;
                    }
                    return Status.RUNNING;
                }
                case 2: // a plant on every rim block
                    for (BlockPos r : rim) {
                        IBlockState top = w.getBlockState(r.up());
                        Material m = top.getMaterial();
                        if (m == Material.PLANTS || m == Material.VINE || m == Material.LEAVES) continue;
                        IBlockState under = w.getBlockState(r);
                        { int f = mendRim(b, w); if (f > 0) return Status.RUNNING; if (f == 0) under = w.getBlockState(r); }
                        if (!under.getBlock().canSustainPlant(under, w, r, EnumFacing.UP, (net.minecraftforge.common.IPlantable) Blocks.YELLOW_FLOWER) || !top.getBlock().isReplaceable(w, r.up())) {
                            // this rim can't take a flower and couldn't be mended: somewhere else
                            com.mrmcclean.tekkitbots.TekkitBots.LOG.info("[{}] pool: no flower on the rim at {} ({} under, {} on top): another spot", b.name, r, under, top);
                            corner = null; step = 0; waited = 0;
                            return ++searched > 5 ? fail("couldn't plant round the pool") : Status.RUNNING;
                        }
                        if (!b.body.place(r.up(), Portals::isPlant)) {
                            if (b.body.count(Portals::isPlant) == 0) return fail("ran out of flowers");
                            if (++waited > 120) {
                                com.mrmcclean.tekkitbots.TekkitBots.LOG.info("[{}] pool: placing a flower at {} keeps failing ({} under, {} on top, holding {})", b.name, r.up(), under, top, b.entity.getHeldItemMainhand());
                                return fail("couldn't plant round the pool");
                            }
                        }
                        return Status.RUNNING;
                    }
                    step = 3; return Status.RUNNING;
                case 3: { // the diamond in, then stand back from the lightning
                    ItemStack d = b.body.takeStacks(Want.of(Items.DIAMOND), 1).get(0);
                    BlockPos p = water.get(0);
                    diamond = new EntityItem(w, p.getX() + 1.0, p.getY() + 0.9, p.getZ() + 1.0, d);
                    diamond.setPickupDelay(100);
                    w.spawnEntity(diamond);
                    tossTicks = age;
                    step = 4;
                    return start(new Basic.GoTo(stand.offset(EnumFacing.getFacingFromVector((float) (stand.getX() - p.getX()), 0, (float) (stand.getZ() - p.getZ())), 7), 2, false, 200)); // lightning strikes the pool: well back
                }
                default: {
                    for (BlockPos p : water) if (Dimensions.portalLeadsTo(w.getBlockState(p), b.dim()) != null) {
                        b.memory.place("portal>" + target, b.dim(), p);
                        b.say("The pool lit up!");
                        return Status.DONE;
                    }
                    if (age - tossTicks > 20 * 15) {
                        // didn't take: get the diamond back
                        return fail("the pool didn't turn into a portal");
                    }
                    return Status.RUNNING;
                }
            }
        }

        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (st == Status.FAILED && s instanceof Basic.Mine) { corner = null; step = 0; return ++searched > 5 ? fail("couldn't dig the pool") : null; }
            if (st == Status.FAILED && !(s instanceof Explore) && !(s instanceof Basic.GoTo)) return super.subFinished(b, s, st);
            return null;
        }

        /**
         * Every rim block solid earth again: one dug out while the pool was dug, or flowing water spilled into, gets a
         * dirt block put back (a flower needs earth under it, and the pool would leak). 1: placing one now (or the water
         * there is settling), 0: the rim is whole, -1: no dirt to put back.
         */
        private int mendRim(Bot b, World w) {
            for (BlockPos r : rim) {
                if (earth(w, r)) continue;
                IBlockState s = w.getBlockState(r);
                if (!s.getBlock().isReplaceable(w, r) && !Terrain.liquid(s)) continue; // something solid there: leave it (the flower check decides)
                if (b.body.count(Portals::isEarthItem) == 0) return -1;
                com.mrmcclean.tekkitbots.TekkitBots.LOG.info("[{}] pool: mending the rim at {} ({})", b.name, r, s);
                if (!b.body.place(r, Portals::isEarthItem) && ++waited > 60) return -1;
                return 1;
            }
            return 0;
        }

        private boolean allSource(World w) { for (BlockPos p : water) if (!isSource(w.getBlockState(p))) return false; return true; }

        private static boolean isSource(IBlockState s) { return s.getBlock() == Blocks.WATER || s.getBlock() == Blocks.FLOWING_WATER ? s.getValue(BlockLiquid.LEVEL) == 0 : false; }

        private static boolean earth(World w, BlockPos p) {
            IBlockState s = Terrain.state(w, p);
            Material m = s.getMaterial();
            return s.isFullCube() && (m == Material.GRASS || m == Material.GROUND);
        }

        /** A 4 x 4 of grass or dirt, flat, with open air above the rim and solid ground under the pool. */
        private boolean site(Bot b, World w) {
            BlockPos at = b.body.feet();
            for (int r = 2; r <= 10; r++)
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int x = at.getX() + dx, z = at.getZ() + dz;
                    int y = b.surfaceY(x, z) - 1; // the grass layer
                    BlockPos c = new BlockPos(x, y, z);
                    if (fits(b, w, c)) {
                        corner = c;
                        water.clear(); rim.clear();
                        water.add(c.add(1, 0, 1)); water.add(c.add(2, 0, 1)); water.add(c.add(1, 0, 2)); water.add(c.add(2, 0, 2));
                        rim.add(c.add(0, 0, 1)); rim.add(c.add(0, 0, 2)); rim.add(c.add(3, 0, 1)); rim.add(c.add(3, 0, 2));
                        rim.add(c.add(1, 0, 0)); rim.add(c.add(2, 0, 0)); rim.add(c.add(1, 0, 3)); rim.add(c.add(2, 0, 3));
                        stand = c.add(-1, 1, 1);
                        if (!Terrain.standable(w, stand)) stand = c.add(4, 1, 2);
                        return true;
                    }
                }
            return false;
        }

        private boolean fits(Bot b, World w, BlockPos c) {
            for (int dx = 0; dx < 4; dx++) for (int dz = 0; dz < 4; dz++) {
                boolean corner = (dx == 0 || dx == 3) && (dz == 0 || dz == 3);
                if (corner) continue;
                BlockPos p = c.add(dx, 0, dz);
                if (!earth(w, p) || !Protection.canBotBreak(b, p) || !Protection.canBotPlace(b, p.up())) return false;
                IBlockState up = Terrain.state(w, p.up());
                if (!up.getBlock().isReplaceable(w, p.up()) || Terrain.liquid(up)) return false;
                boolean pool = dx >= 1 && dx <= 2 && dz >= 1 && dz <= 2;
                if (pool && !Terrain.floor(w, p.down())) return false;
            }
            return Terrain.standable(w, c.add(-1, 1, 1)) || Terrain.standable(w, c.add(4, 1, 2));
        }
    }
}
