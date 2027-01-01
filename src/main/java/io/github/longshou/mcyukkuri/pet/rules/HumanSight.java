package io.github.longshou.mcyukkuri.pet.rules;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Senses;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

public final class HumanSight {
    private HumanSight() {}

    /** The human's own sight of a target: human proof, read by the adjudicator and the humans' own reactions, never by a pet's choice. */
    public static boolean sees(LivingEntity human, Entity target) { return Senses.sees(human, target); }

    /** The pet's own view: it sees its owner in front of it, so it takes itself to be watched. What the owner sees behind its back is not known to it. */
    public static boolean watching(YukkuriEntity pet) {
        var owner = pet.pet().presentOwner();
        return owner != null && Senses.sees(pet, owner);
    }

    /** What a pet that bides its time waits for: its owner is out of its sight, or it sees its owner's back. */
    public static boolean offGuard(YukkuriEntity pet) {
        if (!watching(pet)) return true;
        var owner = pet.pet().presentOwner();
        return owner.getViewVector(1).multiply(1, 0, 1).dot(pet.position().subtract(owner.position())) < 0;
    }
}
