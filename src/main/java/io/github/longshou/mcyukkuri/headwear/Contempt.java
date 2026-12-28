package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.dialogue.ReactionSpeech;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.social.Provocation;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.social.TauntPee;
import io.github.longshou.mcyukkuri.settlement.SettlementSociety;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Reactions;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/**
 * Contempt for the hatless, the root of the hatless individual's misery (user correction 2026-10-18; komicolle 40720
 * No.11518829 "socially erased", No.11518847 "not recognised as one of its kind"). Every yukkuri that sees a living hatless
 * individual it cannot recognise ({@link Recognition}) despises it: its affinity drops, it makes a face and says so. The scorned one answers by its
 * nature ({@code PeerDefense}) and thinks less of the scorner. The harsh ones among them bully it ({@link Sanction}, reason {@code hatless}). Kin are no exception: a mother that
 * cannot see past the missing ribbon scorns her own child exactly as she would a stranger.
 *
 * <p>A hatless body that is also badly hurt ({@link Recognition#grotesque}) is not despised but feared as a monster: the
 * observer is frightened (unease), the timid flee, the harsh gang up to drive it off (reason {@code monster}). It is never
 * taken for food here. Pets and owned individuals are scorned too, but only free ones are bullied or driven off.
 *
 * <p>Ranges, cadence and amounts are project design.
 */
public final class Contempt {
    /** Sight range for noticing a hatless stranger. */
    public static final double RANGE = 6;
    /** Affinity lost per scornful sighting, and the floor contempt alone drives it to. */
    public static final int SCORN = -3, SCORN_FLOOR = -40;
    /** Unease added to the one scorned, per scornful sighting. */
    public static final float SCORNED = .5f;
    /** Ticks until the next look when nothing was found, and after a reaction. */
    static final int IDLE_WAIT = 60, AFTER_SCORN = 600, AFTER_MONSTER = 600;

    private Contempt() {}

    private static boolean perceives(YukkuriEntity e) {
        return e.isAlive() && !e.inert() && !e.isRemoved() && !e.life().isSleeping() && !e.life().inSleepTask() && !e.fleeing()
                && !(e.mind().feeling().kind() == EmotionCourse.Kind.TERROR && !e.mind().feeling().fading()) && !e.isCommandPlaying()
                && !e.mind().nonYukkuri() && !e.profile().dangerToYukkuri() && !e.sanction().active() && !e.operations().active()
                && !e.body().dying();
    }
    /** Free to walk away (not eating, not carried, not in the middle of family business). */
    private static boolean mobile(YukkuriEntity e) {
        return !e.isPassenger() && e.life().mealTicks() == 0 && !e.family().active() && !e.life().hasUrgentNeed();
    }
    private static AABB sightBox(YukkuriEntity observer) {
        return observer.getBoundingBox().inflate(RANGE, 3, RANGE);
    }
    static String describe(YukkuriEntity observer) {
        var nearby = observer.level().getEntitiesOfClass(YukkuriEntity.class, sightBox(observer),
                        y -> y != observer && y.isAlive() && !y.life().hasAccessory())
                .stream().sorted(Comparator.comparingDouble(observer::distanceToSqr)).limit(6)
                .map(y -> "#" + y.getId() + "[known=" + Recognition.recognizes(observer, y)
                        + ",sight=" + Senses.sees(observer, y) + ",wait=" + observer.headwear().contactWait(y) + "]").toList();
        return "perceives=" + perceives(observer) + " mobile=" + mobile(observer) + " nearby=" + String.join(",", nearby);
    }

    /** What one look found: the sighted body and how the observer takes it. */
    public record Sighting(YukkuriEntity target, Kind kind) {}
    public enum Kind { HATLESS, JUNK, DIRT, STRAY_SHUN }

    /** One look around by {@code observer} (the clock's, read-only): the nearest body it would react to, or null. */
    static Sighting look(YukkuriEntity observer) {
        if (!(observer.level() instanceof ServerLevel level) || !perceives(observer)) return null;
        // A band's own harsh members do not mock a bandmate's junk headwear (candidate C: outsiders still do).
        var nearby = level.getEntitiesOfClass(YukkuriEntity.class, sightBox(observer),
                        y -> y != observer && y.isAlive() && !y.profile().dangerToYukkuri()
                                && (kindOf(observer, y) != null)
                                && observer.headwear().readyForHatlessContact(y) && Senses.sees(observer, y))
                .stream().sorted(Comparator.comparingDouble(observer::distanceToSqr)).toList();
        for (var target : nearby) {
            var kind = kindOf(observer, target);
            if (kind == Kind.HATLESS && !Recognition.grotesque(target) && observer.cannibalism().wouldHuntOverScorn(target)) continue;
            return new Sighting(target, kind);
        }
        return null;
    }

