package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.nav.Navigator;
import com.mrmcclean.tekkitbots.nav.Terrain;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.block.BlockBed;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** A place to live: building a shelter, sleeping, handing things to people. */
public final class Home {
    private Home() {}

    /**
     * A small hut: a 5 x 5 box of whatever building blocks it has (cobblestone, dirt, planks), three high inside,
     * with a door on one side. Built from inside, so it's safe as soon as the walls are up.
     */
    public static final class BuildShelter extends Task {
        BlockPos origin; List<BlockPos> todo; EnumFacing doorSide = EnumFacing.SOUTH; int placed;
        final java.util.Set<Long> retried = new java.util.HashSet<>();
        @Override public String describe() { return "building a shelter" + (todo == null ? "" : " (" + placed + " blocks)"); }

        public static int blocksNeeded() { return 70; }

        @Override protected Status run(Bot b) {
            if (origin == null) {
                origin = flatSpot(b);
                if (origin == null) return age > 600 ? fail("no flat ground for a hut") : start(new Explore(32));
                todo = plan(b);
            }
            BlockPos inside = origin;
            if (!b.body.feet().equals(inside)) {
                Navigator.Status s = b.nav.moveTo(inside, 0.5, true);
                if (s == Navigator.Status.FAILED) { origin = null; return age > 2000 ? fail("couldn't stand where the hut goes") : Status.RUNNING; }
                if (s != Navigator.Status.ARRIVED) return Status.RUNNING;
            }
            b.nav.stop();
            if (age % 3 != 0) return Status.RUNNING;
            while (!todo.isEmpty()) {
                BlockPos p = todo.get(0);
                IBlockState s = b.entity.world.getBlockState(p);
                if (!s.getBlock().isReplaceable(b.entity.world, p) && !Terrain.liquid(s)) { todo.remove(0); continue; }
                if (!Protection.canBotPlace(b, p)) { todo.remove(0); continue; }
                Predicate<ItemStack> mat = Body::throwaway;
                if (b.body.count(mat) == 0) mat = x -> Body.hasOre(x, "plankWood");
                if (b.body.count(mat) == 0) return fail("ran out of building blocks");
                if (b.body.place(p, mat)) { placed++; todo.remove(0); return Status.RUNNING; }
                todo.remove(0);
                // couldn't (nothing to place it against yet): try once more at the end
                if (retried.add(p.toLong())) todo.add(p);
                return Status.RUNNING;
            }
            // a door if it has one
            BlockPos door = origin.offset(doorSide, 2);
            if (b.body.count(Want.of(Items.OAK_DOOR)) > 0 && b.entity.world.isAirBlock(door) && b.entity.world.isAirBlock(door.up())) {
                b.body.place(door, Want.of(Items.OAK_DOOR));
            }
            // no door: the gap stays open (a block in its top half would leave the bot shut in)
            b.setHome(origin);
            return Status.DONE;
        }

        private BlockPos flatSpot(Bot b) {
            BlockPos at = b.body.feet();
            for (int r = 0; r <= 12; r += 3)
                for (int i = 0; i < 8; i++) {
                    BlockPos c = at.add(r == 0 ? 0 : b.rand.nextInt(2 * r + 1) - r, 0, r == 0 ? 0 : b.rand.nextInt(2 * r + 1) - r);
                    c = new BlockPos(c.getX(), b.surfaceY(c.getX(), c.getZ()), c.getZ());
                    if (flat(b, c)) return c;
                }
            return null;
        }

        private boolean flat(Bot b, BlockPos c) {
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                BlockPos p = c.add(dx, 0, dz);
                if (!Terrain.floor(b.entity.world, p.down())) return false;
                if (Terrain.liquid(b.entity.world.getBlockState(p))) return false;
                if (!Protection.canBotPlace(b, p)) return false;
            }
            return true;
        }

