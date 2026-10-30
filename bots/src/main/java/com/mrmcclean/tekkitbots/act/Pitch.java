package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.nav.Navigator;
import net.minecraft.entity.player.EntityPlayer;

import java.util.UUID;

/** The trader's job: walk up to a player and say what it has to spare. */
public final class Pitch extends Task {
    final UUID who;
    public Pitch(UUID who) { this.who = who; }
    @Override public String describe() { return "going to offer a trade"; }
    @Override protected Status run(Bot b) {
        EntityPlayer p = b.entity.world.getPlayerEntityByUUID(who);
        if (p == null || age > 20 * 40) return Status.DONE;
        if (p.getDistanceSq(b.entity) < 5 * 5) {
            b.nav.stop();
            b.body.lookAt(p);
            com.mrmcclean.tekkitbots.social.Chat.say(b, "Want to trade? " + com.mrmcclean.tekkitbots.trade.Trading.offerLine(b, p), true, p);
            return Status.DONE;
        }
        if (b.nav.moveToEntity(p, 3, false) == Navigator.Status.FAILED) return Status.DONE;
        return Status.RUNNING;
    }
}