    /** What {@code observer} would take {@code target} for right now (an unrecognised hatless body, junk headwear, dirt), or null. Reads only. */
    private static Kind kindOf(YukkuriEntity observer, YukkuriEntity target) {
        if (Recognition.unrecognizedHatless(observer, target)) return Kind.HATLESS;
        if (observer.life().personality().temperament().is(Gate.HARSH) && Recognition.junkCovered(target)
                && !SettlementSociety.sameBand(observer, target)) return Kind.JUNK;
        return rejectsDirt(observer, target) ? Kind.DIRT : null;
    }

    /** Whether {@code sighting} is still there to react to: the observer still perceives, the body is alive, in sight and in range. */
    static boolean stands(YukkuriEntity observer, Sighting sighting) {
        var target = sighting.target();
        return perceives(observer) && target.isAlive() && observer.distanceToSqr(target) <= (RANGE + 2) * (RANGE + 2)
                && Senses.sees(observer, target) && observer.headwear().readyForHatlessContact(target)
                && kindOf(observer, target) == sighting.kind();
    }

    /** The observer's reaction to a sighting it chose to act on; returns the ticks until its next look. */
    static int react(YukkuriEntity observer, Sighting sighting) {
        if (!(observer.level() instanceof ServerLevel level)) return IDLE_WAIT;
        var target = sighting.target();
        return switch (sighting.kind()) {
            case HATLESS -> react(level, observer, target, Recognition.grotesque(target));
            case JUNK -> mock(level, observer, target);
            case DIRT -> snubDirt(observer, target);
            case STRAY_SHUN -> IDLE_WAIT;
        };
    }

    static int idleWait() { return IDLE_WAIT; }

    private static boolean rejectsDirt(YukkuriEntity observer, YukkuriEntity target) {
        // A band lives dirty together: bandmates do not snub each other's dirt (candidate C; outsiders still do).
        if (target.status().marks().dirt() < 2 || target.settlement().society().slave() || SettlementSociety.sameBand(observer, target)) return false;
        // Kept pets shunning strays go through YukkuriSocial's avoid_stray path so there is one reaction per meeting.
        if (SocialDisposition.strayDislike(observer, target).avoids()) return false;
        var relation = observer.life().personality().relation(target.getUUID());
        double patience = SocialDisposition.ramp(observer.life().personality().friendliness(), 25, 80);
        return SocialDisposition.dirtAversion(target, relation) * (1 - .6 * patience) >= .45;
    }

    /** Records a disgusted dismissal from a kept pet toward a stray for the shared witness path and sets its cooldown. */
    public static void recordStrayShun(YukkuriEntity observer, YukkuriEntity target) {
        observer.headwear().coolHatlessContact(target, AFTER_SCORN);
        observer.headwear().perform(act(observer, target, Kind.STRAY_SHUN, false, 0, "pet_stray_disgust"));
    }

    private static int snubDirt(YukkuriEntity observer, YukkuriEntity target) {
        if (!Performances.play(observer, "task.dirt_snub", Facts.of(""))) return IDLE_WAIT;
        observer.getLookControl().setLookAt(target, 30, 30);
        var personality = observer.life().personality();
        int closeness = personality.trust(target.getUUID());
        if (closeness > -10) personality.relationshipChanged(target.getUUID(), -1, 0);
        observer.headwear().coolHatlessContact(target, AFTER_SCORN);
        observer.headwear().perform(act(observer, target, Kind.DIRT, false, 0, ""));
        GameplayLog.event(observer, "contempt", "dirt snub target={} dirt={} affinity={}->{}", target.getUUID(),
                target.status().marks().dirt(), closeness, personality.trust(target.getUUID()));
        return AFTER_SCORN;
    }

