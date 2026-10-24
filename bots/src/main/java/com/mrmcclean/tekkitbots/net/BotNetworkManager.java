package com.mrmcclean.tekkitbots.net;

import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.util.text.ITextComponent;

/**
 * A bot's "connection": a real NetworkManager on a netty channel that goes nowhere. Mods that look at a player's
 * channel find one (with no Forge handshake on it, so mod packets aren't sent to bots at all); vanilla packets are
 * dropped here.
 */
public class BotNetworkManager extends NetworkManager {
    private final EmbeddedChannel channel;

    public BotNetworkManager() {
        super(EnumPacketDirection.SERVERBOUND);
        channel = new EmbeddedChannel(this); // channelActive: this manager now has a channel
    }

    @Override public void sendPacket(Packet<?> packetIn) {}

    @Override public void sendPacket(Packet<?> packetIn, GenericFutureListener<? extends Future<? super Void>> listener,
                                     GenericFutureListener<? extends Future<? super Void>>... listeners) {}

    @Override public void closeChannel(ITextComponent message) {}

    @Override public boolean isChannelOpen() { return true; }

    @Override public void processReceivedPackets() {}

    @Override public void disableAutoRead() {}

    @Override public void handleDisconnection() {}

    /** Drops whatever reached the channel (nothing should). */
    public void drain() {
        Object o;
        while ((o = channel.readOutbound()) != null) io.netty.util.ReferenceCountUtil.release(o);
    }
}
