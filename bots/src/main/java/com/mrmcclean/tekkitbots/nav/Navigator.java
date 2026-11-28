package com.mrmcclean.tekkitbots.nav;

import com.mrmcclean.tekkitbots.Body;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.faction.Protection;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

/**
 * Gets the bot somewhere: searches a path (a slice a tick), then walks it with the movement keys, breaking and
 * placing blocks where the path says to, opening doors, and searching again when it gets stuck or the world changes.
 *
 * From mineflayer-pathfinder (MIT, PrismarineJS), translated: straight runs of plain walking are cut to their ends
 * (fewer stops at every block centre). From Baritone (LGPL-3.0, ideas only): a new search favours the path it was
 * on, and the next part of a partial path is planned while the bot still walks the current one.
 */
public final class Navigator {
    public enum Status { MOVING, ARRIVED, FAILED }

    private final Bot bot;
    private BlockPos target;
    private double radius;
    private boolean dig;
    private Pathfinder search;
    private Path path;
    /** The next part of a partial path, searched from its end while the bot walks it. */
    private Pathfinder ahead;
    /** A search round a block that turned up on the path, to the point repairTo; the rest of the path is kept. */
    private Pathfinder repair; private int repairTo;
    /** The path being walked goes to a region route's waypoint (Region), not the target. */
    private boolean onWaypoint;
    /** Where the last path went (BlockPos.toLong), favoured by the next search for the same target. */
    private java.util.Set<Long> lastKeys;
    /** Recently stuck or blocked cells (BlockPos.toLong -> expiry tick): heavily penalised so replans route around them. */
    private final java.util.Map<Long, Long> avoid = new java.util.HashMap<>();
    private int index;
    private int stuckTicks, repaths, searchTicks;
    /** After getting stuck: ticks left backing off sideways before searching again. */
    private int backOff; private float backStrafe; private BlockPos stuckAt; private int stuckHere;
    private double lastDist = Double.MAX_VALUE;
    private double progX, progY, progZ; private int noMoveTicks;
    private BlockPos breaking;
    private int breakTicks;
    private boolean placedPillar;
    public String lastFailure = "";

    public Navigator(Bot bot) { this.bot = bot; }

    public BlockPos target() { return target; }
    public boolean busy() { return target != null; }
    public void clearAvoid() { avoid.clear(); lastKeys = null; stuckHere = 0; }

    private void avoidPos(BlockPos pos) {
        if (pos == null || bot.entity == null) return;
        long exp = bot.entity.world.getTotalWorldTime() + 300L; // 15 seconds
        avoid.put(pos.toLong(), exp);
        if (avoid.size() > 64) {
            long now = bot.entity.world.getTotalWorldTime();
            avoid.values().removeIf(t -> t <= now);
        }
    }

    public void stop() {
        target = null; search = null; path = null; ahead = null; repair = null; lastKeys = null;
        if (breaking != null) bot.body.cancelBreaking();
        breaking = null;
        bot.keys.clear();
    }

    /**
     * Go to something that moves (a player, a mob, an item): keeps its path until the target has moved a few
     * blocks from where the path leads, instead of searching again every time it steps into another block.
     */
    public Status moveToEntity(net.minecraft.entity.Entity e, double r, boolean allowDig) {
        BlockPos at = new BlockPos(e);
        if (target != null && target.distanceSq(at) <= 6.25 && !searchReach && radius == r) at = target;
        return moveTo(at, r, allowDig);
    }

    /** Somewhere a block can be reached from (eyes within reach of its centre), digging if allowed. */
    public Status moveNear(BlockPos block, boolean allowDig) {
        reachMode = true;
        try { return moveTo(block, 4.2, allowDig); } finally { reachMode = false; }
    }
    private boolean reachMode, searchReach;

