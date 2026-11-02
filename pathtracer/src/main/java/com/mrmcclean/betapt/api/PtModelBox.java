package com.mrmcclean.betapt.api;

/** A model box's skin layout (ModelBoxMixin). */
public interface PtModelBox {
    int tekkitpt$u();
    int tekkitpt$v();
    int tekkitpt$dx();
    int tekkitpt$dy();
    int tekkitpt$dz();
    boolean tekkitpt$mirror();
    /** How far the box is grown on every side (a player's hat, jacket, sleeves and trousers); posX1.. don't include it. */
    float tekkitpt$delta();
}
