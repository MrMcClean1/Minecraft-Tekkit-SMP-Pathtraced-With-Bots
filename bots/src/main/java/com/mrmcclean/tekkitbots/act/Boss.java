package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;
import com.mrmcclean.tekkitbots.BotConfig;
import com.mrmcclean.tekkitbots.BotManager;
import com.mrmcclean.tekkitbots.faction.Factions;
import com.mrmcclean.tekkitbots.plan.Want;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.util.*;

/**
 * Bosses (the Wither, the Ender Dragon, the Twilight Forest's and the Aether's): bots take one on only as the
 * server allows (bossMode never / group / solo), only geared up, and in a group only with enough fighters close by.
 * They fall back to eat when hurt, then go again.
 */
public final class Boss {
    private Boss() {}

    static final Set<String> KNOWN = new HashSet<>(Arrays.asList(
            "minecraft:wither", "minecraft:ender_dragon",
            "twilightforest:naga", "twilightforest:lich", "twilightforest:hydra", "twilightforest:minoshroom", "twilightforest:knight_phantom",
            "twilightforest:ur_ghast", "twilightforest:yeti_alpha", "twilightforest:snow_queen",
            "aether_legacy:slider", "aether_legacy:valkyrie_queen", "aether_legacy:sun_spirit"));

    public static boolean isBoss(Entity e) {
        if (e == null || e instanceof EntityPlayer) return false;
        if (KNOWN.contains(String.valueOf(EntityList.getKey(e)))) return true;
        for (Class<?> type = e.getClass(); type != null; type = type.getSuperclass())
            if (type.getName().equals("micdoodle8.mods.galacticraft.core.entities.EntityBossBase")) return true;
        try { if (!e.isNonBoss()) return true; } catch (Throwable ignored) {}
        return false;
    }

    public static boolean isBossId(String id) {
        if (KNOWN.contains(id)) return true;
        try {
            Class<? extends Entity> c = EntityList.getClass(new net.minecraft.util.ResourceLocation(id));
            return c != null && c.getSimpleName().toLowerCase(Locale.ROOT).contains("boss");
        } catch (Throwable e) { return false; }
    }

    public static boolean never() { return "never".equalsIgnoreCase(BotConfig.bossMode); }
    public static boolean solo() { return "solo".equalsIgnoreCase(BotConfig.bossMode); }

    public static boolean geared(Bot b) {
        if (b.entity.getTotalArmorValue() < BotConfig.bossMinArmour) return false;
        double best = 1;
        for (ItemStack s : b.entity.inventory.mainInventory) if (!s.isEmpty()) best = Math.max(best, b.body.attackDamage(s));
        return best >= 6 && b.body.count(b.body::isFood) >= 3;
    }

    /** Fighters close by on this bot's side, counting itself. */
    public static int fighters(Bot b) {
        int n = 1;
        Factions fs = Factions.get();
        for (EntityPlayer p : b.entity.world.playerEntities) {
            if (p == b.entity || p.isDead || p.isSpectator() || p.getHealth() < 8 || p.getDistanceSq(b.entity) > 32 * 32) continue;
            Bot o = BotManager.INSTANCE.botOf(p);
            boolean friend;
            if (o == null) friend = p.getUniqueID().equals(b.leader) || fs.sameSide(p.getUniqueID(), b.uuid);
            else friend = fs.sameSide(o.uuid, b.uuid) || b.leader != null && b.leader.equals(o.leader) || b.uuid.equals(o.leader) || o.uuid.equals(b.leader);
            if (friend) n++;
        }
        return n;
    }

    /** May this bot fight this boss right now? */
    public static boolean mayFight(Bot b) {
        if (never() || !geared(b)) return false;
        return solo() || fighters(b) >= BotConfig.bossGroupSize;
    }

