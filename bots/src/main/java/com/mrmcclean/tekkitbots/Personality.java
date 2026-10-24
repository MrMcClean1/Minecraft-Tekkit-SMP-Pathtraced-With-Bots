package com.mrmcclean.tekkitbots;

import net.minecraft.nbt.NBTTagCompound;

import java.util.Random;

/**
 * What a bot is like, as numbers from 0 to 1. They tilt its choices (what it works on, how it trades, how much it
 * talks, how brave it is), not what it can do. Plain Java: the same for every Minecraft version.
 */
public final class Personality {
    public float mining, building, exploring, fighting, trading, helping, chatty, bravery, greed;
    /** Its favourite job, for the team (a team spreads its jobs). */
    public Role role = Role.GENERALIST;

    public enum Role { MINER, LUMBERJACK, BUILDER, EXPLORER, FIGHTER, TRADER, TECHNICIAN, GENERALIST }

    public static Personality random(Random r) {
        Personality p = new Personality();
        p.mining = r.nextFloat(); p.building = r.nextFloat(); p.exploring = r.nextFloat(); p.fighting = r.nextFloat();
        p.trading = r.nextFloat(); p.helping = 0.3f + r.nextFloat() * 0.7f; p.chatty = r.nextFloat();
        p.bravery = r.nextFloat(); p.greed = r.nextFloat() * 0.6f;
        Role[] roles = Role.values();
        p.role = roles[r.nextInt(roles.length)];
        return p;
    }

    public String describe() {
        StringBuilder s = new StringBuilder(role.name().toLowerCase());
        if (bravery > 0.7f) s.append(", brave");
        if (bravery < 0.25f) s.append(", careful");
        if (chatty > 0.7f) s.append(", talkative");
        if (chatty < 0.2f) s.append(", quiet");
        if (helping > 0.8f) s.append(", helpful");
        if (greed > 0.45f) s.append(", drives a hard bargain");
        return s.toString();
    }

    public NBTTagCompound write() {
        NBTTagCompound t = new NBTTagCompound();
        t.setFloat("mining", mining); t.setFloat("building", building); t.setFloat("exploring", exploring);
        t.setFloat("fighting", fighting); t.setFloat("trading", trading); t.setFloat("helping", helping);
        t.setFloat("chatty", chatty); t.setFloat("bravery", bravery); t.setFloat("greed", greed);
        t.setString("role", role.name());
        return t;
    }

    public static Personality read(NBTTagCompound t) {
        Personality p = new Personality();
        p.mining = t.getFloat("mining"); p.building = t.getFloat("building"); p.exploring = t.getFloat("exploring");
        p.fighting = t.getFloat("fighting"); p.trading = t.getFloat("trading"); p.helping = t.getFloat("helping");
        p.chatty = t.getFloat("chatty"); p.bravery = t.getFloat("bravery"); p.greed = t.getFloat("greed");
        try { p.role = Role.valueOf(t.getString("role")); } catch (Exception e) { p.role = Role.GENERALIST; }
        return p;
    }
}
