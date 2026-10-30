package com.mrmcclean.betasurvival;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

/**
 * Whether Beta survival is on in a world: the gamerule betaSurvival, set when the world is first loaded from the
 * Create World button (or the config default), changeable later with /gamerule. The server tells each client (it
 * hides the food bar and the sprint key, and shows the heal preview only when it's on).
 */
public final class Rules {
    public static final String GAMERULE = "betaSurvival";
    /** The Create World button's choice for the next new world (null: the config default). */
    public static Boolean nextWorld;
    /** The same for Beta combat. */
    public static Boolean nextCombat;
    /** What the server said (client side). */
    public static volatile boolean clientOn = true;
    private static SimpleNetworkWrapper net;
    private static Boolean lastSent;
    private static int ticks;

    public static boolean on(World w) {
        if (w == null) return false;
        if (w.isRemote) return clientOn;
        GameRules r = w.getGameRules();
        return !r.hasRule(GAMERULE) || r.getBoolean(GAMERULE);
    }

    static void network() {
        net = NetworkRegistry.INSTANCE.newSimpleChannel(BetaSurvival.MOD_ID);
        net.registerMessage(State.Handler.class, State.class, 0, Side.CLIENT);
    }

    @SubscribeEvent
    public void worldLoad(WorldEvent.Load e) {
        if (e.getWorld().isRemote || e.getWorld().provider.getDimension() != 0) return;
        GameRules r = e.getWorld().getGameRules();
        if (!r.hasRule(GAMERULE)) {
            boolean on = nextWorld != null ? nextWorld : BetaSurvival.Settings.enabledByDefault;
            r.addGameRule(GAMERULE, Boolean.toString(on), GameRules.ValueType.BOOLEAN_VALUE);
            BetaSurvival.LOG.info("Beta survival {} in this world (gamerule {})", on ? "on" : "off", GAMERULE);
        }
        nextWorld = null;
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.player instanceof EntityPlayerMP) net.sendTo(new State(on(e.player.world)), (EntityPlayerMP) e.player);
    }

    /** Once a second: tell everyone if /gamerule changed it. */
    @SubscribeEvent
    public void serverTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || ++ticks % 20 != 0) return;
        World w = FMLCommonHandler.instance().getMinecraftServerInstance().getWorld(0);
        boolean on = on(w);
        if (lastSent == null || lastSent != on) { lastSent = on; net.sendToAll(new State(on)); }
    }

    public static final class State implements IMessage {
        boolean on;
        public State() {}
        State(boolean on) { this.on = on; }
        @Override public void fromBytes(ByteBuf b) { on = b.readBoolean(); }
        @Override public void toBytes(ByteBuf b) { b.writeBoolean(on); }

        public static final class Handler implements IMessageHandler<State, IMessage> {
            @Override public IMessage onMessage(State m, MessageContext ctx) { clientOn = m.on; return null; }
        }
    }
}