    private static int mock(ServerLevel level, YukkuriEntity observer, YukkuriEntity target) {
        if (!Performances.play(observer, "anger.junk_mock", Facts.of("puff"))) return IDLE_WAIT;
        observer.getLookControl().setLookAt(target, 30, 30);
        var relations = YukkuriWorldData.get(level);
        int before = relations.affinity(observer.getUUID(), target.getUUID());
        if (before > -10) relations.relate(observer.getUUID(), target.getUUID(), -1);
        observer.headwear().coolHatlessContact(target, AFTER_SCORN);
        // The mocked wearer answers by its own disposition once it has seen the mockery: a haughty one retorts and shakes it off, a lowly one winces.
        observer.headwear().perform(act(observer, target, Kind.JUNK, false, 0, ""));
        GameplayLog.event(observer, "contempt", "junk mocked target={} variant={} affinity={} -> {}",
                target.getUUID(), target.life().custody().junk().id(), before, relations.affinity(observer.getUUID(), target.getUUID()));
        return AFTER_SCORN;
    }
    /**
     * {@code observer} faces a hatless individual it cannot recognise: a monster when horribly hurt, otherwise despised.
     * Used when a greeting walks up to one (YukkuriSocial).
     */
    public static void react(ServerLevel level, YukkuriEntity observer, YukkuriEntity target) {
        if (!Recognition.unrecognizedHatless(observer, target) || !observer.headwear().readyForHatlessContact(target)) return;
        boolean grotesque = Recognition.grotesque(target);
        if (!grotesque && observer.cannibalism().wouldHuntOverScorn(target)) return;
        react(level, observer, target, grotesque);
    }

    private static int react(ServerLevel level, YukkuriEntity observer, YukkuriEntity target, boolean grotesque) {
        int wait = grotesque ? monster(level, observer, target) : scorn(level, observer, target);
        observer.headwear().recordContact(target, grotesque);
        observer.headwear().coolHatlessContact(target, wait);
        return wait;
    }

    private static boolean hasThirdPartyWitness(ServerLevel level, YukkuriEntity observer, YukkuriEntity target) {
        return !level.getEntitiesOfClass(YukkuriEntity.class, sightBox(observer),
                other -> other != observer && other != target && other.isAlive() && !other.inert()
                        && !other.life().isSleeping() && !other.body().dying()
                        && Senses.sees(other, observer) && Senses.sees(other, target)).isEmpty();
    }

    /**
     * All scorn events the observer knows were just spoken at {@code target}: every event from the newest perceived unanswered
     * tick (so two onlookers acting on the same tick do not mask each other), or the last event the target has already answered.
     */
    private static Set<String> recentEventsAt(ServerLevel level, YukkuriEntity observer, YukkuriEntity target) {
        long now = level.getGameTime();
        long newest = Long.MIN_VALUE;
        Set<String> events = new HashSet<>();
        for (var y : level.getEntitiesOfClass(YukkuriEntity.class, sightBox(observer),
                y -> y != observer && y != target && y.isAlive() && y.headwear().act() != null
                        && Senses.perceives(observer, y.getEyePosition(), null, Cue.PUFF) != null
                        && y.headwear().act().target().equals(target.getUUID()) && !y.headwear().act().event().isEmpty()
                        && y.headwear().act().tick() > target.headwear().lastScornEventTick()
                        && now - y.headwear().act().tick() <= ScornLadder.HISTORY_WINDOW)) {
            long tick = y.headwear().act().tick();
            if (tick > newest) {
                newest = tick;
                events.clear();
            }
            if (tick == newest) events.add(y.headwear().act().event());
        }
        if (!events.isEmpty()) return events;
        String last = target.headwear().lastScornEvent();
        return last == null || last.isEmpty() ? Set.of() : Set.of(last);
    }

