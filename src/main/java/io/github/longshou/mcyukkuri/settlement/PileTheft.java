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
import io.github.longshou.mcyukkuri.status.GameplayLog;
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
                    boolean fights = keeper.getRandom().nextFloat() < keeper.life().personality().helpProbability(true, false);
                    if (!fights) keeper.mind().felt(EmotionEvent.FRIGHTENED);
                    if (den) {
                        if (fights) Performances.play(keeper, "anger.den_raid_defend", Facts.of("mine"));
                        else Performances.play(keeper, "fear.den_raided", Facts.of("afraid"));
                    }
                    keeper.mind().feeling().begin(fights ? EmotionCourse.Kind.RAGE : EmotionCourse.Kind.TERROR, .5f, actor.getUUID(), keeper.blockPosition());
                    world.relate(keeper.getUUID(), actor.getUUID(), -3);
                    if (heard.via() == Senses.Via.SAW && !keeper.inert() && (driver == null || keeper.distanceToSqr(actor) < driver.distanceToSqr(actor)))
                        driver = keeper;
                }
            }
            GameplayLog.event(keeper, "settlement", "pile theft noticed pile={} thief={} via={} familiar={} den={}", site.toShortString(), actor.getUUID(), heard.via(), familiar, den);
            if (!den) keeper.homeTerritory().offended(site, actor, true);
        }
        if (thief != null && driver != null) Expulsion.driveOff(thief, driver, site);
    }
}
