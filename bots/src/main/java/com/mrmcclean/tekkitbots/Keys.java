package com.mrmcclean.tekkitbots;

/** The movement keys a bot holds this tick (what a client's input packet would carry). */
public final class Keys {
    public float forward, strafe;
    public boolean jump, sneak;

    public void clear() { forward = 0; strafe = 0; jump = false; sneak = false; }
}
