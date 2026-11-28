package io.github.longshou.mcyukkuri.pet.rules;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Senses;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

public final class HumanSight {
    private HumanSight() {}

    public static boolean sees(LivingEntity human, Entity target) { return Senses.sees(human, target); }

    public static boolean watching(YukkuriEntity pet) {
        var owner = pet.pet().presentOwner();
        return owner != null && sees(owner, pet);
    }
}
