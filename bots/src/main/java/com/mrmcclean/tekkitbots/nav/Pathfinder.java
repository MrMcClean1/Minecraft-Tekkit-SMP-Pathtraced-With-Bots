package com.mrmcclean.tekkitbots.nav;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * A* over feet positions for something player-sized: walking, diagonals, one-block steps, falls of up to three
 * (more into water), swimming, ladders, and when allowed digging through, digging down, pillaring up and bridging
 * gaps. Costs are in ticks, so a path through 4 blocks of stone is weighed against a 40-block walk around.
 * The search runs in slices (step) so a long one spreads over several ticks.
 *
 * Ideas from open source path finders, written fresh here: from Baritone (LGPL-3.0, ideas only, no code) falls
 * timed with the game's gravity, ladder costs from climbing speed, the path it is already on costing half (so a new
 * search doesn't flip between two equal routes), extra cost near hostile mobs and reopening a node only for a real
 * improvement; from mineflayer-pathfinder (MIT, PrismarineJS) the shortcut over straight runs (Navigator).
 */
public final class Pathfinder {
    /** How long breaking a block takes for this bot (ticks), or negative if it may not or can't. */
    public interface Breaker { float ticks(BlockPos p, IBlockState s); }

    private static final double WALK = 4.6, DIAG = 6.5, JUMP = 7, SWIM = 9, CLIMB = 8, PLACE = 12, NEAR_LAVA = 40;
    /** Ladders: 2.35 blocks a second up, 3 down (Baritone's figures). */
    private static final double LADDER_UP = 20 / 2.35, LADDER_DOWN = 20 / 3.0;
    /** The path it is already on costs this much (Baritone: backtrack favoring), and this much more near a hostile mob. */
    private static final double FAVOR = 0.5, MOB = 1.5;
    /** Ticks to fall n blocks: the game's gravity, 0.08 a tick with 2% drag. */
    static final double[] FALL = new double[257];
    static {
        double v = 0, d = 0; int t = 0, n = 1;
        while (n < FALL.length) { v = (v - 0.08) * 0.98; d -= v; t++; while (n < FALL.length && d >= n) FALL[n++] = t; }
    }

    private final World w;
    private final BlockPos start;
    private final Predicate<BlockPos> goal;
    private final ToDoubleFunction<BlockPos> heuristic;
    private final Breaker breaker;
    private int placeable;
    private final int maxNodes;

    private final PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
    private final Map<Long, Node> seen = new HashMap<>();
    private Node best;
    private int expanded;
    /** Extra cost for being at a place (somewhere the bot got hurt before), or null. */
    public ToDoubleFunction<BlockPos> penalty;
    /** The path it was on (BlockPos.toLong): those spots cost half. Null for none. */
    public Set<Long> favored;
    /** Hostile mobs at the start of the search: spots within 8 blocks cost half again more. Null for none. */
    public List<BlockPos> mobs;
    private Path result;

    private static final class Node {
        final BlockPos pos; double g, f, h; Node parent; Path.Move move; boolean closed;
        Node(BlockPos pos) { this.pos = pos; }
    }

    /** @param breaker null: no digging. @param placeable blocks it may place for pillars and bridges. */
    public Pathfinder(World w, BlockPos start, Predicate<BlockPos> goal, ToDoubleFunction<BlockPos> heuristic, Breaker breaker, int placeable, int maxNodes) {
        this.w = w; this.start = start; this.goal = goal; this.heuristic = heuristic; this.breaker = breaker; this.placeable = placeable; this.maxNodes = maxNodes;
        Node s = new Node(start);
        s.h = heuristic.applyAsDouble(start);
        s.f = s.h;
        open.add(s);
        seen.put(start.toLong(), s);
        best = s;
    }

    /** A path to within r blocks (3D) of target. */
    public static Pathfinder to(World w, BlockPos start, BlockPos target, double r, Breaker breaker, int placeable, int maxNodes) {
        double r2 = r * r;
        return new Pathfinder(w, start, p -> p.distanceSq(target) <= r2, p -> Math.sqrt(p.distanceSq(target)) * WALK, breaker, placeable, maxNodes);
    }

    public boolean done() { return result != null; }
    public Path result() { return result; }

