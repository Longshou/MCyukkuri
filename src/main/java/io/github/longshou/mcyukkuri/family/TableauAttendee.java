package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import javax.annotation.Nullable;
import net.minecraft.world.phys.Vec3;

/** Shared package-private contract for family-ring attendance (birth and self-offering) behind {@link FamilyLife.Task#ATTEND}. */
interface TableauAttendee {
    @Nullable YukkuriEntity pick();
    void begin(YukkuriEntity centre);
    boolean canContinue();
    void tick();
    void stop();
    @Nullable Vec3 standingAt();
}
