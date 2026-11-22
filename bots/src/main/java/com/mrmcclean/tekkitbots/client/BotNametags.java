package com.mrmcclean.tekkitbots.client;

import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.Locale;

/**
 * Names over the bots (BotConfig.nametags, on by default; /bot nametags off). Bots are players, so the game already
 * draws their name tags like anyone's; switched off, a bot's tag is left out (other players' stay).
 */
public final class BotNametags {
    private BotNametags() {}

    /** Bot name tags drawn so far (the bot test checks the switch with it). */
    public static int tagsDrawn;

    public static void install() { MinecraftForge.EVENT_BUS.register(new BotNametags()); }

    static boolean isBot(EntityLivingBase e) {
        if (!(e instanceof EntityPlayer)) return false;
        String n = e.getName().toLowerCase(Locale.ROOT);
        try { for (com.mrmcclean.tekkitbots.Bot b : BotManager.INSTANCE.all()) if (b.name.toLowerCase(Locale.ROOT).equals(n)) return true; } catch (Throwable ignored) {}
        return BotConfig.hasName(n);
    }

    @SubscribeEvent
    public void tag(RenderLivingEvent.Specials.Pre<EntityLivingBase> e) {
        if (!isBot(e.getEntity())) return;
        if (!BotConfig.nametags) e.setCanceled(true);
        else tagsDrawn++;
    }
}
