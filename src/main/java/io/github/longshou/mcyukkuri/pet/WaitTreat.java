package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath.Attempt;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** A sweet promised for keeping still, by an owner in a lesson or by the examiner: the pet waits its time out, or hears only "sweet" and grabs it half way. */
public final class WaitTreat {
    public enum Step { GOING, GONE, WAITED, GRABBED }

    private final YukkuriEntity pet;
    private final LivingEntity giver;
    private final int wait;
    private final boolean waits;
    private final UUID card;
    private int ticks;
    private boolean given;

    public WaitTreat(YukkuriEntity pet, LivingEntity giver) {
        this.pet = pet;
        this.giver = giver;
        wait = pet.life().personality().waitingTicks();
        waits = pet.skills().attempt(Ability.WAIT) == Attempt.DONE;
        Performances.play(pet, "body.lesson_drool", Facts.of("lesson_wait_start"));
        card = Staging.card((ServerLevel) pet.level(), giver.position().add(0, giver.getBbHeight() + 1.1, 0),
                Component.translatable("pet.mcyukkuri.card.promise"), wait + PetLessons.FEEDBACK_WINDOW, 1.0f);
    }

    boolean given() { return given; }

    /** @param hand the sweet the giver holds within the pet's reach, or null; one piece leaves it as the pet takes it */
    public Step tick(Supplier<ItemStack> hand) {
        ticks++;
        if (!given) {
            if (ticks < (waits ? wait : wait / 2)) return Step.GOING;
            var sweet = hand.get();
            if (sweet == null) return Step.GONE;
            var one = sweet.copyWithCount(1);
            if (!pet.life().beginWaitTreat(one, giver.getUUID(), waits)) return Step.GONE;
            if (!(giver instanceof Player player && player.getAbilities().instabuild)) sweet.shrink(1);
            given = true;
            if (waits) Performances.play(pet, "joy.lesson_wait_learned", Facts.of("wait_learned"));
            else Performances.play(pet, "sad.lesson_refused", Facts.of("lesson_refused"));
            GameplayLog.event(pet, "lesson", "wait treat taken owner={} early={} waited={} required={} item={}",
                    giver.getUUID(), !waits, ticks, wait, one.getItem());
        }
        return pet.life().mealTicks() > 0 ? Step.GOING : waits ? Step.WAITED : Step.GRABBED;
    }

    public void close() { Staging.removeCard((ServerLevel) pet.level(), card); }
}