    /** Called each tick by whatever wants to be somewhere; same target keeps the current path. */
    public Status moveTo(BlockPos t, double r, boolean allowDig) {
        Body body = bot.body;
        EntityPlayerMP p = bot.entity;
        if (t == null) return Status.FAILED;
        if (!t.equals(target) || r != radius || allowDig != dig || reachMode != searchReach) {
            target = t; radius = r; dig = allowDig; searchReach = reachMode;
            search = null; path = null; ahead = null; repair = null; repaths = 0; stuckTicks = 0; noMoveTicks = 0; lastDist = Double.MAX_VALUE; backOff = 0;
            progX = p.posX; progY = p.posY; progZ = p.posZ;
        }
        BlockPos feet = body.feet();
        watch();
        if (spinAbort) { spinAbort = false; backOff = 0; target = null; path = null; search = null; return Status.FAILED; }
        if (arrived(feet, t, r) && p.onGround | p.isInWater()) { bot.keys.clear(); target = null; return Status.ARRIVED; }
        if (path == null) {
            bot.keys.clear();
            if (search == null) {
                BlockPos start = feet;
                if (!Terrain.passable(p.world, start)) start = start.up();
                long now = p.world.getTotalWorldTime();
                avoid.values().removeIf(exp -> exp <= now);
                Path known = searchReach || !avoid.isEmpty() ? null : Region.recall(p.world, start, t);
                if (known != null) { path = take(known, feet); onWaypoint = false; index = 0; stuckTicks = 0; return follow(feet); }
                search = newSearch(start, t, r);
                searchTicks = 0;
            }
            searchTicks++;
            if (!search.step(Math.max(200, BotConfig.pathNodes / 8))) return Status.MOVING;
            path = taken(search, feet, t);
            search = null;
            if (path == null || path.size() == 0) {
                lastFailure = "no way there";
                target = null;
                return Status.FAILED;
            }
            index = 0; stuckTicks = 0;
        }
        if (repair != null) {
            // splice the way round onto the rest of the path (the point of D* Lite: fix the broken part, keep the rest)
            bot.keys.clear();
            if (!repair.step(Math.max(200, BotConfig.pathNodes / 8))) return Status.MOVING;
            Path r2 = repair.result(); repair = null;
            if (r2 == null || !r2.complete || repairTo >= path.size()) return repath("blocked");
            Path s = shorten(p.world, feet, r2), j = new Path();
            j.complete = path.complete; j.searched = r2.searched;
            j.points.addAll(s.points); j.moves.addAll(s.moves);
            j.points.addAll(path.points.subList(repairTo + 1, path.size())); j.moves.addAll(path.moves.subList(repairTo + 1, path.size()));
            if (lastKeys != null) for (BlockPos b : r2.points) lastKeys.add(b.toLong());
            path = j; index = 0; stuckTicks = 0; lastDist = Double.MAX_VALUE;
            Region.repairs++;
            if (path.size() == 0) return Status.MOVING;
        }
        // a partial path: search the next part from its end while still walking this one
        if (!path.complete && ahead == null && index >= path.size() - 4 && repaths <= 6 && path.end() != null)
            ahead = newSearch(path.end(), t, r);
        if (ahead != null && !ahead.done()) ahead.step(Math.max(100, BotConfig.pathNodes / 16));
        if (index >= path.size()) {
            // partial path ran out: carry on with the part searched ahead, else search on from here, a few times
            if (!onWaypoint && ++repaths > 6) { lastFailure = "too far"; target = null; ahead = null; return Status.FAILED; }
            if (ahead != null && ahead.done() && ahead.result() != null && ahead.result().size() > 0) {
                path = taken(ahead, feet, t); ahead = null; index = 0; stuckTicks = 0;
                return follow(feet);
            }
            if (ahead != null && !ahead.done()) { bot.keys.clear(); return Status.MOVING; } // nearly there: let it finish
            path = null; ahead = null;
            return Status.MOVING;
        }
        return follow(feet);
    }

