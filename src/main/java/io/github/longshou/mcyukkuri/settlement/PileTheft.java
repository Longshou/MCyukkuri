package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Moments;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.life.ContestPrizes;
import io.github.longshou.mcyukkuri.life.Participation;
import io.github.longshou.mcyukkuri.life.Expulsion;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The one exit for "someone took food from a guarded pile": the keepers who saw or heard the taking (the shared perception layer) react.
 * A pile inside a den is the den's food: its residents stand up for the den or are shaken by the raid, and that den defence or fright
 * is the whole reaction. At a pile outside a den each keeper makes its own stand (event/PileStand), which alone judges whether it stands
 * up or gives ground. Walking past or standing beside a pile never reaches here; only an actual taking does.
 */
public final class PileTheft {
    private PileTheft() {}

    /** One incident per home. Keep the original deficit and every identified thief until inspection. */
    static final class Loss {
        final BlockPos site, den;
        final Set<UUID> thieves = new HashSet<>(), cowed = new HashSet<>();
        long at, awakeAt;
        boolean wakeScheduled;
        private int stock;

        Loss(ForagePileBlockEntity pile) { site = pile.getBlockPos(); den = pile.owner(); }

        void notice(long now, int before, UUID thief) {
            at = now;
            stock = Math.max(stock, before);
            if (thief != null) thieves.add(thief);
        }

        boolean inspect(YukkuriEntity keeper, ServerLevel level) {
            var look = Vec3.atCenterOf(site);
            keeper.getLookControl().setLookAt(look.x, look.y, look.z);
            // Let the confrontation play before walking over or judging the loss.
            boolean confronting = level.getGameTime() - at < 100;
            boolean visible = Senses.sees(keeper, site, null);
            if (confronting || visible) {
                SurfaceApproach.halt(keeper);
                SurfaceApproach.face(keeper, SurfaceApproach.yaw(keeper.position(), look));
            }
            // A cowed keeper edges back from the heap toward its den, still facing the thief, while the raid goes on.
            if (confronting && cowed.contains(keeper.getUUID())) {
                var away = keeper.position().subtract(Vec3.atCenterOf(site)).multiply(1, 0, 1);
                var back = away.lengthSqr() < 16 && away.lengthSqr() > .01 ? SurfaceApproach.floor(keeper, keeper.position().add(away.normalize().scale(.6))) : null;
                if (back != null) SurfaceApproach.tryStraightStepKeepingFace(keeper, back, .6);
            }
            if (confronting) return false;
            // The next raider may already be at the heap, before its first bite identifies it as a thief.
            if (!level.getEntitiesOfClass(LivingEntity.class, new AABB(site).inflate(6),
                    intruder -> intruder.blockPosition().distSqr(site) <= 36
                            && (thieves.contains(intruder.getUUID()) && Senses.sees(keeper, intruder)
                            || intruder instanceof YukkuriEntity peer && keeper.life().seesRaid(peer, den))).isEmpty()) return false;
            // A keeper that out-puffed the thief has no loss to mourn: it takes back what the thief dropped.
            if (keeper.habitat().recovering()) return true;
            if (!(level.getBlockEntity(site) instanceof ForagePileBlockEntity pile)
                    || !den.equals(pile.owner()) || !pile.ownedBy(level, keeper)) return true;
            if (!visible) {
                var route = SurfaceApproach.walkResult(keeper, pile.standPoint(keeper), null, 1);
                return route == SurfaceApproach.Result.BLOCKED || route == SurfaceApproach.Result.ARRIVED;
            }
            if (pile.food() >= stock) return true;
            String band = keeper.life().personality().temperament().is(Gate.BOLDISH) ? "bold" : pile.food() == 0 ? "low" : "";
            // The fresh loss is one beat for both its face and its pose: the LONG row owns the face and its clip while it holds, and
            // the running fear course gives way to it (rule 4 keeps the course's own shaking words from cutting the loss row short).
            boolean shown = Performances.play(keeper, "sad.den_raided_after", Facts.of("pile_mourn").band(band));
            GameplayLog.event(keeper, "settlement", "den raid loss inspected pile={} stock={} shown={}", site, pile.food(), shown);
            return true;
        }
    }

    /**
     * A thief's jeer over the food it took from a den, as it plays: the pile's keepers that hear it ({@link Cue#INSULT}, by sound only)
     * answer as they answer a puff ({@link Provocation#jeerAt}): by their own stats, the defiant puff back, the rest flinch.
     */
    public static void gloated(YukkuriEntity thief, BlockPos den) {
        var level = (ServerLevel) thief.level();
        GameplayLog.event(thief, "settlement", "den raid jeer line=food_delight_bandit spoken=true den={}", den);
        if (!level.hasChunkAt(den) || !(level.getBlockEntity(den) instanceof ShelterBlockEntity shelter)
                || shelter.pile() == null) return;
        var pile = shelter.pile();
        for (var keeper : Senses.withinReach(level, thief.getEyePosition(), Cue.INSULT, thief)) {
            if (!pile.ownedBy(level, keeper)) continue;
            String answer = Provocation.jeerAt(thief, keeper);
            GameplayLog.event(keeper, "settlement", "den raid jeer answer={} thief={}", answer, thief.getUUID());
        }
    }

