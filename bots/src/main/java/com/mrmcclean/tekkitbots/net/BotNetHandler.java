package com.mrmcclean.tekkitbots.net;

import com.mrmcclean.tekkitbots.BotManager;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.ITextComponent;

/** A bot's side of the play connection: packets to it go nowhere, and a kick removes the bot. */
public class BotNetHandler extends NetHandlerPlayServer {
    public BotNetHandler(MinecraftServer server, BotNetworkManager manager, EntityPlayerMP player) {
        super(server, manager, player);
    }

    @Override public void sendPacket(Packet<?> packetIn) {}

    @Override public void update() {}

    @Override public void disconnect(ITextComponent reason) {
        BotManager.INSTANCE.kicked(this.player, reason);
    }
}