    /** Despise, then keep away, or (harsh) bully. */
    static int scorn(ServerLevel level, YukkuriEntity observer, YukkuriEntity target) {
        var relations = YukkuriWorldData.get(level);
        int affinity = relations.affinity(observer.getUUID(), target.getUUID());
        int before = affinity;
        if (affinity > SCORN_FLOOR) relations.relate(observer.getUUID(), target.getUUID(), Math.max(SCORN, SCORN_FLOOR - affinity));
        affinity = relations.affinity(observer.getUUID(), target.getUUID());
        observer.getLookControl().setLookAt(target, 30, 30);
        int rounds = observer.headwear().nextScornRound(target);
        var personality = observer.life().personality();
        boolean harsh = personality.temperament().is(Gate.HARSH);
        boolean closeKin = Bonds.careOrMate(observer, target);
        int escalation = Math.min(100, personality.escalationScore() + ScornLadder.escalationBonus(rounds, harsh, closeKin));
        boolean bully = observer.family().adult() && harsh && Sanction.eligibleTarget(target) && Sanction.enabled()
                && observer.getRandom().nextInt(100) < escalation;
        if (bully && Sanction.request(target, "hatless", observer)) {
            observer.headwear().recordScorn(target, rounds, "");
            GameplayLog.event(observer, "contempt", "scorn target={} known=false intelligence={} affinity={} -> {} rounds={} event=sanction sanction=request_accepted",
                    target.getUUID(), personality.intelligence(), before, affinity, rounds);
            return AFTER_SCORN;
        }
        boolean thirdParty = hasThirdPartyWitness(level, observer, target);
        var profile = new ScornLadder.TaunterProfile(personality.friendliness(), personality.selfControl(),
                personality.boldness(), personality.intelligence(), harsh);
        var taunt = ScornLadder.choose(rounds, profile, thirdParty, observer.getRandom().nextDouble(),
                recentEventsAt(level, observer, target), observer.headwear().lastPairScornEvent(target));
        boolean shown = taunt.clip() != null
                ? observer.showReaction(taunt.clip(), taunt.face(), taunt.event(), taunt.clip().durationTicks(), FaceRules.Tier.MEDIUM)
                : observer.showReaction(taunt.face(), taunt.event(), taunt.quietSnub() ? FaceRules.Tier.SHORT : FaceRules.Tier.MEDIUM);
        if (shown) observer.beat(taunt.beat(), taunt.event());
        observer.headwear().recordScorn(target, rounds, taunt.event());
        // The scorned one answers by its own nature (flee, puff back, answer or go numb) when it has seen this: see answer().
        observer.headwear().perform(act(observer, target, Kind.HATLESS, false, rounds, taunt.event()));
        if ("scorn_jeer".equals(taunt.beat())) TauntPee.trySpray(observer, target);
        String eventLog = taunt.event().isEmpty() ? "none" : taunt.event();
        GameplayLog.event(observer, "contempt",
                "scorn target={} known=false intelligence={} affinity={} -> {} rounds={} event={} beat={} face={} quiet={} bored={} sanction=request_not_accepted attempted={}",
                target.getUUID(), personality.intelligence(), before, affinity, rounds, eventLog, taunt.beat(), taunt.face(),
                taunt.quietSnub(), taunt.bored(), bully);
        return (AFTER_SCORN + observer.getRandom().nextInt(200)) * taunt.cooldownMultiplier();
    }

    /** A hatless, horribly hurt thing: fear; the harsh gang up to drive it away, everyone else flees. */
    static int monster(ServerLevel level, YukkuriEntity observer, YukkuriEntity target) {
        var relations = YukkuriWorldData.get(level);
        int before = relations.affinity(observer.getUUID(), target.getUUID());
        if (relations.affinity(observer.getUUID(), target.getUUID()) > SCORN_FLOOR) relations.relate(observer.getUUID(), target.getUUID(), -5);
        observer.mind().add(6, "monster");
        Performances.play(observer, "fear.hatless_monster_seen", Facts.of("hatless_monster"));
        observer.headwear().perform(act(observer, target, Kind.HATLESS, true, 0, ""));
        boolean drive = observer.family().adult() && observer.life().personality().temperament().is(Gate.HARSH) && Sanction.eligibleTarget(target) && Sanction.enabled();
        boolean accepted = drive && Sanction.request(target, "monster", observer);
        boolean frightened = false;
        if (!accepted) {
            if (mobile(observer)) { observer.frightenFrom(target); frightened = true; }
        }
        GameplayLog.event(observer, "contempt", "monster target={} known=false affinity={} -> {} sanctionAccepted={} frightenRequested={}",
                target.getUUID(), before, relations.affinity(observer.getUUID(), target.getUUID()), accepted, frightened);
        return AFTER_MONSTER + observer.getRandom().nextInt(200);
    }

    /**
     * What the observer just did in the open to {@code target}: its own public act (kept on the observer, never written onto the target).
     * The target answers it only if it perceives it ({@link #witness}); {@code grotesque} marks the feared-monster kind of hatless act.
     */
    public record Act(java.util.UUID target, Kind kind, boolean grotesque, long tick, int rounds, String event) {}
    /** An act that a body has seen and not yet answered. */
    record Witnessed(YukkuriEntity observer, Act act) {}
    /** Ticks an act can still be seen and answered after it was done. */
    static final int ACT_TTL = 40;

    private static Act act(YukkuriEntity observer, YukkuriEntity target, Kind kind, boolean grotesque, int rounds, String event) {
        return new Act(target.getUUID(), kind, grotesque, observer.level().getGameTime(), rounds, event);
    }

