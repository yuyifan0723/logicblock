package com.logicblock;

import java.math.BigInteger;

/**
 * Anything that takes a bus word as if it had arrived on its own input face. Input controllers
 * need to reach a device they are not touching, which is the one thing a face based bus cannot do
 * on its own, so the devices that accept remote words say so here.
 */
public interface BusSink {
    /** How many bits the device uses from the word. */
    int busBits();

    /** Receives one word. Implementations must ignore it when it is not enabled. */
    void acceptBusWord(BigInteger word);
}
