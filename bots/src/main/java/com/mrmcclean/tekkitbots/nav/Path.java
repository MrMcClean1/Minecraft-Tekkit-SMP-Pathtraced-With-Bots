package com.mrmcclean.tekkitbots.nav;

import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/** A found path: feet positions from the start (excluded) to the end, each with how it's reached. */
public final class Path {
    public enum Move { WALK, DIAGONAL, UP, DOWN, SWIM, CLIMB, DIG, DIG_DOWN, PILLAR, BRIDGE }

    public final List<BlockPos> points = new ArrayList<>();
    public final List<Move> moves = new ArrayList<>();
    /** True if it reaches the goal; false if it's the best part of the way the search found in its budget. */
    public boolean complete;
    public int searched;

    public int size() { return points.size(); }
    public BlockPos end() { return points.isEmpty() ? null : points.get(points.size() - 1); }
}