    public static void report(ServerLevel level, ForagePileBlockEntity pile, LivingEntity actor, int before) {
        if (pile.ownedBy(level, actor)) return;
        var site = pile.getBlockPos();
        boolean den = pile.owner() != null;
        var thief = actor instanceof YukkuriEntity peer ? peer : null;
        var ready = new ArrayList<Senses.Witness>();
        for (var heard : Senses.witnesses(level, Vec3.atCenterOf(site), site, Cue.DEN_RAID, thief)) {
            var keeper = heard.body();
            if (!pile.ownedBy(level, keeper)) continue;
            boolean waking = keeper.life().wakeableByVoice();
            if (waking) keeper.life().wakeForDanger("pile_theft");
            if (den) {
                var home = keeper.habitat().shelter();
                if (home != null && home.owns(keeper.getUUID()) && pile.owner().equals(home.getBlockPos())) {
                    boolean seen = Senses.sees(keeper, actor);
                    // A theft heard through the wall establishes that there was food, never how much.
                    int known = heard.via() == Senses.Via.SAW ? before : 1;
                    var loss = keeper.habitat().lostFood(pile, known, seen ? actor.getUUID() : null);
                    if (waking && Performances.play(keeper, "fear.wake_startled", Facts.of("")))
                        loss.awakeAt = loss.at + Math.max(Moments.ticks(keeper.reactionMoment()), FaceRules.minimumHold(keeper.presentedFace()));
                    // A second mouthful during the startle must not cut the waking beat short. Woken, it answers what it sees then,
                    // not the thief it slept through.
                    if (loss.at < loss.awakeAt) {
                        if (loss.wakeScheduled) continue;
                        loss.wakeScheduled = true;
                        PetScenes.later(keeper, (int) (loss.awakeAt - loss.at), () -> {
                            loss.wakeScheduled = false;
                            if (keeper.isAlive() && keeper.level() == level)
                                respond(level, site, true, actor, seen || Senses.sees(keeper, actor), List.of(heard));
                        });
                        continue;
                    }
                }
            }
            ready.add(heard);
        }
        respond(level, site, den, actor, true, ready);
    }

    private static void respond(ServerLevel level, BlockPos site, boolean den, LivingEntity actor, boolean identified,
                                List<Senses.Witness> keepers) {
        var thief = actor instanceof YukkuriEntity peer ? peer : null;
        YukkuriEntity driver = null;
        for (var heard : keepers) {
            var keeper = heard.body();
            var traits = keeper.life().personality().temperament();
            double nerve = (1 - traits.timid()) * keeper.body().healthRatio();
            if (!identified || !actor.isAlive() || actor.level() != level || !Senses.sees(keeper, actor)) {
                if (den && nerve <= traits.timid()) Performances.play(keeper, "fear.den_raided", Facts.of("den_raided_fear"));
                // A standalone keeper can back away from the thief's own noise without seeing who took the food.
                if (!den && Senses.perceives(keeper, actor.getEyePosition(), null, Cue.DEN_RAID) != null)
                    keeper.homeTerritory().foodTaken(site, actor, false);
                continue;
            }
            var contact = SocialDisposition.contact(keeper, actor);
            boolean familiar = !den && contact.closeness() >= BondLevels.TRUST_FAMILIAR && contact.fear() < BondLevels.AFFECTION_FEAR_LIMIT;
            GameplayLog.event(keeper, "settlement", "pile theft noticed pile={} thief={} via={} familiar={} den={}", site.toShortString(), actor.getUUID(), heard.via(), familiar, den);
            if (thief != null && thief.profile().dangerToYukkuri()) continue;
            YukkuriWorldData.get(level).relate(keeper.getUUID(), actor.getUUID(), familiar ? -1 : -3);
            if (!den) {
                keeper.homeTerritory().foodTaken(site, actor, false);
                continue;
            }
            boolean fights = nerve > Math.max(traits.timid(), contact.wariness());
            if (!fights) keeper.mind().felt(EmotionEvent.FRIGHTENED);
            // A bold keeper puffs at the thief and the bigger puff wins the larder (the shared puff contest). A thief that cannot
            // stand (it is eating) is warned the old way; one already held in a stand-off by an earlier keeper is left to it.
            boolean stand = fights && thief != null && keeper.groupInteraction().contest(thief, ContestPrizes.denFood(site));
            if (fights && !stand && thief != null && thief.groupInteraction().active()) {
                GameplayLog.event(keeper, "settlement", "den raid stand-off already on thief={}", thief.getUUID());
            } else if (fights && !stand) {
                boolean canDefend = keeper.family().adult() && Participation.can(keeper, Participation.Kind.DUTY, true);
                boolean warned = canDefend && Performances.play(keeper, "anger.den_raid_defend",
                        Facts.of(thief == null ? "pile_shout_human" : "pile_shout_yukkuri").to(actor).band(traits.is(Gate.BOLD) ? "harsh" : ""));
                if (warned) {
                    keeper.mind().feeling().begin(EmotionCourse.Kind.RAGE, .5f, actor.getUUID(), keeper.blockPosition());
                    if (thief != null && Expulsion.perceived(thief, keeper)
                            && (driver == null || keeper.distanceToSqr(thief) < driver.distanceToSqr(thief))) driver = keeper;
                }
            } else if (!fights) {
                Performances.play(keeper, "fear.den_raided", Facts.of(thief == null ? "pile_plead_human" : "pile_plead_yukkuri").to(actor));
                keeper.habitat().cowed();
                keeper.mind().feeling().begin(EmotionCourse.Kind.TERROR, .5f, actor.getUUID(), keeper.blockPosition());
            }
        }
        if (driver != null) Expulsion.driveOff(thief, driver, site);
    }
}
