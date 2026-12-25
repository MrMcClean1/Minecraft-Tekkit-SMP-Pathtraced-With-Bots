package com.mrmcclean.tekkitbots.act;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.TekkitBots;
import com.mrmcclean.tekkitbots.faction.Protection;
import com.mrmcclean.tekkitbots.social.LocalModel;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IProjectile;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * 2-Tier Pure-AI Raw Motor Controller for Tekkit SMP (1.12.2 Forge/Cleanroom).
 * Uses fast minecraft-qwen:0.8b for low-level motor controls (WASD, look, jump, attack, use)
 * while the 4B ModelPlanner provides high-level strategic goals, with automatic scripted fallback
 * whenever Ollama is offline.
 */
public final class PureAiMotor {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "TekkitBots-PureAI");
        t.setDaemon(true);
        return t;
    });

    private static final Pattern THINK_BLOCK = Pattern.compile("<think>.*?</think>", Pattern.DOTALL);

    private static final String SYSTEM_PROMPT =
            "You are a Pure-AI Minecraft 1.12.2 (Tekkit SMP) agent outputting RAW MOTOR CONTROLS directly.\n"
            + "Voxel legend: .=air #=solid W=water L=lava O=ore T=log M=machine/chest H=hazard ?=unloaded.\n"
            + "Use TARGETS bearings (deg: +right, -left) to turn toward logs/ores/drops and walk to them;\n"
            + "use NEXT for your current progression objective; check HIST and if stuck or missing, turn >=40 deg and move!\n"
            + "Maximize verifiable survival and resource progress: attack=true only when looking at a target/mob,\n"
            + "jump over 1-block ledges, avoid lava/hazards, and use=true while holding food when HP is low.\n"
            + "Leave say=\"\" unless directly asked to speak. Output valid JSON matching the exact motor schema.";

    private static final String SCHEMA_JSON = "{"
            + "\"type\":\"object\","
            + "\"properties\":{"
            + "\"forward\":{\"type\":\"integer\",\"minimum\":-1,\"maximum\":1},"
            + "\"strafe\":{\"type\":\"integer\",\"minimum\":-1,\"maximum\":1},"
            + "\"dyaw\":{\"type\":\"number\",\"minimum\":-90,\"maximum\":90},"
            + "\"dpitch\":{\"type\":\"number\",\"minimum\":-45,\"maximum\":45},"
            + "\"jump\":{\"type\":\"boolean\"},"
            + "\"sneak\":{\"type\":\"boolean\"},"
            + "\"sprint\":{\"type\":\"boolean\"},"
            + "\"attack\":{\"type\":\"boolean\"},"
            + "\"use\":{\"type\":\"boolean\"},"
            + "\"hotbar\":{\"type\":\"integer\",\"minimum\":0,\"maximum\":8},"
            + "\"duration_ticks\":{\"type\":\"integer\",\"minimum\":4,\"maximum\":20},"
            + "\"say\":{\"type\":\"string\"}"
            + "},"
            + "\"required\":[\"forward\",\"strafe\",\"dyaw\",\"dpitch\",\"jump\",\"sneak\",\"sprint\",\"attack\",\"use\",\"hotbar\",\"duration_ticks\",\"say\"]"
            + "}";

    public static final class MotorAction {
        public final int forward, strafe, hotbar, durationTicks;
        public final float dyaw, dpitch;
        public final boolean jump, sneak, sprint, attack, use;
        public final String say;

        public MotorAction(int forward, int strafe, float dyaw, float dpitch, boolean jump, boolean sneak,
                           boolean sprint, boolean attack, boolean use, int hotbar, int durationTicks, String say) {
            this.forward = forward;
            this.strafe = strafe;
            this.dyaw = dyaw;
            this.dpitch = dpitch;
            this.jump = jump;
            this.sneak = sneak;
            this.sprint = sprint;
            this.attack = attack;
            this.use = use;
            this.hotbar = hotbar;
            this.durationTicks = durationTicks;
            this.say = say == null ? "" : say;
        }
    }

    public static final class State {
        public volatile boolean requestInFlight;
        public volatile MotorAction pendingAction;
        public volatile long offlineBackoffUntil;
        public MotorAction activeAction;
        public int ticksRemaining;
        public int totalChunkTicks = 10;
        public long nextDecisionTick;
        public double startX, startZ;
        public int startItemCount;
        public boolean chunkAttempted, chunkSucceeded;
        public double lastReward;
        public String lastOutcome = "neutral";
        public final ArrayDeque<String> recentHistory = new ArrayDeque<String>(5);
        public String lastActionSig = "";
        public int consecutiveFails;

        void recordHistory(MotorAction act, String outcome, String reason) {
            if (act == null) return;
            StringBuilder s = new StringBuilder(24);
            if (act.forward > 0) s.append("fwd");
            else if (act.forward < 0) s.append("back");
            if (act.strafe != 0) s.append(act.strafe > 0 ? "+R" : "+L");
            if (Math.abs(act.dyaw) >= 10f) s.append(act.dyaw > 0 ? "+turnR" : "+turnL");
            if (act.jump) s.append("+jmp");
            if (act.attack) s.append("+atk");
            if (act.use) s.append("+use");
            if (s.length() == 0) s.append("wait");
            String sig = s.toString();
            boolean failed = "fail".equals(outcome);
            if (failed && sig.equals(lastActionSig)) consecutiveFails++;
            else if (failed) consecutiveFails = 1;
            else consecutiveFails = 0;
            lastActionSig = sig;
            if (recentHistory.size() >= 4) recentHistory.pollFirst();
            recentHistory.addLast(sig + "->" + reason);
        }
    }

    private PureAiMotor() {}

    /**
     * Ticks Pure-AI raw motor control for one bot. Returns true if Pure-AI actively drove this tick,
     * or false if Ollama is offline/unavailable so the caller falls back cleanly to scripted control.
     */
    /** Smart variable threat-aware combat range (melee 8m, ranged 16m, bosses 32m, Ghast/Blaze/Dragon artillery 64m-100m with LOS + incoming fireballs). */
    private static boolean isBoss(EntityLivingBase le) {
        if (le.getMaxHealth() >= 60f) return true;
        String n = le.getName().toLowerCase(Locale.ROOT);
        return n.contains("boss") || n.contains("wither") || n.contains("dragon") || n.contains("hydra") || n.contains("naga") || n.contains("lich") || n.contains("valkyrie");
    }

    private static boolean isLongRange(EntityLivingBase le) {
        String n = le.getName().toLowerCase(Locale.ROOT);
        if (n.contains("ghast") || n.contains("dragon") || n.contains("wither") || n.contains("blaze") || n.contains("valkyrie") || n.contains("wyvern")) {
            return true;
        }
        IAttributeInstance fr = le.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE);
        return (le instanceof IMob) && fr != null && fr.getAttributeValue() >= 48.0;
    }

    private static boolean isRanged(EntityLivingBase le) {
        String n = le.getName().toLowerCase(Locale.ROOT);
        return n.contains("skeleton") || n.contains("creeper") || n.contains("blaze") || n.contains("ghast") || n.contains("witch") || n.contains("shulker") || n.contains("guardian");
    }

    private static boolean isIncomingProjectile(EntityPlayerMP p, Entity e) {
        if (!(e instanceof EntityFireball || e instanceof IProjectile) || !e.isEntityAlive() || e.onGround) return false;
        if (e instanceof EntityFireball && ((EntityFireball) e).shootingEntity == p) return false;
        double d2 = e.getDistanceSq(p);
        if (d2 > 28.0 * 28.0 || d2 < 0.04) return false;
        double spd2 = e.motionX * e.motionX + e.motionY * e.motionY + e.motionZ * e.motionZ;
        if (spd2 < 0.004) return false;
        double tx = p.posX - e.posX, ty = (p.posY + p.getEyeHeight()) - e.posY, tz = p.posZ - e.posZ;
        double dot = (e.motionX * tx + e.motionY * ty + e.motionZ * tz) / Math.sqrt(spd2 * (tx * tx + ty * ty + tz * tz) + 1e-6);
        return dot > 0.35;
    }

    private static boolean isThreatInRange(EntityPlayerMP p, EntityLivingBase le) {
        if (le == p || !le.isEntityAlive() || !(le instanceof IMob || isBoss(le))) return false;
        double longMax = BotConfig.microAiLongRange;
        double req;
        if (isLongRange(le)) {
            IAttributeInstance fr = le.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE);
            double r = (fr != null && fr.getAttributeValue() >= 32.0) ? fr.getAttributeValue() : longMax;
            req = Math.min(longMax, Math.max(BotConfig.microAiBossRange, r));
        } else if (isBoss(le)) {
            req = BotConfig.microAiBossRange;
        } else if (isRanged(le)) {
            req = BotConfig.microAiRangedRange;
        } else {
            req = BotConfig.microAiCombatRange;
        }
        boolean aggro = (le instanceof EntityLiving && ((EntityLiving) le).getAttackTarget() == p) || p.getRevengeTarget() == le;
        if (aggro) {
            IAttributeInstance fr = le.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE);
            double r = (fr != null && fr.getAttributeValue() > 24.0) ? fr.getAttributeValue() : 24.0;
            req = Math.min(longMax, Math.max(req, r));
        }
        double d2 = p.getDistanceSq(le);
        if (d2 > req * req) return false;
        if (d2 <= BotConfig.microAiRangedRange * BotConfig.microAiRangedRange) return true;
        return p.getRevengeTarget() == le || p.canEntityBeSeen(le);
    }

    public static boolean shouldTakeMicroControl(Bot bot) {
        if (bot.entity == null || bot.entity.world == null) return false;
        if (bot.task == null) return true;
        EntityPlayerMP p = bot.entity;
        double maxR = Math.max(BotConfig.microAiLongRange, Math.max(BotConfig.microAiBossRange, BotConfig.microAiRangedRange));
        AxisAlignedBB box = p.getEntityBoundingBox().grow(maxR, Math.min(36.0, Math.max(12.0, maxR * 0.5)), maxR);
        List<Entity> ents = p.world.getEntitiesInAABBexcluding(p, box, Entity::isEntityAlive);
        for (Entity e : ents) {
            if (isIncomingProjectile(p, e)) return true;
            if (e instanceof EntityLivingBase && isThreatInRange(p, (EntityLivingBase) e)) return true;
        }
        return false;
    }

    public static boolean tick(Bot bot) {
        if ((!BotConfig.pureAiMode && !BotConfig.selectiveMicroAi) || bot.entity == null || bot.entity.world == null) return false;
        EntityPlayerMP p = bot.entity;
        World w = p.world;
        long now = w.getTotalWorldTime();
        State st = bot.pureAi;

        if (now < st.offlineBackoffUntil) return false;

        // Pick up pending async motor decision on the server thread
        if (st.pendingAction != null) {
            st.activeAction = st.pendingAction;
            st.pendingAction = null;
            st.totalChunkTicks = Math.max(4, Math.min(20, st.activeAction.durationTicks));
            st.ticksRemaining = st.totalChunkTicks;
            st.chunkAttempted = false;
            st.chunkSucceeded = false;
            st.startX = p.posX;
            st.startZ = p.posZ;
            st.startItemCount = totalItems(p);
        }

        // Request next motor chunk asynchronously when needed
        if (!st.requestInFlight && st.ticksRemaining <= 2 && now >= st.nextDecisionTick) {
            st.requestInFlight = true;
            st.nextDecisionTick = now + Math.max(4, BotConfig.pureAiIntervalTicks);
            final String obs = buildObservation(bot, st);
            final String baseUrl = LocalModel.url().replaceAll("/+$", "");
            final String model = (BotConfig.pureAiModel != null && !BotConfig.pureAiModel.trim().isEmpty())
                    ? BotConfig.pureAiModel.trim() : LocalModel.model();
            POOL.submit(() -> {
                double temp = st.consecutiveFails >= 2 ? 0.70 : 0.35;
                MotorAction act = queryOllama(baseUrl + "/api/chat", model, bot.name, obs, temp);
                if (act != null) {
                    if (st.consecutiveFails >= 2 && act.forward == 0 && act.strafe == 0 && Math.abs(act.dyaw) < 10f && !act.attack && !act.use) {
                        act = new MotorAction(1, 0, (now & 1L) == 0 ? 55f : -55f, 0f, true, false, false, false, false, act.hotbar, 12, "");
                    }
                    st.pendingAction = act;
                } else {
                    st.offlineBackoffUntil = now + 200L; // 10s backoff before retrying Ollama
                }
                st.requestInFlight = false;
            });
        }

        if (st.activeAction == null || st.ticksRemaining <= 0) {
            return false;
        }

        applyMotorTick(bot, st);
        st.ticksRemaining--;
        if (st.ticksRemaining <= 0) {
            int gained = Math.max(0, totalItems(p) - st.startItemCount);
            double moved = Math.hypot(p.posX - st.startX, p.posZ - st.startZ);
            double r = gained * 1.0 + (st.chunkSucceeded ? 0.5 : (st.chunkAttempted ? -0.35 : 0.0))
                    + (moved >= 1.1 ? 0.25 : (gained == 0 && !st.chunkSucceeded && moved < 0.15 ? -0.50 : 0.0));
            st.lastReward = Math.round(r * 100.0) / 100.0;
            st.lastOutcome = r >= 0.45 ? "win" : (r <= -0.35 ? "fail" : "neutral");
            String reason = gained > 0 ? "+gain" : (st.chunkSucceeded ? "+ok" : (st.chunkAttempted ? "-miss" : (moved >= 1.1 ? "+move" : "-stuck")));
            st.recordHistory(st.activeAction, st.lastOutcome, reason);
            st.activeAction = null;
        }
        return true;
    }

    private static void applyMotorTick(Bot bot, State st) {
        EntityPlayerMP p = bot.entity;
        // Deep auto-unbury: if bot's feet or head are embedded inside solid blocks, lift up to +32 blocks to nearest air pocket
        BlockPos feetPos = new BlockPos(MathHelper.floor(p.posX), MathHelper.floor(p.posY + 0.05), MathHelper.floor(p.posZ));
        if (p.world.isBlockLoaded(feetPos) && p.world.getBlockState(feetPos).getMaterial().blocksMovement()) {
            for (int up = 1; up <= 32; up++) {
                BlockPos cand = feetPos.up(up);
                if (p.world.isBlockLoaded(cand)
                        && !p.world.getBlockState(cand).getMaterial().blocksMovement()
                        && !p.world.getBlockState(cand.up()).getMaterial().blocksMovement()) {
                    p.setPositionAndUpdate(cand.getX() + 0.5, cand.getY(), cand.getZ() + 0.5);
                    break;
                }
            }
        }
        MotorAction act = st.activeAction;
        int denom = Math.max(1, st.totalChunkTicks);
        float yaw = MathHelper.wrapDegrees(p.rotationYaw + (act.dyaw / denom));
        float pitch = MathHelper.clamp(p.rotationPitch + (act.dpitch / denom), -85f, 85f);
        p.rotationYaw = yaw;
        p.rotationYawHead = yaw;
        p.renderYawOffset = yaw;
        p.rotationPitch = pitch;
        p.inventory.currentItem = Math.max(0, Math.min(8, act.hotbar));
        p.setSprinting(act.sprint && act.forward > 0 && !act.sneak);

        bot.keys.forward = act.forward;
        bot.keys.strafe = act.strafe;
        bot.keys.jump = act.jump;
        bot.keys.sneak = act.sneak;

        if (st.ticksRemaining == st.totalChunkTicks) {
            if (act.attack) {
                st.chunkAttempted = true;
                if (performAttack(bot)) st.chunkSucceeded = true;
            }
            if (act.use) {
                st.chunkAttempted = true;
                if (performUse(bot)) st.chunkSucceeded = true;
            }
        }
    }

    private static boolean performAttack(Bot bot) {
        EntityPlayerMP p = bot.entity;
        World w = p.world;
        p.swingArm(EnumHand.MAIN_HAND);
        Vec3d eye = new Vec3d(p.posX, p.posY + p.getEyeHeight(), p.posZ);
        Vec3d look = p.getLookVec();
        // Deflect incoming Ghast/Blaze fireballs within 4.5m in front
        AxisAlignedBB fbBox = p.getEntityBoundingBox().expand(look.x * 4.5, look.y * 4.5, look.z * 4.5).grow(1.2);
        List<EntityFireball> fbs = w.getEntitiesWithinAABB(EntityFireball.class, fbBox, fb -> fb.isEntityAlive() && fb.shootingEntity != p);
        for (EntityFireball fb : fbs) {
            Vec3d to = new Vec3d(fb.posX - eye.x, fb.posY - eye.y, fb.posZ - eye.z).normalize();
            if (to.dotProduct(look) > 0.45) {
                p.attackTargetEntityWithCurrentItem(fb);
                return true;
            }
        }
        AxisAlignedBB box = p.getEntityBoundingBox().expand(look.x * 3.5, look.y * 3.5, look.z * 3.5).grow(1.0);
        List<EntityLivingBase> mobs = w.getEntitiesWithinAABB(EntityLivingBase.class, box, e -> e != p && e.isEntityAlive());
        EntityLivingBase best = null;
        double bestD = Double.MAX_VALUE;
        for (EntityLivingBase le : mobs) {
            Vec3d to = new Vec3d(le.posX - eye.x, (le.posY + le.getEyeHeight() * 0.6) - eye.y, le.posZ - eye.z).normalize();
            if (to.dotProduct(look) > 0.55) {
                double d = p.getDistanceSq(le);
                if (d < bestD) { bestD = d; best = le; }
            }
        }
        if (best != null) {
            p.attackTargetEntityWithCurrentItem(best);
            return true;
        }
        Vec3d end = eye.add(look.scale(4.5));
        BlockPos endPos = new BlockPos(end.x, end.y, end.z);
        if (!w.isBlockLoaded(endPos)) return false;
        RayTraceResult rtr = w.rayTraceBlocks(eye, end, false, true, false);
        if (rtr != null && rtr.typeOfHit == RayTraceResult.Type.BLOCK) {
            BlockPos bp = rtr.getBlockPos();
            if (w.isBlockLoaded(bp) && Protection.canBotBreak(bot, bp)) {
                IBlockState bs = w.getBlockState(bp);
                float hard = bs.getBlockHardness(w, bp);
                if (!bs.getBlock().isAir(bs, w, bp) && hard >= 0f && hard <= 25f) {
                    return w.destroyBlock(bp, true);
                }
            }
        }
        return false;
    }

    private static boolean performUse(Bot bot) {
        EntityPlayerMP p = bot.entity;
        World w = p.world;
        ItemStack held = p.getHeldItemMainhand();
        if (held.isEmpty()) return false;
        if (held.getItem() instanceof ItemFood && (p.getHealth() < p.getMaxHealth() - 1f || p.getFoodStats().needFood())) {
            ItemFood food = (ItemFood) held.getItem();
            p.heal(Math.max(2f, food.getHealAmount(held) * 0.5f));
            p.getFoodStats().addStats(food, held);
            held.shrink(1);
            return true;
        }
        if (held.getItem() instanceof ItemBlock) {
            Vec3d eye = new Vec3d(p.posX, p.posY + p.getEyeHeight(), p.posZ);
            Vec3d end = eye.add(p.getLookVec().scale(4.0));
            if (!w.isBlockLoaded(new BlockPos(end.x, end.y, end.z))) return false;
            RayTraceResult rtr = w.rayTraceBlocks(eye, end, false, true, false);
            if (rtr != null && rtr.typeOfHit == RayTraceResult.Type.BLOCK) {
                BlockPos place = rtr.getBlockPos().offset(rtr.sideHit);
                if (w.isBlockLoaded(place) && w.getBlockState(place).getMaterial().isReplaceable()
                        && Protection.canBotPlace(bot, place)) {
                    Block blk = ((ItemBlock) held.getItem()).getBlock();
                    w.setBlockState(place, blk.getDefaultState(), 3);
                    held.shrink(1);
                    return true;
                }
            }
        }
        return false;
    }

    private static String buildObservation(Bot bot, State st) {
        EntityPlayerMP p = bot.entity;
        World w = p.world;
        BlockPos feet = new BlockPos(MathHelper.floor(p.posX), MathHelper.floor(p.posY + 0.01), MathHelper.floor(p.posZ));
        float yaw = MathHelper.wrapDegrees(p.rotationYaw);
        float pitch = MathHelper.clamp(p.rotationPitch, -90f, 90f);
        String goal = (bot.plan != null && bot.plan.label != null) ? bot.plan.label : (bot.task != null ? bot.task.describe() : "survive_gather");

        StringBuilder sb = new StringBuilder(640);
        sb.append("SELF pos=").append(feet.getX()).append(',').append(feet.getY()).append(',').append(feet.getZ())
                .append(" yaw=").append((int) yaw).append(" pitch=").append((int) pitch)
                .append(" hp=").append((int) p.getHealth()).append("/20")
                .append(" food=").append(p.getFoodStats().getFoodLevel())
                .append(" ground=").append(p.onGround ? 1 : 0)
                .append(" water=").append(p.isInWater() ? 1 : 0)
                .append(" slot=").append(p.inventory.currentItem)
                .append(" held=").append(shortItem(p.getHeldItemMainhand()))
                .append(" goal=").append(goal)
                .append(" last_r=").append(String.format(Locale.ROOT, "%.2f", st.lastReward))
                .append("(").append(st.lastOutcome).append(")\n");

        // LOOK raycast
        Vec3d eye = new Vec3d(p.posX, p.posY + p.getEyeHeight(), p.posZ);
        Vec3d end = eye.add(p.getLookVec().scale(5.0));
        String lookStr = "air";
        if (w.isBlockLoaded(new BlockPos(end.x, end.y, end.z))) {
            RayTraceResult rtr = w.rayTraceBlocks(eye, end, false, true, false);
            if (rtr != null && rtr.typeOfHit == RayTraceResult.Type.BLOCK && w.isBlockLoaded(rtr.getBlockPos())) {
                ResourceLocation rl = Block.REGISTRY.getNameForObject(w.getBlockState(rtr.getBlockPos()).getBlock());
                lookStr = (rl != null ? rl.getPath() : "block") + "@" + String.format(Locale.ROOT, "%.1f", eye.distanceTo(rtr.hitVec));
            }
        }
        sb.append("LOOK ").append(lookStr).append('\n');
        sb.append("NEXT: ").append(goal).append('\n');

        if (!st.recentHistory.isEmpty()) {
            sb.append("HIST: ");
            int idx = 0;
            for (String h : st.recentHistory) {
                if (idx++ > 0) sb.append(" | ");
                sb.append(h);
            }
            if (st.consecutiveFails >= 2) sb.append(" !STUCK(turn>=45d&move)");
            sb.append('\n');
        }

        // 5x3x5 local egocentric voxel grid
        double yawRad = Math.toRadians(yaw);
        double fwdX = -Math.sin(yawRad), fwdZ = Math.cos(yawRad);
        double rightX = -fwdZ, rightZ = fwdX;
        BlockPos.MutableBlockPos cur = new BlockPos.MutableBlockPos();
        sb.append("VOXELS(F+2..F-2 x R-2..R+2):\n");
        String[] layers = {"Y-1:", "Y+0:", "Y+1:"};
        for (int ly = -1; ly <= 1; ly++) {
            sb.append(layers[ly + 1]);
            for (int f = 2; f >= -2; f--) {
                if (f < 2) sb.append('/');
                for (int r = -2; r <= 2; r++) {
                    cur.setPos(feet.getX() + (int) Math.round(fwdX * f + rightX * r),
                            feet.getY() + ly,
                            feet.getZ() + (int) Math.round(fwdZ * f + rightZ * r));
                    if (!w.isBlockLoaded(cur)) sb.append('?');
                    else sb.append(classifyBlock(w, cur, w.getBlockState(cur)));
                }
            }
            sb.append('\n');
        }

        // Compass targets within radius 10 (loaded chunks only)
        String tgts = scanTargets(w, p, feet, yaw);
        if (!tgts.isEmpty()) sb.append("TARGETS:").append(tgts).append('\n');

        // Smart variable threat radar (incoming fireballs <=28m, melee 8m, ranged 16m, bosses 32m, Ghast/Blaze/Dragon artillery up to 64-100m with LOS)
        double scanR = Math.max(14.0, Math.min(80.0, BotConfig.microAiLongRange));
        AxisAlignedBB box = new AxisAlignedBB(feet).grow(scanR, Math.min(36.0, Math.max(12.0, scanR * 0.5)), scanR);
        List<Entity> near = w.getEntitiesInAABBexcluding(p, box, e -> {
            if (!e.isEntityAlive()) return false;
            if (isIncomingProjectile(p, e)) return true;
            if (e instanceof EntityItem) return e.getDistanceSq(p) <= 14.0 * 14.0;
            if (e instanceof EntityLivingBase) {
                EntityLivingBase le = (EntityLivingBase) e;
                if (le instanceof IMob || isBoss(le)) return isThreatInRange(p, le);
                return e.getDistanceSq(p) <= 14.0 * 14.0;
            }
            return false;
        });
        Collections.sort(near, Comparator.comparingDouble(e -> {
            double d = e.getDistanceSq(p);
            if (isIncomingProjectile(p, e)) return d * 0.05;
            if (e instanceof EntityLivingBase && (isBoss((EntityLivingBase) e) || isLongRange((EntityLivingBase) e))) return d * 0.25;
            return d;
        }));
        sb.append("ENTITIES:");
        if (near.isEmpty()) sb.append(" none");
        else {
            int n = 0;
            for (Entity e : near) {
                if (n++ >= 6) break;
                double ex = e.posX - p.posX, ez = e.posZ - p.posZ;
                double d = Math.hypot(ex, ez);
                int rel = (int) MathHelper.wrapDegrees((float) (Math.toDegrees(Math.atan2(-ex, ez)) - yaw));
                String tag = (isIncomingProjectile(p, e) || (e instanceof EntityLivingBase && (isBoss((EntityLivingBase) e) || isLongRange((EntityLivingBase) e))))
                        ? "!!"
                        : ((e instanceof IMob) ? "!" : (e instanceof EntityItem ? "$" : ""));
                String nm = (e instanceof EntityItem) ? ("drop:" + shortItem(((EntityItem) e).getItem())) : e.getName().toLowerCase(Locale.ROOT);
                sb.append(' ').append(tag).append(nm).append('@').append(String.format(Locale.ROOT, "%.1f", d)).append('(').append(rel).append("d)");
            }
        }
        sb.append('\n');

        sb.append("HOTBAR:");
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.inventory.getStackInSlot(i);
            if (!s.isEmpty()) sb.append(' ').append(i).append(':').append(s.getCount()).append('x').append(shortItem(s));
        }
        return sb.toString();
    }

    private static String scanTargets(World w, EntityPlayerMP p, BlockPos feet, float yaw) {
        BlockPos.MutableBlockPos cur = new BlockPos.MutableBlockPos();
        BlockPos bestLog = null, bestOre = null, bestMach = null;
        String logNm = "", oreNm = "", machNm = "";
        double dLog = Double.MAX_VALUE, dOre = Double.MAX_VALUE, dMach = Double.MAX_VALUE;
        for (int dy = -2; dy <= 3; dy++) {
            for (int dx = -10; dx <= 10; dx++) {
                int step = Math.abs(dx) > 6 ? 2 : 1;
                for (int dz = -10; dz <= 10; dz += step) {
                    if (dx == 0 && dz == 0 && dy == 0) continue;
                    cur.setPos(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz);
                    if (!w.isBlockLoaded(cur)) continue;
                    IBlockState bs = w.getBlockState(cur);
                    char c = classifyBlock(w, cur, bs);
                    if (c != 'T' && c != 'O' && c != 'M') continue;
                    double d2 = dx * dx + dy * dy + dz * dz;
                    ResourceLocation rl = Block.REGISTRY.getNameForObject(bs.getBlock());
                    String nm = rl != null ? rl.getPath() : "block";
                    if (c == 'T' && d2 < dLog) { dLog = d2; bestLog = cur.toImmutable(); logNm = nm; }
                    else if (c == 'O' && d2 < dOre) { dOre = d2; bestOre = cur.toImmutable(); oreNm = nm; }
                    else if (c == 'M' && d2 < dMach) { dMach = d2; bestMach = cur.toImmutable(); machNm = nm; }
                }
            }
        }
        StringBuilder out = new StringBuilder(96);
        if (bestLog != null) out.append(bearing(logNm, p, bestLog, yaw, Math.sqrt(dLog)));
        if (bestOre != null) out.append(bearing(oreNm, p, bestOre, yaw, Math.sqrt(dOre)));
        if (bestMach != null) out.append(bearing(machNm, p, bestMach, yaw, Math.sqrt(dMach)));
        return out.toString();
    }

    private static String bearing(String name, EntityPlayerMP p, BlockPos pos, float yaw, double dist) {
        double ex = (pos.getX() + 0.5) - p.posX, ez = (pos.getZ() + 0.5) - p.posZ;
        int rel = (int) MathHelper.wrapDegrees((float) (Math.toDegrees(Math.atan2(-ex, ez)) - yaw));
        return " " + name + "@" + String.format(Locale.ROOT, "%.1f", dist) + "m(" + (rel >= 0 ? "+" : "") + rel + "d)";
    }

    private static char classifyBlock(World w, BlockPos pos, IBlockState bs) {
        Block blk = bs.getBlock();
        if (blk.isAir(bs, w, pos)) return '.';
        if (blk == Blocks.LAVA || blk == Blocks.FLOWING_LAVA) return 'L';
        if (blk == Blocks.WATER || blk == Blocks.FLOWING_WATER) return 'W';
        if (blk == Blocks.FIRE || blk == Blocks.CACTUS || blk == Blocks.MAGMA) return 'H';
        if (blk.isWood(w, pos)) return 'T';
        ResourceLocation rl = Block.REGISTRY.getNameForObject(blk);
        if (rl != null) {
            String path = rl.getPath();
            if (path.contains("ore")) return 'O';
            if (path.contains("chest") || path.contains("furnace") || path.contains("crafting_table") || path.contains("machine") || path.contains("generator")) return 'M';
        }
        return bs.getMaterial().blocksMovement() ? '#' : '.';
    }

    private static String shortItem(ItemStack st) {
        if (st == null || st.isEmpty()) return "hand";
        ResourceLocation rl = st.getItem().getRegistryName();
        return rl != null ? rl.getPath() : "item";
    }

    private static int totalItems(EntityPlayerMP p) {
        int n = 0;
        for (ItemStack s : p.inventory.mainInventory) if (!s.isEmpty()) n += s.getCount();
        return n;
    }

    private static MotorAction queryOllama(String endpointUrl, String model, String botName, String obs, double temperature) {
        HttpURLConnection conn = null;
        try {
            JsonObject payload = new JsonObject();
            payload.addProperty("model", model);
            payload.addProperty("stream", false);
            payload.addProperty("think", false);
            payload.addProperty("keep_alive", "30m");
            JsonArray msgs = new JsonArray();
            JsonObject sys = new JsonObject();
            sys.addProperty("role", "system");
            sys.addProperty("content", SYSTEM_PROMPT + "\nAgent=" + botName);
            msgs.add(sys);
            JsonObject usr = new JsonObject();
            usr.addProperty("role", "user");
            usr.addProperty("content", obs);
            msgs.add(usr);
            payload.add("messages", msgs);
            payload.add("format", new JsonParser().parse(SCHEMA_JSON));
            JsonObject opts = new JsonObject();
            opts.addProperty("temperature", temperature);
            opts.addProperty("num_predict", 180);
            opts.addProperty("num_ctx", 2048);
            payload.add("options", opts);

            conn = (HttpURLConnection) new URL(endpointUrl).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(8000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) { os.write(body); }
            if (conn.getResponseCode() != 200) return null;
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            try (InputStream is = conn.getInputStream()) {
                int r;
                while ((r = is.read(buf)) > 0) baos.write(buf, 0, r);
            }
            return parseAction(new String(baos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            TekkitBots.LOG.debug("PureAI query skipped ({}): {}", model, e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static MotorAction parseAction(String body) {
        try {
            JsonObject root = new JsonParser().parse(body).getAsJsonObject();
            String content = root.has("message") ? root.getAsJsonObject("message").get("content").getAsString() : body;
            content = THINK_BLOCK.matcher(content).replaceAll("").trim();
            int f = content.indexOf('{'), l = content.lastIndexOf('}');
            if (f >= 0 && l > f) content = content.substring(f, l + 1);
            JsonObject o = new JsonParser().parse(content).getAsJsonObject();
            int fwd = Math.max(-1, Math.min(1, getInt(o, "forward", 0)));
            int str = Math.max(-1, Math.min(1, getInt(o, "strafe", 0)));
            float dyaw = MathHelper.clamp(getFloat(o, "dyaw", 0f), -90f, 90f);
            float dpitch = MathHelper.clamp(getFloat(o, "dpitch", 0f), -45f, 45f);
            boolean jmp = getBool(o, "jump", false);
            boolean snk = getBool(o, "sneak", false);
            boolean spr = getBool(o, "sprint", false) && !snk;
            boolean atk = getBool(o, "attack", false);
            boolean use = getBool(o, "use", false);
            if (spr && fwd == 0 && str == 0 && !atk && !use) fwd = 1;
            int hb = Math.max(0, Math.min(8, getInt(o, "hotbar", 0)));
            int dur = Math.max(4, Math.min(20, getInt(o, "duration_ticks", 10)));
            String say = o.has("say") && o.get("say").isJsonPrimitive() ? o.get("say").getAsString() : "";
            return new MotorAction(fwd, str, dyaw, dpitch, jmp, snk, spr, atk, use, hb, dur, say);
        } catch (Exception e) {
            return null;
        }
    }

    private static int getInt(JsonObject o, String k, int d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : d; }
    private static float getFloat(JsonObject o, String k, float d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsFloat() : d; }
    private static boolean getBool(JsonObject o, String k, boolean d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : d; }
}
