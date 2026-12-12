package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.life.Expulsion;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * The one exit for "someone took food from a guarded pile": the keepers who saw or heard the taking (the shared perception layer) react.
 * A pile inside a den is the den's food: its residents stand up for the den or are shaken by the raid, and that den defence or fright
 * is the whole reaction. A standalone pile outside a den is guarded like a territory: the keeper fumes or fears it and runs the ordinary
 * home-territory defence around the heap. Walking past or standing beside a pile never reaches here; only an actual taking does.
 */
public final class PileTheft {
    private PileTheft() {}

    /** What the resident witnessed. It still has to look at its pile once the thief has gone. */
    record Loss(BlockPos site, UUID thief, long at) {
        boolean inspect(YukkuriEntity keeper, ServerLevel level) {
            if (!Senses.sees(keeper, site, null)) return false;
            var intruder = level.getEntity(thief);
            if (intruder != null && Senses.sees(keeper, intruder) && intruder.blockPosition().distSqr(site) <= 36) return false;
            if (level.getBlockEntity(site) instanceof ForagePileBlockEntity pile && pile.owner() != null && pile.ownedBy(level, keeper)) {
                String band = keeper.life().personality().temperament().is(Gate.BOLDISH) ? "bold" : pile.food() == 0 ? "low" : "";
                boolean shown = Performances.play(keeper, "sad.den_raided_after", Facts.of("").band(band));
                GameplayLog.event(keeper, "settlement", "den raid loss inspected pile={} stock={} shown={}", site, pile.food(), shown);
            }
            return true;
        }
    }

    public static void report(ServerLevel level, ForagePileBlockEntity pile, LivingEntity actor) {
        if (pile.ownedBy(level, actor)) return;
        var site = pile.getBlockPos();
        boolean den = pile.owner() != null;
        var thief = actor instanceof YukkuriEntity peer ? peer : null;
        boolean predator = thief != null && thief.profile().dangerToYukkuri();
        YukkuriEntity driver = null;
        for (var heard : Senses.witnesses(level, Vec3.atCenterOf(site), site, Cue.DEN_RAID, thief)) {
            var keeper = heard.body();
            if (!pile.ownedBy(level, keeper)) continue;
            var contact = SocialDisposition.contact(keeper, actor);
            boolean familiar = !den && contact.closeness() >= BondLevels.TRUST_FAMILIAR && contact.fear() < BondLevels.AFFECTION_FEAR_LIMIT;
            if (!predator) {
                var world = YukkuriWorldData.get(level);
                if (familiar) world.relate(keeper.getUUID(), actor.getUUID(), -1);
                else {
                    var traits = keeper.life().personality().temperament();
                    double nerve = (1 - traits.timid()) * keeper.body().healthRatio();
                    boolean fights = nerve > Math.max(traits.timid(), contact.wariness());
                    if (!fights) keeper.mind().felt(EmotionEvent.FRIGHTENED);
                    if (den) {
                        if (keeper.life().wakeableByVoice()) keeper.life().wakeForDanger("den_raid");
                        if (fights) Performances.play(keeper, "anger.den_raid_defend", Facts.of("mine").band(traits.is(Gate.BOLD) ? "harsh" : ""));
                        else Performances.play(keeper, "fear.den_raided", Facts.of("afraid"));
                        var home = keeper.habitat().shelter();
                        if (home != null && home.owns(keeper.getUUID()) && pile.owner().equals(home.getBlockPos()))
                            keeper.habitat().lostFood(new Loss(site, actor.getUUID(), level.getGameTime()));
                    }
                    keeper.mind().feeling().begin(fights ? EmotionCourse.Kind.RAGE : EmotionCourse.Kind.TERROR, .5f, actor.getUUID(), keeper.blockPosition());
                    world.relate(keeper.getUUID(), actor.getUUID(), -3);
                    if ((!den || fights) && heard.via() == Senses.Via.SAW && !keeper.inert() && (driver == null || keeper.distanceToSqr(actor) < driver.distanceToSqr(actor)))
                        driver = keeper;
                }
            }
            GameplayLog.event(keeper, "settlement", "pile theft noticed pile={} thief={} via={} familiar={} den={}", site.toShortString(), actor.getUUID(), heard.via(), familiar, den);
            if (!den) keeper.homeTerritory().offended(site, actor, true);
        }
        if (thief != null && driver != null) Expulsion.driveOff(thief, driver, site);
    }
}
