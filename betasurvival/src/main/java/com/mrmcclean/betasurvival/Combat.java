package com.mrmcclean.betasurvival;

import net.minecraft.entity.Entity;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraftforge.common.config.Config;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.CriticalHitEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Beta 1.7.3 combat on 1.12.2, on by default, per world (gamerule betaCombat; the config's combatByDefault for
 * new worlds): no attack cooldown (swing as fast as you click, full damage every hit), no sweep attacks, no
 * critical hits (they came in Beta 1.8), and Beta's knockback. Each is its own setting. Bots get the same rules,
 * since they're players.
 */
public final class Combat {
    public static final String GAMERULE = "betaCombat";
    static final UUID NO_COOLDOWN = UUID.fromString("5e0b3a7a-8f1c-4d2b-9c7e-3b1a0c1f2d01");

    @Config(modid = BetaSurvival.MOD_ID, name = BetaSurvival.MOD_ID + "_combat")
    public static class Settings {
        @Config.Comment({"Beta combat in new worlds: on by default. Each world keeps its own choice in the gamerule betaCombat",
                "(/gamerule betaCombat false turns it off there)."})
        public static boolean combatByDefault = true;
        @Config.Comment("No attack cooldown: every hit does full damage however fast you click, as in Beta.")
        public static boolean noAttackCooldown = true;
        @Config.Comment("No sweep attacks: a sword hits only what you aim at.")
        public static boolean noSweep = true;
        @Config.Comment("No critical hits (Beta 1.7.3 had none; they came in Beta 1.8).")
        public static boolean noCriticalHits = true;
        @Config.Comment("Beta's knockback: the same push every hit, no extra from sprinting.")
        public static boolean betaKnockback = true;
    }

    public static boolean on(World w) {
        if (w == null) return false;
        GameRules r = w.getGameRules();
        return !r.hasRule(GAMERULE) || r.getBoolean(GAMERULE);
    }

    @SubscribeEvent
    public void worldLoad(WorldEvent.Load e) {
        if (e.getWorld().isRemote || e.getWorld().provider.getDimension() != 0) return;
        GameRules r = e.getWorld().getGameRules();
        if (!r.hasRule(GAMERULE)) {
            boolean on = Rules.nextCombat != null ? Rules.nextCombat : Settings.combatByDefault;
            r.addGameRule(GAMERULE, Boolean.toString(on), GameRules.ValueType.BOOLEAN_VALUE);
            BetaSurvival.LOG.info("Beta combat {} in this world (gamerule {})", on ? "on" : "off", GAMERULE);
        }
        Rules.nextCombat = null;
    }

    /** Attack speed so high the cooldown is always full; taken off again when the rule is off. */
    @SubscribeEvent
    public void playerTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.START || e.player.world.isRemote || e.player.ticksExisted % 20 != 0) return;
        IAttributeInstance speed = e.player.getEntityAttribute(SharedMonsterAttributes.ATTACK_SPEED);
        if (speed == null) return;
        boolean want = Settings.noAttackCooldown && on(e.player.world);
        boolean has = speed.getModifier(NO_COOLDOWN) != null;
        if (want && !has) speed.applyModifier(new AttributeModifier(NO_COOLDOWN, "Beta combat: no cooldown", 1024, 0));
        else if (!want && has) speed.removeModifier(NO_COOLDOWN);
    }

    // ---- sweeps: the one entity the player swung at is the only one that may be hit by that swing ----
    private final Map<EntityPlayer, Entity> target = new WeakHashMap<>();
    private final Map<EntityPlayer, Long> targetTick = new WeakHashMap<>();

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void attack(AttackEntityEvent e) {
        target.put(e.getEntityPlayer(), e.getTarget());
        targetTick.put(e.getEntityPlayer(), e.getEntityPlayer().world.getTotalWorldTime());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void hurt(LivingAttackEvent e) {
        if (!Settings.noSweep || e.getEntityLiving().world.isRemote) return;
        if (!(e.getSource().getImmediateSource() instanceof EntityPlayer) || !"player".equals(e.getSource().getDamageType())) return;
        EntityPlayer p = (EntityPlayer) e.getSource().getImmediateSource();
        if (!on(p.world)) return;
        Long t = targetTick.get(p);
        if (t == null || t != p.world.getTotalWorldTime()) return;
        if (target.get(p) != e.getEntityLiving()) e.setCanceled(true); // a sweep's side hit
    }

    @SubscribeEvent
    public void crit(CriticalHitEvent e) {
        if (Settings.noCriticalHits && on(e.getEntityPlayer().world) && e.isVanillaCritical()) { e.setResult(Event.Result.DENY); e.setDamageModifier(1f); }
    }

    @SubscribeEvent
    public void knockback(LivingKnockBackEvent e) {
        if (!Settings.betaKnockback || !(e.getAttacker() instanceof EntityPlayer) || !on(e.getAttacker().world)) return;
        // 1.12 adds strength for sprinting and the Knockback enchantment; Beta pushed the same every time (0.4)
        if (e.getStrength() > 0.4f && e.getAttacker().isSprinting()) e.setStrength(0.4f);
    }
}