    /** The nearest living boss within r, or null. */
    public static EntityLivingBase near(Bot b, double r) {
        EntityLivingBase best = null;
        double bd = r * r;
        for (EntityLivingBase e : b.entity.world.getEntitiesWithinAABB(EntityLivingBase.class, b.entity.getEntityBoundingBox().grow(r), x -> x != null && x.isEntityAlive() && isBoss(x))) {
            double d = e.getDistanceSq(b.entity);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    /** Armour and a sword enough for bosses: iron, piece by piece. */
    public static Task gearUp(Bot b) {
        Item[] kit = {Items.IRON_SWORD, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_HELMET, Items.IRON_BOOTS};
        for (Item i : kit) {
            if (i == Items.IRON_SWORD) {
                double best = 1;
                for (ItemStack s : b.entity.inventory.mainInventory) if (!s.isEmpty()) best = Math.max(best, b.body.attackDamage(s));
                if (best >= 6) continue;
            } else {
                net.minecraft.inventory.EntityEquipmentSlot slot = ((net.minecraft.item.ItemArmor) i).armorType;
                if (!b.entity.getItemStackFromSlot(slot).isEmpty()) continue;
            }
            return new Obtain(Want.of(i), 1);
        }
        if (b.body.count(b.body::isFood) < 3) return new Obtain(Want.of(Items.BREAD), 4);
        return null;
    }

    /** Fight a boss: falls back to eat when hurt, goes again (three times at most). */
    public static final class Fight extends Task {
        final EntityLivingBase boss; int rounds;
        public Fight(EntityLivingBase boss) { this.boss = boss; }
        @Override public String describe() { return "fighting " + boss.getName(); }
        @Override protected Status run(Bot b) {
            if (!boss.isEntityAlive()) { b.onKilled(boss); b.talk.diary("helped beat the " + boss.getName()); b.say("We got it! " + boss.getName() + " is down."); return Status.DONE; }
            if (age > 20 * 60 * 6 || b.entity.getDistance(boss) > 64) return fail("lost the " + boss.getName());
            if (!solo() && fighters(b) < BotConfig.bossGroupSize && !b.attackedBy(boss.getUniqueID())) return fail("not enough of us to take on the " + boss.getName());
            if (b.entity.getHealth() < BotConfig.bossRetreatHealth) {
                if (++rounds > 3) return fail("the " + boss.getName() + " is too much for me");
                b.say(com.mrmcclean.tekkitbots.social.Chat.pick(b, "Falling back to heal!", "I need a breather, cover me.", "Backing off a moment."));
                return start(new Recover(boss));
            }
            b.body.holdBestWeapon();
            double d = b.entity.getDistance(boss);
            double reach = 2.6 + boss.width / 2;
            if (d > reach) {
                b.nav.moveToEntity(boss, reach - 0.5, false);
                b.keys.strafe = (age / 30) % 2 == 0 ? 0.3f : -0.3f;
                return Status.RUNNING;
            }
            b.nav.stop();
            b.body.lookAt(boss);
            if (b.body.attackReady()) b.body.attack(boss);
            return Status.RUNNING;
        }
        @Override protected Status subFinished(Bot b, Task s, Status st) { return null; }
    }

    /** Get away from the boss, eat, come back. */
    static final class Recover extends Task {
        final Entity from;
        Recover(Entity from) { this.from = from; }
        @Override public String describe() { return "falling back to heal"; }
        @Override protected Status run(Bot b) {
            if (b.entity.getHealth() >= 16 || age > 20 * 40) return Status.DONE;
            if (b.entity.getDistance(from) < 16) return start(new Combat.Flee(from));
            if (b.entity.getFoodStats().needFood() && b.body.count(b.body::isFood) > 0) return start(new Combat.Eat());
            b.nav.stop();
            return Status.RUNNING;
        }
        @Override protected Status subFinished(Bot b, Task s, Status st) { return null; }
    }

    /**
     * A quest to beat a boss: gear up, get a group together if the server wants one (teammates come and follow),
     * find it, fight it.
     */
    public static final class Hunt extends Task {
        final String id; int waited; boolean asked;
        public Hunt(String id) { this.id = id; }
        @Override public String describe() { return "going after the " + name(); }
        String name() { int i = id.indexOf(':'); return (i >= 0 ? id.substring(i + 1) : id).replace('_', ' '); }
        @Override protected Status run(Bot b) {
            if (never()) return fail("bots leave bosses alone on this server");
            if (age > 20 * 60 * 15) return fail("couldn't find the " + name());
            if (!geared(b)) { Task g = gearUp(b); if (g != null) return start(g); }
            if (!solo() && fighters(b) < BotConfig.bossGroupSize) {
                if (!asked) { asked = true; rally(b); }
                if ((waited += 1) > 20 * 120) return fail("nobody came to help with the " + name());
                b.nav.stop();
                return Status.RUNNING;
            }
            EntityLivingBase boss = null;
            for (EntityLivingBase e : b.entity.world.getEntitiesWithinAABB(EntityLivingBase.class, b.entity.getEntityBoundingBox().grow(64, 32, 64),
                    x -> x != null && x.isEntityAlive() && id.equals(String.valueOf(EntityList.getKey(x))))) boss = e;
            if (boss == null) return start(new Explore(96));
            return start(new Fight(boss));
        }
        @Override protected Status subFinished(Bot b, Task s, Status st) {
            if (s instanceof Fight) return st;
            if (st == Status.FAILED && !(s instanceof Explore)) return super.subFinished(b, s, st);
            return null;
        }

        /** Teammate bots come along (they follow this bot); the players on the team hear about it. */
        private void rally(Bot b) {
            Factions fs = Factions.get();
            int asked = 0;
            for (Bot o : BotManager.INSTANCE.all()) {
                if (o == b || o.entity == null || o.dim() != b.dim()) continue;
                boolean friend = fs.sameSide(o.uuid, b.uuid) || b.leader != null && b.leader.equals(o.leader);
                if (!friend || o.orders.size() > 2 || asked >= BotConfig.bossGroupSize + 1) continue;
                Bot.Order ord = new Bot.Order(Bot.Order.Kind.HELP, b.uuid);
                o.orders.addLast(ord);
                asked++;
            }
            b.say("Going after the " + name() + ". Who's with me?" + (asked > 0 ? "" : " Anyone?"));
        }
    }
}
