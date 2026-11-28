package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.nav.Navigator;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/**
 * Head for land it hasn't seen: a point some distance away, in the direction with the fewest chunks it has been
 * to, on the surface. Done when it gets there (or as far as it can).
 */
public final class Explore extends Task {
    final int distance; BlockPos goal, progPos; int tries, progAge;
    static int farHits;
    public Explore(int distance) { this.distance = distance; }
    @Override public String describe() { return "exploring"; }

    @Override protected Status run(Bot b) {
        BlockPos feet = b.body.feet();
        if (progPos == null || feet.distanceSq(progPos) > 4 * 4) { progPos = feet; progAge = age; }
        else if (age - progAge > 20 * 25) {
            goal = null; progPos = feet; progAge = age;
            if (++tries > 4) return fail("couldn't get anywhere new (stalled)");
        }
        if (goal == null) {
            goal = pick(b);
            if (goal == null) return fail("nowhere new to go");
        }
        if (age > 3000) return Status.DONE;
        boolean allowDig = tries > 0 || b.entity.isInWater() || feet.getY() < b.surfaceY(feet.getX(), feet.getZ()) - 3;
        Navigator.Status s = b.nav.moveTo(goal, 6, allowDig); // walled in (a hut, a pit, water): dig/climb out
        if (s == Navigator.Status.ARRIVED) return Status.DONE;
        if (s == Navigator.Status.FAILED) {
            goal = null;
            if (++tries > 4) return fail("couldn't get anywhere new (" + b.nav.lastFailure + ")");
        }
        return Status.RUNNING;
    }

    private BlockPos pick(Bot b) {
        BlockPos at = b.body.feet();
        double bestScore = -1;
        BlockPos best = null;
        for (int i = 0; i < 12; i++) {
            double a = b.rand.nextDouble() * Math.PI * 2;
            int d = distance / 2 + b.rand.nextInt(Math.max(1, distance / 2));
            int x = at.getX() + (int) (Math.cos(a) * d), z = at.getZ() + (int) (Math.sin(a) * d);
            // how new is that way? count unvisited chunks along the line
            int fresh = 0;
            for (int k = 1; k <= 4; k++) {
                int cx = (at.getX() + (x - at.getX()) * k / 4) >> 4, cz = (at.getZ() + (z - at.getZ()) * k / 4) >> 4;
                if (!b.memory.visited(new ChunkPos(cx, cz))) fresh++;
            }
            double score = fresh + b.rand.nextDouble();
            // Distant Horizons' far terrain, when it's there: keep out of the sea, avoid sheer climbs, prefer new biomes
            com.mrmcclean.tekkitbots.travel.FarTerrain.Column col = com.mrmcclean.tekkitbots.travel.FarTerrain.at(b.entity.world, x, z);
            if (col != null) {
                if (col.water) score -= 3;
                if (Math.abs(col.top - at.getY()) > 40) score -= 1.5;
                if (!col.biome.isEmpty() && !b.memory.seenBiome(col.biome)) score += 1.5;
                farHits++;
            } else if (b.entity.world.isBlockLoaded(new BlockPos(x, at.getY(), z))) {
                int sy = b.surfaceY(x, z);
                if (com.mrmcclean.tekkitbots.nav.Terrain.water(b.entity.world.getBlockState(new BlockPos(x, sy, z)))
                        || com.mrmcclean.tekkitbots.nav.Terrain.water(b.entity.world.getBlockState(new BlockPos(x, Math.max(1, sy - 1), z)))) score -= 4;
            }
            // stay out of the ocean if possible, and away from home at night is fine
            if (score > bestScore) { bestScore = score; best = new BlockPos(x, 0, z); }
        }
        if (best == null) return null;
        net.minecraft.util.ResourceLocation biome = b.entity.world.getBiome(at).getRegistryName();
        if (biome != null) b.memory.seeBiome(biome.getPath());
        int y = b.surfaceY(best.getX(), best.getZ());
        return new BlockPos(best.getX(), y, best.getZ());
    }
}