    /** A search from start for the current target, with digging, placing, danger spots, mobs and the last path favoured. */
    private Pathfinder newSearch(BlockPos start, BlockPos t, double r) {
        Body body = bot.body;
        EntityPlayerMP p = bot.entity;
        Pathfinder.Breaker br = dig && BotConfig.allowBreak ? (pos, s) -> Protection.canBotBreak(bot, pos) ? body.breakTicks(pos, s) : -1 : null;
        int place = BotConfig.allowPlace && dig ? body.throwawayCount() : 0;
        Pathfinder f;
        if (searchReach) {
            final double r2 = r * r;
            final BlockPos tt = t;
            f = new Pathfinder(p.world, start, x -> eyeDist2(x, tt) <= r2 && !x.equals(tt) && !x.up().equals(tt),
                    x -> Math.max(0, Math.sqrt(eyeDist2(x, tt)) - r) * 4.6, br, place, BotConfig.pathNodes);
        } else {
            // a long way: plan the blocks only to a waypoint on a route over the land's 8 by 8 cells (Region)
            BlockPos way = Region.waypoint(p.world, start, t);
            if (way != null) {
                // the waypoint's height is the cell's ground at its middle, a guess: anywhere within 3 across and 4 up or down will do
                final BlockPos w0 = way;
                f = new Pathfinder(p.world, start, x -> { double dx = x.getX() - w0.getX(), dz = x.getZ() - w0.getZ(); return dx * dx + dz * dz <= 9 && Math.abs(x.getY() - w0.getY()) <= 4; },
                        x -> { double dx = x.getX() - w0.getX(), dz = x.getZ() - w0.getZ(); return Math.max(0, Math.sqrt(dx * dx + dz * dz) - 3) * 4.6; }, br, place, BotConfig.pathNodes);
            } else f = Pathfinder.to(p.world, start, t, r, br, place, BotConfig.pathNodes);
            f.waypoint = way != null;
        }
        final long now = p.world.getTotalWorldTime();
        avoid.values().removeIf(exp -> exp <= now);
        final boolean hasDangers = bot.experience.hasDangers();
        final boolean hasAvoid = !avoid.isEmpty();
        if (hasDangers || hasAvoid) {
            final int dim = p.world.provider.getDimension();
            final java.util.Set<Long> avoidSnap = hasAvoid ? new java.util.HashSet<>(avoid.keySet()) : null;
            f.penalty = pos -> (hasDangers ? bot.experience.dangerCost(dim, pos, now) : 0.0)
                    + (avoidSnap != null && avoidSnap.contains(pos.toLong()) ? 250.0 : 0.0);
        }
        f.favored = hasAvoid ? null : lastKeys;
        java.util.List<BlockPos> mobs = new java.util.ArrayList<>();
        for (net.minecraft.entity.EntityLiving e : p.world.getEntitiesWithinAABB(net.minecraft.entity.EntityLiving.class, p.getEntityBoundingBox().grow(24, 12, 24),
                e -> e instanceof net.minecraft.entity.monster.IMob && e.isEntityAlive())) mobs.add(new BlockPos(e));
        if (!mobs.isEmpty()) f.mobs = mobs;
        return f;
    }

    /** A finished search's path as the bot walks it; a whole path to the target is kept in memory (Region). */
    private Path taken(Pathfinder f, BlockPos feet, BlockPos t) {
        Path found = f.result();
        onWaypoint = f.waypoint;
        if (found != null && !f.waypoint && !searchReach) Region.remember(bot.entity.world, t, found);
        Path out = take(found, feet);
        if (out != null && f.waypoint) out.complete = false; // more to plan from its end
        return out;
    }

    /** A found path as the bot walks it: remembered for favouring, straight runs shortened. */
    private Path take(Path found, BlockPos feet) {
        if (found == null) return null;
        lastKeys = new java.util.HashSet<>();
        for (BlockPos b : found.points) lastKeys.add(b.toLong());
        return shorten(bot.entity.world, feet, found);
    }

    /**
     * mineflayer-pathfinder's shortcut: in a run of plain walking on one level, points a straight line from the last
     * kept point passes over cleanly (room for the body, a floor all the way, no water, doors or danger) are dropped.
     * Segments stay within 4 blocks so the "off the path" check still holds.
     */
    static Path shorten(net.minecraft.world.World w, BlockPos start, Path p) {
        if (p == null || p.size() < 3) return p;
        Path out = new Path();
        out.complete = p.complete; out.searched = p.searched;
        BlockPos anchor = start;
        int i = 0;
        while (i < p.size()) {
            int j = i;
            if (plain(p.moves.get(i)) && p.points.get(i).getY() == anchor.getY())
                while (j + 1 < p.size() && plain(p.moves.get(j + 1)) && p.points.get(j + 1).getY() == anchor.getY()
                        && Math.abs(p.points.get(j + 1).getX() - anchor.getX()) + Math.abs(p.points.get(j + 1).getZ() - anchor.getZ()) <= 4
                        && straight(w, anchor, p.points.get(j + 1))) j++;
            out.points.add(p.points.get(j));
            out.moves.add(p.moves.get(j));
            anchor = p.points.get(j);
            i = j + 1;
        }
        return out;
    }