    /** Looks at up to n more nodes; true once finished (result() is the path, possibly partial, or null). */
    public boolean step(int n) {
        if (result != null) return true;
        long t = System.nanoTime();
        try { return search(n); } finally { Region.nanos += System.nanoTime() - t; }
    }

    /** True if this search goes to a region route's waypoint rather than the target itself. */
    public boolean waypoint;

    private boolean search(int n) {
        while (n-- > 0) {
            Node cur = open.poll();
            if (cur == null) { finish(best, false); return true; }
            if (cur.closed) continue;
            cur.closed = true;
            if (goal.test(cur.pos)) { finish(cur, true); return true; }
            if (cur.h < best.h) best = cur;
            if (++expanded >= maxNodes) { finish(best, false); return true; }
            expand(cur);
        }
        return false;
    }

    private void finish(Node end, boolean complete) {
        Path p = new Path();
        p.complete = complete;
        p.searched = expanded;
        Region.plans++; Region.nodes += expanded; if (!complete) Region.partial++;
        LinkedList<Node> chain = new LinkedList<>();
        for (Node x = end; x != null && x.parent != null; x = x.parent) chain.addFirst(x);
        for (Node x : chain) { p.points.add(x.pos); p.moves.add(x.move); }
        result = p.points.isEmpty() && !complete ? null : p;
        if (complete && p.points.isEmpty()) result = p; // already there
    }

    private void add(Node from, BlockPos to, double cost, Path.Move move) {
        if (cost < 0 || to.getY() < 1 || to.getY() > 254) return;
        long k = to.toLong();
        Node n = seen.get(k);
        if (favored != null && favored.contains(k)) cost *= FAVOR;
        if (mobs != null) for (BlockPos m : mobs) if (m.distanceSq(to) < 64) { cost *= MOB; break; }
        double g = from.g + cost + (nearLava(to) ? NEAR_LAVA : 0) + (penalty == null ? 0 : penalty.applyAsDouble(to));
        if (n == null) {
            n = new Node(to);
            n.h = heuristic.applyAsDouble(to);
            seen.put(k, n);
        } else if (n.closed || g >= n.g - 0.01) return; // only a real improvement reopens it
        n.g = g; n.f = g + n.h; n.parent = from; n.move = move;
        open.add(n);
    }

    private boolean nearLava(BlockPos p) {
        for (EnumFacing f : EnumFacing.HORIZONTALS) if (Terrain.state(w, p.offset(f)).getMaterial() == net.minecraft.block.material.Material.LAVA) return true;
        return Terrain.state(w, p.down()).getMaterial() == net.minecraft.block.material.Material.LAVA;
    }

    /** Ticks to clear these blocks (0 if already clear), negative if one can't be cleared. */
    private double clear(BlockPos... ps) {
        double t = 0;
        for (BlockPos p : ps) {
            if (Terrain.passable(w, p)) continue;
            if (breaker == null) return -1;
            IBlockState s = Terrain.state(w, p);
            if (Terrain.dangerous(s) || Terrain.liquid(s) || Terrain.riskyToBreak(w, p)) return -1;
            float b = breaker.ticks(p, s);
            if (b < 0) return -1;
            t += b + 4;
        }
        return t;
    }

