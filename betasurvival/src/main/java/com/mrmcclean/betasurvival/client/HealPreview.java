package com.mrmcclean.betasurvival.client;

import com.mrmcclean.betasurvival.BetaSurvival;
import com.mrmcclean.betasurvival.Rules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;

/**
 * While you hold food, the hearts it would give back flash on your health bar (as AppleSkin and the Beta pack's
 * Apple Slices do), with Beta survival on: food heals there instead of filling a food bar.
 */
@Mod.EventBusSubscriber(modid = BetaSurvival.MOD_ID, value = Side.CLIENT)
public final class HealPreview {
    private HealPreview() {}

    /** Drawn right after the health bar, before anything else moves the rows. */
    @SubscribeEvent
    public static void overlay(RenderGameOverlayEvent.Pre e) {
        if (e.getType() != RenderGameOverlayEvent.ElementType.HEALTH) return;
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer p = mc.player;
        if (p == null || mc.playerController == null || !mc.playerController.shouldDrawHUD()) return;
        if (!BetaSurvival.Settings.foodHeals || !Rules.on(p.world)) return;
        int heal = healOf(p.getHeldItemMainhand());
        if (heal <= 0) heal = healOf(p.getHeldItemOffhand());
        if (heal <= 0) return;
        float health = p.getHealth(), max = p.getMaxHealth();
        int now = MathHelper.ceil(health), after = Math.min(MathHelper.ceil(max), now + heal);
        if (after <= now) return;
        ScaledResolution r = e.getResolution();
        int left = r.getScaledWidth() / 2 - 91, top = r.getScaledHeight() - 39;
        float absorb = p.getAbsorptionAmount();
        int rows = MathHelper.ceil((max + absorb) / 2f / 10f), rowHeight = Math.max(10 - (rows - 2), 3);
        float alpha = 0.35f + 0.45f * (MathHelper.sin((mc.world.getTotalWorldTime() + e.getPartialTicks()) * 0.25f) * 0.5f + 0.5f);
        mc.getTextureManager().bindTexture(Gui.ICONS);
        GlStateManager.enableBlend();
        GlStateManager.color(1f, 1f, 1f, alpha);
        for (int heart = now / 2; heart * 2 < after; heart++) {
            int x = left + heart % 10 * 8, y = top - heart / 10 * rowHeight;
            boolean half = heart * 2 + 1 == after; // the food ends half way through this heart
            mc.ingameGUI.drawTexturedModalRect(x, y, half ? 61 : 52, 0, 9, 9);
        }
        GlStateManager.color(1f, 1f, 1f, 1f);
    }

    private static int healOf(ItemStack s) {
        return s != null && !s.isEmpty() && s.getItem() instanceof ItemFood ? ((ItemFood) s.getItem()).getHealAmount(s) : 0;
    }
}