    private static boolean plain(Path.Move m) { return m == Path.Move.WALK || m == Path.Move.DIAGONAL; }

    /** Every spot a player-wide body passes walking from a to b (same level) has room, a floor, and no water, door or danger. */
    private static boolean straight(net.minecraft.world.World w, BlockPos a, BlockPos b) {
        double dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        int steps = (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) * 4);
        for (int k = 0; k <= steps; k++) {
            double fx = a.getX() + 0.5 + dx * k / Math.max(1, steps), fz = a.getZ() + 0.5 + dz * k / Math.max(1, steps);
            for (double ox = -0.31; ox <= 0.31; ox += 0.62) for (double oz = -0.31; oz <= 0.31; oz += 0.62) {
                BlockPos c = new BlockPos(MathHelper.floor(fx + ox), a.getY(), MathHelper.floor(fz + oz));
                IBlockState feetState = w.getBlockState(c);
                if (!Terrain.passable(w, c) || !Terrain.passable(w, c.up()) || Terrain.water(feetState) || feetState.getBlock() instanceof BlockDoor
                        || feetState.getBlock() instanceof BlockFenceGate || !Terrain.floor(w, c.down()) || Terrain.dangerous(Terrain.state(w, c.down()))) return false;
            }
        }
        return true;
    }

    private Status follow(BlockPos feet) {
        Body body = bot.body;
        EntityPlayerMP p = bot.entity;
        BlockPos next = path.points.get(index);
        Path.Move move = path.moves.get(index);
        bot.keys.clear();
        if (backOff > 0) {
            // stuck on a corner, a mob or a fence post: step back and to the side for a moment, then go again
            backOff--;
            bot.keys.forward = -0.6f; bot.keys.strafe = backStrafe;
            if (p.collidedHorizontally && p.onGround) bot.keys.jump = true;
            if (backOff == 0) { path = null; search = null; }
            return Status.MOVING;
        }
        // knocked or fallen off the path: search again now rather than walking into a wall
        if (Math.abs(next.getX() + 0.5 - p.posX) + Math.abs(next.getZ() + 0.5 - p.posZ) > 4.5 || p.posY < next.getY() - 2.5 && p.onGround) return repath("off the path");

        // blocks in the way (a dig step, or the world changed)
        BlockPos block = blocking(feet, next, move);
        if (block != null) {
            if (!dig || !BotConfig.allowBreak || !Protection.canBotBreak(bot, block) || Terrain.riskyToBreak(p.world, block)) return repairAround(feet, "blocked");
            return breakBlock(block);
        }
        if (breaking != null) { body.cancelBreaking(); breaking = null; }

        // a door or fence gate in the way (at feet, next, or head): open it
        if (openDoorNear(feet, next)) return Status.MOVING;

        double cx = next.getX() + 0.5, cz = next.getZ() + 0.5;
        double dx = cx - p.posX, dz = cz - p.posZ, h = Math.sqrt(dx * dx + dz * dz);

        if (move == Path.Move.PILLAR) {
            // jump, and put a block under the feet at the top of the jump
            if (++stuckTicks > 80) { placedPillar = false; avoidPos(next); lastKeys = null; return repath("stuck pillaring"); }
            body.lookAt(p.posX, p.posY - 1, p.posZ);
            if (p.onGround && !placedPillar) { bot.keys.jump = true; return Status.MOVING; }
            if (!p.onGround && p.posY > next.getY() - 0.05 && !placedPillar) {
                placedPillar = body.place(next.down(), Body::throwaway);
                if (!placedPillar) { avoidPos(next); lastKeys = null; return repath("could not place"); }
            }
            if (placedPillar && p.onGround && body.feet().getY() >= next.getY()) { placedPillar = false; index++; stuckTicks = 0; noMoveTicks = 0; }
            return Status.MOVING;
        }
        if (move == Path.Move.BRIDGE && !Terrain.floor(p.world, next.down())) {
            // stand at the edge and put a block in the gap
            if (++stuckTicks > 100) { avoidPos(next); lastKeys = null; return repath("stuck bridging"); }
            if (h > 1.2) { steer(cx, cz, false); return Status.MOVING; }
            bot.keys.sneak = true;
            if (!body.place(next.down(), Body::throwaway)) { avoidPos(next); lastKeys = null; return repath("could not bridge"); }
            return Status.MOVING;
        }

        // steer at the next point's centre (pure vertical swim/climb steps stop pushing forward once centred)
        boolean up = next.getY() > feet.getY();
        boolean sameXZ = next.getX() == feet.getX() && next.getZ() == feet.getZ();
        if (!(sameXZ && h < 0.35)) steer(cx, cz, !(p.isInWater() && up) && h < 0.6);
        if ((up && h < 1.6) || (p.collidedHorizontally && p.onGround)) bot.keys.jump = true;
        if (p.isInWater() && (next.getY() >= feet.getY() || p.getAir() < 150)) {
            bot.keys.jump = true; // swim up
            // help climb out of water onto a 1-block riverbank when pressed against the shore edge
            if (up && p.collidedHorizontally && p.motionY < 0.30) p.motionY = 0.36;
        }
        if (move == Path.Move.CLIMB && next.getY() > feet.getY()) { bot.keys.jump = true; bot.keys.forward = 0.3f; }

        // arrived at this point?
        double dy = p.posY - next.getY();
        if (h < 0.35 && dy > -0.5 && dy < 1.0 || feet.equals(next) && h < 0.6 || (move == Path.Move.SWIM && h < 0.6 && Math.abs(dy) < 0.8) || passed(next, move, h)) {
            index++;
            stuckTicks = 0;
            noMoveTicks = 0;
            lastDist = Double.MAX_VALUE;
            progX = p.posX; progY = p.posY; progZ = p.posZ;
            return Status.MOVING;
        }
        // real displacement check alongside distance-to-waypoint check
        double moved2 = (p.posX - progX) * (p.posX - progX) + (p.posY - progY) * (p.posY - progY) + (p.posZ - progZ) * (p.posZ - progZ);
        if (moved2 > 0.35 * 0.35) { progX = p.posX; progY = p.posY; progZ = p.posZ; noMoveTicks = 0; }
        else noMoveTicks++;
        // stuck?
        double d = h + Math.abs(dy);
        if (d < lastDist - 0.08) { lastDist = d; stuckTicks = 0; }
        else stuckTicks++;
        int stall = Math.max(stuckTicks, noMoveTicks);
        if (stall > 18 && stall <= 44) {
            // stage 1: gentle jump and lateral slide off block corners, fences, or half-slabs
            if (stall % 8 == 0) bot.keys.jump = true;
            bot.keys.strafe = ((stuckHere + (stall / 12)) % 2 == 0 ? 0.5f : -0.5f);
            openDoorNear(feet, next);
        } else if (stall > 44) {
            // stage 2: blacklist this obstacle cell, drop favored old path, step back sideways, then replan around it
            if (feet.equals(stuckAt)) stuckHere++; else { stuckAt = feet; stuckHere = 1; }
            avoidPos(next);
            if (stuckHere >= 2) avoidPos(feet);
            lastKeys = null;
            backOff = 6 + 3 * Math.min(stuckHere, 4);
            backStrafe = (stuckHere % 2 == 0 ? 1 : -1) * 0.85f;
            stuckTicks = 0; noMoveTicks = 0; lastDist = Double.MAX_VALUE;
            progX = p.posX; progY = p.posY; progZ = p.posZ;
            lastFailure = "stuck";
            if (++repaths > 8) { backOff = 0; target = null; return Status.FAILED; }
            return Status.MOVING;
        }
        return Status.MOVING;
    }

    /** Opens any closed wooden door or fence gate at feet, next, or their head positions. */
    private boolean openDoorNear(BlockPos feet, BlockPos next) {
        net.minecraft.world.World w = bot.entity.world;
        BlockPos[] cand = {next, next.up(), feet, feet.up()};
        for (BlockPos d : cand) {
            IBlockState s = w.getBlockState(d);
            if ((s.getBlock() instanceof BlockDoor || s.getBlock() instanceof BlockFenceGate) && s.getMaterial() == net.minecraft.block.material.Material.WOOD) {
                boolean open = s.getBlock() instanceof BlockDoor ? s.getActualState(w, d).getValue(BlockDoor.OPEN) : s.getValue(BlockFenceGate.OPEN);
                if (!open && bot.body.canReach(d)) { bot.body.use(d, bot.body.faceToward(d)); return true; }
            }
        }
        return false;
    }

    /** Past this point already: within a block of it, on a plain step, and nearer the next point than it is. */
    private boolean passed(BlockPos q, Path.Move move, double h) {
        if (h > 1 || !plain(move) || index + 1 >= path.size()) return false;
        BlockPos n = path.points.get(index + 1);
        if (n.getY() != q.getY()) return false;
        EntityPlayerMP p = bot.entity;
        double nx = n.getX() + 0.5 - p.posX, nz = n.getZ() + 0.5 - p.posZ, gx = n.getX() - q.getX(), gz = n.getZ() - q.getZ();
        return nx * nx + nz * nz < gx * gx + gz * gz;
    }

    // odd movement, counted for the tests (and logged): turning on the spot, or a long time in the air
    private float lastYaw; private double turned, spunX, spunZ; private int airTicks, watchTicks, spinStreaks; private boolean spinAbort;
    private void watch() {
        EntityPlayerMP p = bot.entity;
        turned += Math.abs(MathHelper.wrapDegrees(p.rotationYaw - lastYaw)); lastYaw = p.rotationYaw;
        if (++watchTicks % 40 == 0) {
            double moved = Math.sqrt((p.posX - spunX) * (p.posX - spunX) + (p.posZ - spunZ) * (p.posZ - spunZ));
            if (turned > 540 && moved < 2) {
                Region.spins++;
                com.mrmcclean.tekkitbots.TekkitBots.LOG.info("{} odd move: spinning, turned {} degrees in 2 s and moved {} at {}", bot.name, (int) turned, String.format("%.1f", moved), p.getPosition());
                if (++spinStreaks >= 2) {
                    spinStreaks = 0;
                    lastFailure = "spinning";
                    if (path != null && index < path.size()) avoidPos(path.points.get(index));
                    lastKeys = null;
                    if (++repaths > 8) spinAbort = true;
                    else { backOff = 10; backStrafe = (bot.rand.nextBoolean() ? 1 : -1) * 0.8f; stuckTicks = 0; noMoveTicks = 0; lastDist = Double.MAX_VALUE; }
                }
            } else spinStreaks = 0;
            turned = 0; spunX = p.posX; spunZ = p.posZ;
        }
        airTicks = p.onGround || p.isInWater() || p.isInLava() || p.isOnLadder() ? 0 : airTicks + 1;
        if (airTicks == 30) { Region.flights++; com.mrmcclean.tekkitbots.TekkitBots.LOG.info("{} odd move: 1.5 s in the air, going up {} at {} ({})", bot.name, String.format("%.2f", p.motionY), p.getPosition(), describe()); }
    }

    private boolean arrived(BlockPos feet, BlockPos t, double r) {
        return searchReach ? eyeDist2(feet, t) <= r * r : feet.distanceSq(t) <= r * r;
    }

    /** Squared distance from the eyes of someone standing at feet to the middle of block b. */
    static double eyeDist2(BlockPos feet, BlockPos b) {
        double dx = feet.getX() - b.getX(), dy = feet.getY() + 1.62 - (b.getY() + 0.5), dz = feet.getZ() - b.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private void steer(double x, double z, boolean slow) {
        EntityPlayerMP p = bot.entity;
        // turn at most 45 degrees a tick, and on the spot when the point is well off to the side: snapping straight at
        // a point it had just passed flipped it round and back (spinning), and full speed while turning made circles
        float want = (float) (MathHelper.atan2(z - p.posZ, x - p.posX) * 180 / Math.PI) - 90f;
        double hd = Math.sqrt((x - p.posX) * (x - p.posX) + (z - p.posZ) * (z - p.posZ));
        // right on the point: no turning (the way to it swings round as the bot jitters, which looked like spinning)
        double dead = p.isInWater() ? 0.55 : 0.3;
        float yaw = hd < dead ? p.rotationYaw : p.rotationYaw + MathHelper.clamp(MathHelper.wrapDegrees(want - p.rotationYaw), -45f, 45f);
        p.rotationYaw = yaw; p.rotationYawHead = yaw;
        p.rotationPitch = 0;
        float off = Math.abs(MathHelper.wrapDegrees(want - yaw));
        bot.keys.forward = hd < dead ? 0.2f : off > 75 ? (hd > 1.5 ? 0 : 0.3f) : slow || off > 35 ? 0.5f : 1f;
    }

    /** The first block that has to go before this step can be taken, or null. */
    private BlockPos blocking(BlockPos feet, BlockPos next, Path.Move move) {
        net.minecraft.world.World w = bot.entity.world;
        switch (move) {
            case DIG_DOWN:
                return !Terrain.passable(w, next) ? next : null;
            case UP:
                if (!Terrain.passable(w, feet.up(2))) return feet.up(2);
                if (!Terrain.passable(w, next)) return next;
                if (!Terrain.passable(w, next.up())) return next.up();
                return null;
            case PILLAR:
                return !Terrain.passable(w, next.up()) ? next.up() : null;
            default:
                if (!Terrain.passable(w, next) && !(w.getBlockState(next).getBlock() instanceof BlockDoor) && !(w.getBlockState(next).getBlock() instanceof BlockFenceGate)) return next;
                if (!Terrain.passable(w, next.up()) && !(w.getBlockState(next.up()).getBlock() instanceof BlockDoor) && !(w.getBlockState(next.up()).getBlock() instanceof BlockFenceGate)) return next.up();
                return null;
        }
    }

    private Status breakBlock(BlockPos b) {
        Body body = bot.body;
        if (!body.canReach(b)) return repath("can't reach a block in the way");
        body.lookAt(b);
        if (!b.equals(breaking)) {
            if (breaking != null) body.cancelBreaking();
            breaking = b;
            breakTicks = 0;
            if (!body.startBreaking(b)) { breaking = null; return repath("may not break"); }
        }
        breakTicks++;
        if (breakTicks % 5 == 0) bot.entity.swingArm(net.minecraft.util.EnumHand.MAIN_HAND);
        float expect = body.breakTicks(b, bot.entity.world.getBlockState(b));
        if (expect < 0 || breakTicks > expect * 2 + 40) { body.cancelBreaking(); breaking = null; return repath("could not break"); }
        return Status.MOVING;
    }

    /** A block turned up on the path it may not break: search round it to a few points on, and keep the rest. */
    private Status repairAround(BlockPos feet, String why) {
        lastFailure = why;
        if (path != null && index < path.size()) avoidPos(path.points.get(index));
        lastKeys = null;
        if (++repaths > 8) { target = null; return Status.FAILED; }
        if (breaking != null) { bot.body.cancelBreaking(); breaking = null; }
        repairTo = Math.min(path.size() - 1, index + 3);
        BlockPos start = Terrain.passable(bot.entity.world, feet) ? feet : feet.up();
        repair = Pathfinder.to(bot.entity.world, start, path.points.get(repairTo), 0.5, null, 0, 1500);
        return Status.MOVING;
    }

    private Status repath(String why) {
        lastFailure = why;
        if (path != null && index < path.size()) avoidPos(path.points.get(index));
        lastKeys = null;
        path = null; search = null; ahead = null; repair = null;
        if (breaking != null) { bot.body.cancelBreaking(); breaking = null; }
        if (++repaths > 8) { target = null; return Status.FAILED; }
        return Status.MOVING;
    }

    /** Debug: where the path goes. */
    public String describe() {
        if (target == null) return "idle";
        if (path == null) return "searching for " + target;
        return "walking to " + target + " (" + index + "/" + path.size() + (path.complete ? "" : ", partial") + ")";
    }

    public static EnumFacing horizontalToward(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        if (Math.abs(dx) > Math.abs(dz)) return dx > 0 ? EnumFacing.EAST : EnumFacing.WEST;
        return dz > 0 ? EnumFacing.SOUTH : EnumFacing.NORTH;
    }
}