    private void expand(Node cur) {
        BlockPos c = cur.pos;
        boolean inWater = Terrain.water(Terrain.state(w, c));
        boolean onLadder = Terrain.ladder(w, c);

        // the four sides: walk, step up, drop down, dig through, bridge
        for (EnumFacing f : EnumFacing.HORIZONTALS) {
            BlockPos n = c.offset(f);
            if (!Terrain.loaded(w, n)) continue;
            boolean feetClear = Terrain.passable(w, n), headClear = Terrain.passable(w, n.up());
            if (feetClear && headClear) {
                if (Terrain.floor(w, n.down()) || Terrain.water(Terrain.state(w, n)) || Terrain.ladder(w, n)) {
                    boolean nw = Terrain.water(Terrain.state(w, n));
                    if (!Terrain.dangerous(Terrain.state(w, n.down()))) add(cur, n, nw ? (inWater ? SWIM * 1.4 : SWIM * 2.5) : WALK, Path.Move.WALK);
                } else {
                    // a drop: the first floor below within 3 (any depth into water)
                    int depth = 0;
                    BlockPos d = n.down();
                    while (depth < 24 && Terrain.passable(w, d) && !Terrain.water(Terrain.state(w, d))) { d = d.down(); depth++; }
                    boolean landsInWater = Terrain.water(Terrain.state(w, d));
                    BlockPos land = landsInWater ? d : d.up();
                    if ((depth <= 3 || landsInWater) && depth >= 1 && (landsInWater || Terrain.floor(w, land.down())) && !Terrain.dangerous(Terrain.state(w, land.down())))
                        add(cur, land, WALK * 0.8 + FALL[Math.min(depth, 256)], Path.Move.DOWN); // walk off the edge, then fall
                    // or bridge it
                    if (placeable > 0 && breaker != null && !inWater && Terrain.floor(w, c.down()) && depth >= 1)
                        add(cur, n, WALK + PLACE, Path.Move.BRIDGE);
                }
            } else if (breaker != null && Terrain.floor(w, n.down())) {
                double t = clear(n, n.up());
                if (t >= 0) add(cur, n, WALK + t, Path.Move.DIG);
            }
            // step up onto n
            if (Terrain.floor(w, n) || (breaker != null && !Terrain.passable(w, n))) {
                BlockPos up = n.up();
                if (Terrain.passable(w, c.up(2)) && Terrain.passable(w, up) && Terrain.passable(w, up.up()) && Terrain.floor(w, n)) {
                    if (!Terrain.dangerous(Terrain.state(w, n))) add(cur, up, JUMP, Path.Move.UP);
                } else if (breaker != null && Terrain.floor(w, n)) {
                    double t = clear(c.up(2), up, up.up());
                    if (t >= 0) add(cur, up, JUMP + t, Path.Move.UP);
                }
            }
        }
        // diagonals, only with both sides open (a 0.6 wide body can't squeeze past a corner)
        EnumFacing[] hs = EnumFacing.HORIZONTALS;
        for (int i = 0; i < 4; i++) {
            EnumFacing a = hs[i], b = hs[(i + 1) % 4];
            BlockPos n = c.offset(a).offset(b);
            if (!Terrain.loaded(w, n)) continue;
            if (Terrain.standable(w, n) && Terrain.passable(w, c.offset(a)) && Terrain.passable(w, c.offset(a).up())
                    && Terrain.passable(w, c.offset(b)) && Terrain.passable(w, c.offset(b).up()) && !Terrain.water(Terrain.state(w, n))
                    && Terrain.floor(w, n.down()) && !Terrain.dangerous(Terrain.state(w, n.down())))
                add(cur, n, DIAG, Path.Move.DIAGONAL);
        }
        // up and down in water and on ladders
        if (inWater) {
            BlockPos u = c.up();
            // only swim straight up into another water block (never mid-air above the surface; climbing onto a bank uses UP)
            if (Terrain.water(Terrain.state(w, u)) && Terrain.passable(w, u.up())) add(cur, u, SWIM, Path.Move.SWIM);
            BlockPos d = c.down();
            if (Terrain.passable(w, d) && Terrain.water(Terrain.state(w, d))) add(cur, d, SWIM, Path.Move.SWIM);
        } else if (onLadder) {
            BlockPos u = c.up();
            if (Terrain.passable(w, u) && Terrain.passable(w, u.up())) add(cur, u, LADDER_UP, Path.Move.CLIMB);
            BlockPos d = c.down();
            if (Terrain.passable(w, d) && Terrain.ladder(w, d)) add(cur, d, LADDER_DOWN, Path.Move.CLIMB);
        }
        if (breaker == null) return;
        // dig straight down (never into lava or a long fall)
        BlockPos below = c.down();
        if (!inWater && !Terrain.passable(w, below) && Terrain.floor(w, below.down()) && !Terrain.dangerous(Terrain.state(w, below.down()))
                && !Terrain.liquid(Terrain.state(w, below.down())) && !nearLava(below)) {
            double t = clear(below);
            if (t >= 0) add(cur, below, t + 2, Path.Move.DIG_DOWN);
        }
        // pillar up: jump and put a block where the feet were
        if (placeable > 0 && !inWater && !onLadder && Terrain.floor(w, c.down())) {
            double t = clear(c.up(2));
            if (t >= 0) add(cur, c.up(), JUMP + PLACE + t, Path.Move.PILLAR);
        }
    }
}
