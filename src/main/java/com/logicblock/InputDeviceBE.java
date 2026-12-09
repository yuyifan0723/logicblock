package com.logicblock;

import java.math.BigInteger;

import net.minecraft.core.Direction;

/**
 * A block that turns a player's hand input into bus words, which is what the keyboard and the mouse
 * both are. Having one interface lets a single capture panel drive either device, so the mouse does
 * not need a second copy of the same screen and menu.
 */
public interface InputDeviceBE {
    /** Records a press. Returns false when it is merely the key being held down. */
    boolean press(int code);

    /** Lets go of whatever is held. */
    void release();

    boolean isHeld();

    int lastCode();

    int keysSent();

    /** The word currently on the bus, or zero when nothing is held. */
    BigInteger word();

    @javax.annotation.Nullable
    BigInteger emittedValueForFace(int face, int cableBits);

    int getFaceStrength(int face);

    Direction outputFace();

    void cycleOutputFace();
}