    private static boolean unanswered(YukkuriEntity observer, YukkuriEntity self, java.util.Map<java.util.UUID, Long> answered, long now) {
        var act = observer.headwear().act();
        return act != null && act.target().equals(self.getUUID()) && now - act.tick() <= ACT_TTL
                && answered.getOrDefault(observer.getUUID(), -1L) < act.tick();
    }

    /** The nearest contemptuous act at {@code self} that it perceives and has not answered, or null (the clock's read-only look). */
    static Witnessed witness(YukkuriEntity self, java.util.Map<java.util.UUID, Long> answered) {
        if (!(self.level() instanceof ServerLevel level) || self.inert() || self.mind().nonYukkuri() || self.body().dying()
                || self.life().isSleeping() || self.life().inSleepTask()) return null;
        long now = level.getGameTime();
        return level.getEntitiesOfClass(YukkuriEntity.class, self.getBoundingBox().inflate(RANGE + 2, 3, RANGE + 2),
                        y -> y != self && y.isAlive() && unanswered(y, self, answered, now))
                .stream().sorted(Comparator.comparingDouble(self::distanceToSqr))
                .filter(y -> Senses.perceives(self, y.getEyePosition(), null, Cue.PUFF) != null)
                .findFirst().map(y -> new Witnessed(y, y.headwear().act())).orElse(null);
    }

    /** Whether the witnessed act can still be answered: the observer is there, the act is fresh and self still perceives it while awake. */
    static boolean stands(YukkuriEntity self, Witnessed seen, java.util.Map<java.util.UUID, Long> answered) {
        return !self.life().isSleeping() && !self.life().inSleepTask()
                && seen.observer().isAlive() && seen.observer().headwear().act() == seen.act()
                && unanswered(seen.observer(), self, answered, self.level().getGameTime())
                && Senses.perceives(self, seen.observer().getEyePosition(), null, Cue.PUFF) != null;
    }

    /**
     * The target's own answer to a contempt it saw: regard for the scorner drops, then it answers by its stats, history and the
     * ladder (flee, puff back, numb); a feared-monster act only frightens it; a mocked junk cover or a snubbed dirt makes it wince.
     */
    static void answer(YukkuriEntity self, Witnessed seen) {
        var observer = seen.observer();
        var act = seen.act();
        if (!(self.level() instanceof ServerLevel level)) return;
        switch (act.kind()) {
            case JUNK -> self.headwear().markMocked();
            case DIRT -> { if (!self.life().isSleeping()) Performances.play(self, "fear.dirt_snubbed", Facts.of("")); }
            case STRAY_SHUN -> strayShunned(self, observer);
            case HATLESS -> {
                if (act.grotesque()) suffer(self, observer, "cry", 100, 2, "feared_as_monster", false);
                else scorned(self, observer, act, level);
            }
        }
    }

    private static void strayShunned(YukkuriEntity self, YukkuriEntity observer) {
        if (self.life().isSleeping()) return;
        var p = self.life().personality();
        var bond = p.relation(observer.getUUID());
        double esteem = SocialDisposition.selfEsteem(self);
        double wariness = SocialDisposition.wariness(self, bond);
        double insistence = SocialDisposition.insistence(p, esteem, wariness, bond);
        int before = bond.closeness();
        if (before > -10) p.relationshipChanged(observer.getUUID(), -1, 0);
        boolean retort = wariness < .5 && (insistence >= .2 || p.boldness() >= 65);
        if (retort) {
            self.getLookControl().setLookAt(observer, 30, 30);
            self.showReaction(YukkuriAction.PUFF, "angry", "stray_shun_retort",
                    YukkuriAction.PUFF.durationTicks(), FaceRules.Tier.SHORT, observer);
        } else {
            Performances.play(self, "fear.dirt_snubbed", Facts.of(""));
        }
        GameplayLog.event(self, "contempt",
                "stray shun answered source={} reply={} insistence={} boldness={} closeness={}->{}",
                observer.getUUID(), retort ? "retort" : "wince",
                Math.round(insistence * 100) / 100.0, p.boldness(), before, p.trust(observer.getUUID()));
    }

