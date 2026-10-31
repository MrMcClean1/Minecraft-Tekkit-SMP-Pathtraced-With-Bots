package com.mrmcclean.betasurvival;

import com.mojang.authlib.GameProfile;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.FoodStats;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.UUID;

/** -Dbetasurvival.selftest=true on a server: checks the rules on a stand-in player, logs PASS / FAIL, stops the server. */
final class SelfTest {
    private SelfTest() {}

    static int passed, failed;

    private static void check(boolean ok, String what) {
        if (ok) passed++; else failed++;
        BetaSurvival.LOG.info("Self test: {} {}", ok ? "PASS" : "FAIL", what);
    }

    private static boolean ran;

    static void run(MinecraftServer server, BetaSurvival mod) {
        if (ran) return; // once a game (the full test opens more than one world)
        ran = true;
        WorldServer w = server.getWorld(0);
        FakePlayer p = new FakePlayer(w, new GameProfile(UUID.randomUUID(), "BetaSurvivalTest"));
        p.setPosition(0, 100, 0);
        FoodStats f = p.getFoodStats();
        String keepS = w.getGameRules().getString(Rules.GAMERULE), keepC = w.getGameRules().getString(Combat.GAMERULE);
        w.getGameRules().setOrCreateGameRule(Rules.GAMERULE, "true");
        w.getGameRules().setOrCreateGameRule(Combat.GAMERULE, "true");
        check(w.getGameRules().hasRule(Rules.GAMERULE) && Rules.on(w), "gamerule betaSurvival set and on");
        // hunger held
        f.setFoodLevel(3);
        mod.playerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.START, p));
        float sat = ObfuscationReflectionHelper.getPrivateValue(FoodStats.class, f, "field_75125_b");
        check(f.getFoodLevel() == BetaSurvival.KEPT_FOOD && sat == 0f, "food held at " + BetaSurvival.KEPT_FOOD + ", no saturation (got " + f.getFoodLevel() + ", " + sat + ")");
        // sprinting stopped
        p.setSprinting(true);
        mod.playerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.START, p));
        check(!p.isSprinting(), "sprinting stopped");
        // no natural healing: 1.12's food update for 400 ticks at the kept level
        p.setHealth(10f);
        for (int i = 0; i < 400; i++) { mod.playerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.START, p)); f.onUpdate(p); }
        check(p.getHealth() == 10f, "no healing over 20 s (health " + p.getHealth() + " of 10)");
        check(p.getFoodStats().getFoodLevel() > 0, "never starves");
        // food heals at once
        ItemStack pork = new ItemStack(Items.COOKED_PORKCHOP);
        LivingEntityUseItemEvent.Start start = new LivingEntityUseItemEvent.Start(p, pork, 32);
        mod.eatStart(start);
        check(start.getDuration() == 1, "eating takes no time (duration " + start.getDuration() + ")");
        mod.eaten(new LivingEntityUseItemEvent.Finish(p, pork, 0, pork));
        check(p.getHealth() == 18f, "cooked porkchop heals 4 hearts (health " + p.getHealth() + ", expected 18)");
        // off in this world: 1.12's own rules again
        w.getGameRules().setOrCreateGameRule(Rules.GAMERULE, "false");
        f.setFoodLevel(3);
        p.setSprinting(true);
        mod.playerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.START, p));
        check(f.getFoodLevel() == 3 && p.isSprinting(), "with the gamerule off, hunger and sprinting are 1.12's (food " + f.getFoodLevel() + ")");
        w.getGameRules().setOrCreateGameRule(Rules.GAMERULE, "true");
        // Beta combat
        Combat c = new Combat();
        check(w.getGameRules().hasRule(Combat.GAMERULE) && Combat.on(w), "gamerule betaCombat set and on");
        p.ticksExisted = 0;
        c.playerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.START, p));
        net.minecraft.entity.ai.attributes.IAttributeInstance speed = p.getEntityAttribute(net.minecraft.entity.SharedMonsterAttributes.ATTACK_SPEED);
        check(speed.getModifier(Combat.NO_COOLDOWN) != null && p.getCooldownPeriod() <= 1f, "no attack cooldown (period " + p.getCooldownPeriod() + ")");
        net.minecraftforge.event.entity.player.CriticalHitEvent crit = new net.minecraftforge.event.entity.player.CriticalHitEvent(p, p, 1.5f, true);
        c.crit(crit);
        check(crit.getResult() == net.minecraftforge.fml.common.eventhandler.Event.Result.DENY, "critical hits off");
        w.getGameRules().setOrCreateGameRule(Combat.GAMERULE, "false");
        c.playerTick(new TickEvent.PlayerTickEvent(TickEvent.Phase.START, p));
        check(speed.getModifier(Combat.NO_COOLDOWN) == null, "with betaCombat off, the 1.9 cooldown is back");
        if (!keepS.isEmpty()) w.getGameRules().setOrCreateGameRule(Rules.GAMERULE, keepS);
        if (!keepC.isEmpty()) w.getGameRules().setOrCreateGameRule(Combat.GAMERULE, keepC);
        BetaSurvival.LOG.info("Self test finished: passed {}, failed {}", passed, failed);
        if (server.isDedicatedServer()) server.initiateShutdown(); // in single player (the full test run) the game goes on
    }
}