        private List<BlockPos> plan(Bot b) {
            List<BlockPos> out = new ArrayList<>();
            BlockPos door = origin.offset(doorSide, 2);
            for (int y = 0; y < 3; y++)
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) != 2 && Math.abs(dz) != 2) continue;
                    BlockPos p = origin.add(dx, y, dz);
                    if (y < 2 && p.getX() == door.getX() && p.getZ() == door.getZ()) continue;
                    out.add(p);
                }
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) out.add(origin.add(dx, 3, dz));
            return out;
        }
    }

    /** Sleep in its bed (or any free one near) until morning. */
    public static final class Sleep extends Task {
        BlockPos bed; boolean slept;
        @Override public String describe() { return "sleeping"; }
        @Override protected Status run(Bot b) {
            if (slept) {
                if (!b.entity.isPlayerSleeping()) return Status.DONE;
                b.keys.clear();
                return age > 20 * 60 * 12 ? Status.DONE : Status.RUNNING;
            }
            if (b.entity.world.isDaytime()) return Status.DONE;
            if (bed == null) {
                bed = b.memory.place("bed", b.dim());
                if (bed != null && !(b.entity.world.getBlockState(bed).getBlock() instanceof BlockBed)) { b.memory.unplace("bed", b.dim()); bed = null; }
                if (bed == null) bed = b.scanFor(s -> s.getBlock() instanceof BlockBed, 32, false);
                if (bed == null) return fail("no bed");
            }
            if (!b.body.canReach(bed)) {
                Navigator.Status s = b.nav.moveTo(bed, 2, true);
                if (s == Navigator.Status.FAILED) return fail("can't get to the bed");
                return Status.RUNNING;
            }
            b.nav.stop();
            IBlockState s = b.entity.world.getBlockState(bed);
            if (!(s.getBlock() instanceof BlockBed)) return fail("the bed is gone");
            BlockPos head = s.getValue(BlockBed.PART) == BlockBed.EnumPartType.HEAD ? bed : bed.offset(s.getValue(BlockBed.FACING));
            EntityPlayer.SleepResult r = b.entity.trySleep(head);
            if (r == EntityPlayer.SleepResult.OK) { slept = true; b.memory.place("bed", b.dim(), bed); return Status.RUNNING; }
            if (r == EntityPlayer.SleepResult.NOT_POSSIBLE_NOW) return Status.DONE;
            return fail("couldn't sleep (" + r.name().toLowerCase().replace('_', ' ') + ")");
        }
    }

    /** Take items to someone and hand them over. */
    public static final class Deliver extends Task {
        final UUID to; final Predicate<ItemStack> what; final int count; final String name;
        public Deliver(UUID to, Predicate<ItemStack> what, int count, String name) { this.to = to; this.what = what; this.count = count; this.name = name; }
        @Override public String describe() { return "bringing " + count + " " + name + " to " + Basic.b2name(to); }
        @Override protected Status run(Bot b) {
            EntityPlayer p = b.entity.world.getPlayerEntityByUUID(to);
            if (p == null) return age > 600 ? fail("they're not here") : Status.RUNNING;
            if (b.entity.getDistance(p) > 3) {
                Navigator.Status s = b.nav.moveToEntity(p, 2, true);
                if (s == Navigator.Status.FAILED && age > 400) {
                    // no way up to them (a ledge, a tree), but in sight and close: toss it over
                    if (b.entity.getDistance(p) > 8 || !b.canSee(p)) return fail("can't get to them");
                } else return Status.RUNNING;
            }
            b.nav.stop();
            b.body.lookAt(p);
            int given = b.give(p, what, count);
            if (given == 0) return fail("I don't have any " + name);
            b.say(given >= count ? "Here you go, " + given + " " + name + "." : "Here's " + given + " " + name + ", that's all I have.");
            b.talk.note(p.getUniqueID(), "I brought them " + given + " " + name);
            b.talk.diary("brought " + p.getName() + " " + given + " " + name);
            return Status.DONE;
        }
    }

    /** Bed, chest, crafting table and furnace at home, from what it carries. */
    public static final class Furnish extends Task {
        int step;
        @Override public String describe() { return "furnishing the hut"; }
        @Override protected Status run(Bot b) {
            BlockPos home = b.home();
            if (home == null) return fail("no home");
            if (b.body.feet().distanceSq(home) > 4) {
                Navigator.Status s = b.nav.moveTo(home, 1, true);
                if (s == Navigator.Status.FAILED) return fail("can't get home");
                return Status.RUNNING;
            }
            b.nav.stop();
            String[] names = {"bed", "chest", "table", "furnace"};
            while (step < names.length) {
                String n = names[step++];
                if (b.memory.place(n, b.dim()) != null) continue;
                Want w = n.equals("bed") ? Want.of(Items.BED) : n.equals("chest") ? Want.of(new ItemStack(Blocks.CHEST)) : n.equals("table") ? Want.of(new ItemStack(Blocks.CRAFTING_TABLE)) : Want.of(new ItemStack(Blocks.FURNACE));
                if (b.body.count(w) == 0) continue;
                return start(new Make.PlaceNear(w, n));
            }
            return Status.DONE;
        }
        @Override protected Status subFinished(Bot b, Task s, Status st) { return null; }
    }
}