    private static void scorned(YukkuriEntity self, YukkuriEntity observer, Act act, ServerLevel level) {
        var relations = YukkuriWorldData.get(level);
        if (!act.event().isEmpty()) self.headwear().recordTargetScornEvent(act.event(), act.tick());
        // It thinks less of the scorner in turn.
        int regard = relations.affinity(self.getUUID(), observer.getUUID());
        if (regard > SCORN_FLOOR) relations.relate(self.getUUID(), observer.getUUID(), Math.max(SCORN, SCORN_FLOOR - regard));
        int scornedRounds = self.headwear().recordScorned();
        String answer = SettlementSociety.sparesHatlessBlame(observer, self) ? "none" : Provocation.puffAt(observer, self);
        // A flinch, cry or glance is already the shown answer: its own scorn face and beat would replace it in the same tick.
        boolean answered = switch (answer) { case "flinch", "cry", "calm" -> true; default -> false; };
        sufferScorn(self, observer, scornedRounds, act.rounds() >= 2, answered, SCORNED, "scorned");
    }

    /** Target's reaction to contempt: shock on first sight, then answer, numb hunch, or leave by stats and history. */
    private static void sufferScorn(YukkuriEntity target, YukkuriEntity source, int scornedRounds, boolean repeatedFromSameTaunter,
                                    boolean sameTick, float unease, String cause) {
        if (!target.isAlive()) return;
        boolean sameGroup = SettlementSociety.sameGroup(source, target);
        if (sameGroup) target.mind().addSlavePressure(unease, cause); else target.mind().add(unease, cause);
        var p = target.life().personality();
        boolean starving = target.life().nutrition() < 15 || !Reactions.free(target);
        var outcome = ScornLadder.chooseTarget(scornedRounds, repeatedFromSameTaunter,
                new ScornLadder.TargetProfile(p.boldness(), SocialDisposition.selfEsteem(target),
                        p.fear(source.getUUID()), starving, sameGroup),
                target.getRandom().nextDouble());
        if (outcome.avoidTaunter()) target.headwear().avoidTaunter(source.getUUID(), ScornLadder.AVOID_TAUNTER_TICKS);
        boolean fleeRequested = outcome.kind() == ScornLadder.TargetKind.LEAVE && !target.isPanicking() && mobile(target);
        if (outcome.kind() == ScornLadder.TargetKind.LEAVE) {
            if (!sameTick) {
                // The hurt is what it shows while it goes: one forced face through the flight, as a departure's walk-out holds its own.
                target.forceReaction(outcome.face(), "", FaceRules.Tier.MEDIUM);
                target.beat(outcome.beat(), "");
            }
            if (fleeRequested) target.fleeFrom(source);
        } else if (!sameTick && !target.groupInteraction().defense().active() && !target.fleeing()) {
            boolean shown = outcome.clip() != null
                    ? target.showReaction(outcome.clip(), outcome.face(), outcome.event(), outcome.clip().durationTicks(), FaceRules.Tier.MEDIUM)
                    : target.showReaction(outcome.face(), outcome.event(), FaceRules.Tier.ofTicks(80));
            if (shown) {
                if (!outcome.event().isEmpty()) target.getLookControl().setLookAt(source, 30, 30);
                target.beat(outcome.beat(), outcome.event());
            }
        }
        // An insult weighs less than being driven from a home (.5); a bold one fumes, a meek one is hurt and sad.
        if (!sameGroup) target.mind().feeling().wronged(source.getUUID(), .35f);
        GameplayLog.event(target, "contempt", "scorned source={} rounds={} outcome={} face={} event={} avoid={} fleeRequested={}",
                source.getUUID(), scornedRounds, outcome.kind().name().toLowerCase(Locale.ROOT), outcome.face(),
                outcome.event().isEmpty() ? "none" : outcome.event(), outcome.avoidTaunter(), fleeRequested);
    }

    /**
     * The face and line of the one being feared as a monster, with exactly {@code unease} added: the line is only spoken, so
     * the reaction event's own unease (MindLife.felt) is not added on top.
     */
    private static void suffer(YukkuriEntity target, YukkuriEntity source, String face, int ticks, float unease, String cause, boolean scorned) {
        if (!target.isAlive()) return;
        boolean sameGroup = SettlementSociety.sameGroup(source, target);
        boolean pitPressure = scorned && sameGroup;
        if (pitPressure) target.mind().addSlavePressure(unease, cause); else target.mind().add(unease, cause);
        if (!target.groupInteraction().defense().active() && !target.fleeing() && target.showReaction(face, "", FaceRules.Tier.ofTicks(ticks))) {
            if (!scorned || target.getRandom().nextInt(3) == 0) {
                target.getLookControl().setLookAt(source, 30, 30);
                target.speak(ReactionSpeech.contempt(sameGroup));
            }
        }
        // An insult weighs less than being driven from a home (.5); a bold one fumes, a meek one is hurt and sad.
        if (!pitPressure) target.mind().feeling().wronged(source.getUUID(), .35f);
    }
}
