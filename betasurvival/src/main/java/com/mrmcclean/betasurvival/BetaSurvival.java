package com.mrmcclean.betasurvival;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.util.FoodStats;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Beta 1.7.3's survival rules on Minecraft 1.12.2 (for Tekkit SMP): no sprinting, no hunger bar, food heals at once
 * (as much as it would have filled), and no healing over time. On by default, per world (Rules: the betaSurvival
 * gamerule). Each one can be switched off in
 * config/betasurvival.cfg (or Mods > Beta Survival > Config). On a server the server's settings decide; install the
 * mod on clients too so the food bar is hidden and sprinting doesn't flicker.
 */
@Mod(modid = BetaSurvival.MOD_ID, name = "Beta Survival", version = "2.0.0", acceptableRemoteVersions = "*")
public class BetaSurvival {
    public static final String MOD_ID = "betasurvival";
    public static final Logger LOG = LogManager.getLogger("Beta Survival");

    /** Food level kept for everyone: low enough that 1.12 never heals by itself (it needs 18), high enough to never starve. */
    static final int KEPT_FOOD = 17;

    @Config(modid = MOD_ID, name = MOD_ID)
    public static class Settings {
        @Config.Comment({"Beta survival in new worlds: on by default. Each world keeps its own choice in the gamerule",
                "betaSurvival (/gamerule betaSurvival false turns it off there); the Create World screen has a button for it."})
        public static boolean enabledByDefault = true;
        @Config.Comment("No sprinting, as in Beta.")
        public static boolean noSprinting = true;
        @Config.Comment("No hunger: the food bar is hidden and never goes down, and you never starve.")
        public static boolean noHunger = true;
        @Config.Comment("Eating heals at once, as much as the food would have filled the bar (cooked porkchop: 4 hearts).")
        public static boolean foodHeals = true;
        @Config.Comment("Eating takes no time (Beta has no eating animation).")
        public static boolean instantEating = true;
        @Config.Comment("No healing over time in survival, as in Beta (only food, potions and mods heal).")
        public static boolean noNaturalHealing = true;
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new Rules());
        MinecraftForge.EVENT_BUS.register(new Combat());
        Rules.network();
        LOG.info("Beta survival rules: sprint {}, hunger {}, food heals {}, instant eating {}, natural healing {}",
                Settings.noSprinting ? "off" : "on", Settings.noHunger ? "off" : "on", Settings.foodHeals ? "on" : "off",
                Settings.instantEating ? "on" : "off", Settings.noNaturalHealing ? "off" : "on");
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent e) {
        if (Boolean.getBoolean("betasurvival.selftest"))
            SelfTest.run(net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance(), this);
    }

    @SubscribeEvent
    public void configChanged(ConfigChangedEvent.OnConfigChangedEvent e) {
        if (MOD_ID.equals(e.getModID())) ConfigManager.sync(MOD_ID, Config.Type.INSTANCE);
    }

    @SubscribeEvent
    public void playerTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.START || !Rules.on(e.player.world)) return;
        EntityPlayer p = e.player;
        if (Settings.noSprinting && p.isSprinting()) p.setSprinting(false);
        if (p.world.isRemote || p.capabilities.isCreativeMode) return;
        if (Settings.noHunger || Settings.noNaturalHealing) keepFood(p.getFoodStats());
    }

    /**
     * The food level is held where 1.12 neither heals (18 and up, or a full bar with saturation) nor starves, nor
     * stops sprinting on its own; exhaustion and saturation are kept at zero so nothing drains or tops up.
     */
    private static void keepFood(FoodStats f) {
        if (f.getFoodLevel() != KEPT_FOOD) f.setFoodLevel(KEPT_FOOD);
        try {
            ObfuscationReflectionHelper.setPrivateValue(FoodStats.class, f, 0f, "field_75125_b"); // foodSaturationLevel
            ObfuscationReflectionHelper.setPrivateValue(FoodStats.class, f, 0f, "field_75126_c"); // foodExhaustionLevel
        } catch (Throwable ignored) {}
    }

    @SubscribeEvent
    public void eatStart(LivingEntityUseItemEvent.Start e) {
        if (Settings.instantEating && e.getEntityLiving() instanceof EntityPlayer && e.getItem().getItem() instanceof ItemFood
                && Rules.on(e.getEntityLiving().world)) e.setDuration(1);
    }

    @SubscribeEvent
    public void eaten(LivingEntityUseItemEvent.Finish e) {
        if (!Settings.foodHeals || !(e.getEntityLiving() instanceof EntityPlayer) || !Rules.on(e.getEntityLiving().world)) return;
        EntityPlayer p = (EntityPlayer) e.getEntityLiving();
        ItemStack s = e.getItem();
        if (p.world.isRemote || !(s.getItem() instanceof ItemFood)) return;
        int heal = ((ItemFood) s.getItem()).getHealAmount(s);
        if (heal > 0) p.heal(heal);
    }
}
