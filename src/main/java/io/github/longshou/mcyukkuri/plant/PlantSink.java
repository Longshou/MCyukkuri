package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;

/** A machine an arm may set a body into: asked before the arm lifts, so a body that would be refused is never lifted. */
public interface PlantSink {
    /** The machine has room now (nothing in it, nothing waiting to be taken out). */
    boolean free();

    default boolean accepts(YukkuriEntity body) { return free(); }
}
