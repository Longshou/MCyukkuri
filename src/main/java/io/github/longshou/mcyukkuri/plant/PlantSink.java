package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;

/** A machine an arm may set a body into: asked before the arm lifts, so a body that would be refused is never lifted. */
public interface PlantSink {
    boolean accepts(YukkuriEntity body);
}
