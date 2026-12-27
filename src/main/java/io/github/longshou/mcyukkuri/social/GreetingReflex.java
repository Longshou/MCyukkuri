package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.ForcedCall;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * The yukkuri greeting reflex (user 12-27): whoever hears itself greeted must answer with the greeting
 * before it can think — in fear, anger, tears, pain, with a full mouth, woken from sleep, hiding (giving itself away),
 * or mid-flight (calling over its shoulder while running on). Only bodies unable to speak stay silent.
 *
 * <p>Repeated calls flow through {@link ForcedCall}, the same escalation mechanism used by unwanted naming.
 * After the reflex line finishes, the true feeling surfaces as a short after-beat.
 */
public final class GreetingReflex {
    /** Window (ticks, 30 s) during which a recent blow from this caller counts as "just beaten by them". */
    private static final int RECENT_BLOW_TICKS = 600;
    /** Minimum ticks before a second rapid greeting click cuts an already-playing greeting line (prevents click-spam stuttering). */
    private static final int CUT_MIN_PLAYED = 10;
    /** Minimum interval (ticks) between witness torment notifications triggered by one victim. */
    private static final int WITNESS_INTERVAL = 100;
    /** Gap (ticks) after the reflex line finishes before the after-beat surfaces. */
    private static final int AFTER_GAP = 6;

    public enum State {
        GLAD("hello", "open_smile", YukkuriAction.GREET, null),
        SHY("greet_shy", "shy_peek", YukkuriAction.SHY, null),
        SLEEPY("greet_sleepy", "waking", YukkuriAction.GREET, After.STARTLE),
        MOUTH_FULL("greet_mouth_full", "mouth_full", YukkuriAction.GREET, null),
        HURT("greet_hurt", "squeezed_frown", YukkuriAction.BRACE, After.SOB),
        AFRAID("greet_afraid", "forced_smile_teary", YukkuriAction.TREMBLE, After.STARTLE),
        BEATEN("greet_beaten", "teary_frown", YukkuriAction.TREMBLE, After.SOB),
        ANGRY("greet_angry", "angry", YukkuriAction.PUFF, After.RESENT),
        EXHAUSTED("greet_exhausted", "sleepy", YukkuriAction.DROOP, null),
        TORMENT_PUZZLED("greet_puzzled", "confused_small", YukkuriAction.GREET, null),
        TORMENT_BOTHERED("greet_bothered", "annoyed", YukkuriAction.MOOD_FLICK, After.RESENT),
        TORMENT_PLEAD("greet_plead", "teary", YukkuriAction.BEG, After.SOB),
        TORMENT_BROKEN("greet_broken", "squeezed_sob", YukkuriAction.TREMBLE, After.SOB);

        public final String event;
        public final String face;
        public final YukkuriAction clip;
        final After after;

        State(String event, String face, YukkuriAction clip, After after) {
            this.event = event;
            this.face = face;
            this.clip = clip;
            this.after = after;
        }
    }

    public enum After {
        STARTLE("greet_after_startle", "blurted_clamp", YukkuriAction.MOOD_FLICK),
        SOB("greet_after_sob", "squeezed_sob", YukkuriAction.COWER),
        RESENT("greet_after_resent", "hmph", YukkuriAction.SULK);

        final String event;
        final String face;
        final YukkuriAction clip;

        After(String event, String face, YukkuriAction clip) {
            this.event = event;
            this.face = face;
            this.clip = clip;
        }
    }

    /** Result returned to {@link YukkuriSocial#clickedTalk} / {@link YukkuriSocial#answerGreeting}. */
    public record Answered(boolean spoke, State state, ForcedCall.Outcome outcome, boolean fleeing, boolean hiding) {}

    private GreetingReflex() {}

    /** Whether this event is one of the reflex greetings (excluded from everyday silencing and eligible for cut-in). */
    public static boolean isReflexEvent(String event) {
        return event != null && (event.startsWith("greet_") && !event.startsWith("greet_after_"));
    }

    /**
     * Bodies that cannot speak do not answer: dead, dying, frozen stiff, inert, unconscious (drugged sleep),
     * or broken beyond mind (non-yukkuri / locked mute). Red-eyed Myon DOES speak — as its wordless short sound via {@code YukkuriEntity#say}.
     */
    public static boolean canSpeak(YukkuriEntity entity) {
        return !entity.level().isClientSide
                && entity.isAlive()
                && !entity.body().dying()
                && !entity.coldStiff()
                && !entity.inert()
                && !entity.mind().nonYukkuri()
                && !entity.mind().muted()
                && entity.life().drugSleep() <= 0;
    }

    public static ForcedCall.Profile profileOf(YukkuriEntity entity) {
        var p = entity.life().personality();
        var stage = entity.family().stage();
        return new ForcedCall.Profile(
                p.boldness(), p.friendliness(), p.selfControl(), p.attachment(), p.intelligence(),
                stage == io.github.longshou.mcyukkuri.family.FamilyLife.Stage.BABY,
                stage == io.github.longshou.mcyukkuri.family.FamilyLife.Stage.JUVENILE);
    }

    /**
     * Single query for "was I just struck by this caller?" (wp-danger-1227 replaces the backing lookup with lasting memory).
     */
    public static boolean recentlyStruckBy(YukkuriEntity entity, UUID caller) {
        if (caller == null) return false;
        var last = entity.getLastHurtByMob();
        if (last != null && last.getUUID().equals(caller) && entity.tickCount - entity.getLastHurtByMobTimestamp() <= RECENT_BLOW_TICKS) {
            return true;
        }
        if (entity.mind().since(caller, "wounded") <= RECENT_BLOW_TICKS) return true;
        return "struck_me".equals(entity.person().harmedKind(caller));
    }

    public static boolean isHiding(YukkuriEntity entity) {
        String id = entity.getBehaviorId();
        return Behaviors.THREAT_HIDE.equals(id) || Behaviors.COVER_HIDE.equals(id)
                || entity.status().reactions().threat().stage() == ThreatReaction.Stage.HIDE;
    }

    public static boolean isFleeing(YukkuriEntity entity) {
        return entity.isPanicking() || entity.fleeing()
                || entity.status().reactions().threat().stage() == ThreatReaction.Stage.RETREAT;
    }

    /** Applies the call's soft/meal interruptions without stopping life-critical flight or hiding. */
    public static void interruptForCall(YukkuriEntity entity, LivingEntity caller, ForcedCall.Outcome outcome) {
        if (isFleeing(entity) || isHiding(entity)) return;
        if (outcome.interruptSoft()) {
            if (entity.dailyLife().active()) entity.dailyLife().stop();
            if (entity.playLife().active()) entity.playLife().stop();
            entity.social().stopPlayIfActive();
        }
        if (outcome.interruptMeal() && entity.life().mealTicks() > 0) {
            entity.life().interrupt();
        }
    }

    /** Deducts energy clamped to 0 (unlike spendEnergy, which refuses when energy < cost). */
    public static void drainEnergy(YukkuriEntity entity, float cost) {
        if (cost <= 0f) return;
        if (!entity.life().spendEnergy(cost)) {
            entity.life().setNeed("energy", Math.max(0f, entity.life().energy() - cost));
        }
    }

    /**
     * Resolves the greeting state from the body's live condition, recent hurt by {@code caller}, and escalation stage.
     * Purely reads existing stats and never mutates world state.
     */
    public static State resolveState(YukkuriEntity entity, LivingEntity caller, ForcedCall.Outcome outcome, boolean wokeFromSleep) {
        UUID callerId = caller == null ? null : caller.getUUID();
        var p = entity.life().personality();
        var relation = p.relation(callerId);
        int fear = relation.fear();
        int closeness = relation.closeness();
        boolean owned = callerId != null && entity.pet().ownedBy(callerId);
        var speechRel = caller == null ? null : entity.humanRelation(caller);
        boolean ownerSafe = owned && speechRel != SpeechAddress.HumanRelation.OWNER_HOSTILE;
        double ownerDread = callerId == null ? 0 : SocialDisposition.ownerDread(entity, callerId);
        var ownerStance = owned ? SocialDisposition.ownerStance(entity, callerId) : null;
        double wariness = caller == null ? 0 : SocialDisposition.contact(entity, caller).wariness();
        var feeling = entity.mind().feeling();
        boolean ragesAt = callerId != null && feeling.ragesAt(callerId);
        boolean struck = recentlyStruckBy(entity, callerId);
        boolean mouthFull = entity.mouthObstructed() || entity.life().mealTicks() > 0;
        boolean pain = entity.body().healthRatio() <= 0.6f || entity.body().condition().painSeverity() > 0
                || entity.body().condition().needsPainExpression();
        // Stranger wariness alone makes a greeting shy/guarded rather than panicked AFRAID (which requires real fear/danger).
        boolean afraid = fear >= 30 || ownerDread >= OwnerFear.SHRINK_DREAD
                || isFleeing(entity) || isHiding(entity)
                || (feeling.kind() == EmotionCourse.Kind.TERROR && !feeling.fading());
        boolean angryTemper = outcome.angry() && !ownerSafe;
        boolean exhausted = entity.life().energy() < 25f;

        if (outcome.stage() == ForcedCall.Stage.BROKEN) return State.TORMENT_BROKEN;
        if (struck) {
            if (!ownerSafe && (ragesAt || (angryTemper && fear < 45 && !feeling.subdued() && entity.body().healthRatio() > 0.55f))) {
                return State.ANGRY;
            }
            return State.BEATEN;
        }
        if (outcome.stage() == ForcedCall.Stage.PLEADING) {
            return angryTemper ? State.ANGRY : State.TORMENT_PLEAD;
        }
        if (mouthFull) return State.MOUTH_FULL;
        if (wokeFromSleep) return State.SLEEPY;
        if (pain) return State.HURT;
        if (afraid) return State.AFRAID;
        if (!ownerSafe && (ragesAt || feeling.kind() == EmotionCourse.Kind.RAGE || closeness < -10
                || (angryTemper && (outcome.stage() == ForcedCall.Stage.BOTHERED || wariness >= 0.35)))) {
            return State.ANGRY;
        }
        if (outcome.stage() == ForcedCall.Stage.BOTHERED) return State.TORMENT_BOTHERED;
        if (outcome.stage() == ForcedCall.Stage.PUZZLED) return State.TORMENT_PUZZLED;
        if (exhausted) return State.EXHAUSTED;
        if (p.boldness() < 35 || wariness >= 0.30 || closeness < 0
                || ownerStance == OwnerFear.Stance.TORN
                || (feeling.kind() == EmotionCourse.Kind.GRIEF && !feeling.fading())) {
            return State.SHY;
        }
        return State.GLAD;
    }

    /** Player right-click entry (non-owned) and forced greeting entry. */
    public static Answered answerPlayer(YukkuriEntity entity, Player player) {
        return answer(entity, player, true, "click");
    }

    /** Peer greeting entry (routes non-apology peer greetings through the exact same reflex). */
    public static Answered answerPeer(YukkuriEntity entity, YukkuriEntity peer, String why) {
        return answer(entity, peer, false, why);
    }

    /**
     * Core reflex handler for both player clicks and peer greetings.
     * Unconscious, dying, stiff, inert, and broken-mind bodies stay silent.
     */
    private static Answered answer(YukkuriEntity entity, LivingEntity caller, boolean directPlayer, String why) {
        if (!canSpeak(entity)) {
            GameplayLog.limited(entity, "social", "greet_silent", 40,
                    "greet reflex silent caller={} why={} dying={} sleeping={} drugSleep={} nonYukkuri={}",
                    caller == null ? null : caller.getUUID(), why,
                    entity.body().dying(), entity.life().isSleeping(), entity.life().drugSleep(), entity.mind().nonYukkuri());
            return new Answered(false, State.GLAD, null, isFleeing(entity), isHiding(entity));
        }

        long now = entity.level().getGameTime();
        boolean woke = false;
        if (entity.life().isSleeping()) {
            woke = entity.life().wakeForGreeting(caller);
            if (!woke) return new Answered(false, State.SLEEPY, null, false, false);
        }

        boolean fleeing = isFleeing(entity);
        boolean hiding = isHiding(entity);
        var outcome = entity.mind().forcedCall().press(ForcedCall.Kind.GREET, caller.getUUID(), now, false, profileOf(entity));
        State state = resolveState(entity, caller, outcome, woke);

        // Costs: glad greeting from someone safe leaves normal talk() warmth; every non-glad/repeated call costs stress, energy, and trust.
        if (state == State.GLAD && directPlayer && caller instanceof Player player) {
            float factor = entity.life().personality().talk(player.getUUID(), true);
            if (factor > 0) {
                entity.dailyLife().comfort(Math.round(5 * factor));
                entity.mind().easeScaled(Math.abs(EmotionEvent.COMFORTED.delta()), factor, "warm", player.getUUID());
            }
            entity.pet().care().praise(player);
        } else {
            float unease = outcome.uneaseDelta();
            // Even a single unwanted greeting right after being beaten or terrified adds mild stress.
            if (unease <= 0 && (state == State.BEATEN || state == State.AFRAID || state == State.HURT)) {
                unease = 2.0f;
            }
            if (unease > 0) entity.mind().add(unease, "forced_greet");
            drainEnergy(entity, outcome.energyCost());
            if (outcome.closenessDelta() != 0 || outcome.fearGain() != 0) {
                entity.life().personality().relationshipChanged(caller.getUUID(), outcome.closenessDelta(), outcome.fearGain());
            }
        }

        interruptForCall(entity, caller, outcome);

        // Punishment learning & witness reaction (reuses PunishmentReaction without duplicating it).
        if (outcome.torment() && (outcome.countPunishment() || entity.social().canLogGreetWitness(now, WITNESS_INTERVAL))) {
            entity.social().markGreetWitness(now);
            PunishmentReaction.forcedCall(entity, caller, outcome, "forced_greet");
        }

        // Hiding gives itself away when the reflex blurts out a greeting.
        if (hiding) revealHiding(entity, caller);

        // Speech admission: direct player greeting marks ownerAction so neighbor chatter / gap never swallows it;
        // if an older greeting or non-dying line is mid-speech, cut it cleanly so the reflex answers at once.
        if (directPlayer) entity.ownerAction();
        String running = entity.spokenEvent();
        boolean runningGreet = "hello".equals(running) || (running != null && running.startsWith("greet_"));
        if (now < entity.speechEnd() && (!runningGreet || now - entity.speechStart() >= CUT_MIN_PLAYED)) {
            entity.interruptSpeech();
        }

        String lineEvent = state.event;
        if (state == State.GLAD && !directPlayer && "first_meet".equals(why)) {
            lineEvent = "peer_stranger_greet";
        }
        String face = chooseFace(entity, caller, state, hiding, fleeing);
        YukkuriAction clip = chooseClip(entity, state);

        // Keep flight and hiding bodies on their movement/cover pose; only show the face + look back + line.
        if (fleeing || hiding) {
            entity.getLookControl().setLookAt(caller, 20, 20);
            entity.forceReaction(face, lineEvent, FaceRules.Tier.SHORT, caller);
        } else {
            if (state == State.GLAD && !directPlayer) {
                entity.social().applyGreetingBody(clip.id());
            } else if (state == State.GLAD || state == State.SHY || state == State.SLEEPY
                    || state == State.MOUTH_FULL || state == State.TORMENT_PUZZLED) {
                entity.social().applyGreetingBody(clip.id());
            }
            entity.getLookControl().setLookAt(caller, 30, 30);
            entity.forceReaction(clip, face, lineEvent, caller);
        }

        // Schedule the after-reflex beat (startled at own mouth, sobbing, or resentful).
        After after = chooseAfter(state, hiding, ownerSafeForAfter(entity, caller));
        if (after != null) {
            long end = Math.max(now + 30, entity.speechEnd());
            entity.social().scheduleGreetAfter(caller.getUUID(), end + AFTER_GAP, after);
        } else {
            entity.social().clearGreetAfter();
        }

        GameplayLog.event(entity, "social",
                "greet reflex caller={} why={} state={} stage={} strain={} level={} streak={} face={} line={} hiding_giveaway={} fleeing={}",
                caller.getUUID(), why, state, outcome.stage(),
                Math.round(outcome.strain() * 100) / 100f,
                Math.round(outcome.level() * 100) / 100f,
                outcome.streak(), face, lineEvent, hiding, fleeing);
        return new Answered(true, state, outcome, fleeing, hiding);
    }

    private static boolean ownerSafeForAfter(YukkuriEntity entity, LivingEntity caller) {
        return caller != null && entity.pet().ownedBy(caller.getUUID())
                && entity.humanRelation(caller) != SpeechAddress.HumanRelation.OWNER_HOSTILE;
    }

    private static String chooseFace(YukkuriEntity entity, LivingEntity caller, State state, boolean hiding, boolean fleeing) {
        if (state == State.GLAD && caller instanceof YukkuriEntity peer) {
            return entity.social().peerGreetingFaceFor(peer);
        }
        if (state == State.MOUTH_FULL) {
            boolean worried = isFleeing(entity) || isHiding(entity) || entity.mind().unease() >= 40f
                    || entity.life().personality().fear(caller.getUUID()) >= 20;
            return worried ? "mouth_full_worried" : "mouth_full";
        }
        // Eyes screwed up and smiling: only while the blow itself still stings, never as the face it keeps.
        if ((state == State.HURT || state == State.BEATEN) && entity.hurtTime > 0) return "forced_smile_pain";
        // Out of its wits: the grin freezes on the face.
        if (state == State.AFRAID && entity.mind().feeling().kind() == EmotionCourse.Kind.TERROR && !entity.mind().feeling().fading()) {
            return "forced_smile_stiff";
        }
        if (state == State.AFRAID && !fleeing && !hiding && entity.life().personality().boldness() < 40) {
            return "fawn_aside";
        }
        if (state == State.EXHAUSTED && entity.mind().unease() >= 45f) {
            return "teary_pant";
        }
        return state.face;
    }

    private static YukkuriAction chooseClip(YukkuriEntity entity, State state) {
        if (state == State.ANGRY && entity.getVariant().isPredator()) {
            return YukkuriAction.STAMP; // predators never puff (PERFORMANCE_RULES M1)
        }
        return state.clip;
    }

    private static After chooseAfter(State state, boolean hiding, boolean ownerSafe) {
        if (hiding) return After.STARTLE;
        if (state == State.TORMENT_BOTHERED && ownerSafe) return After.STARTLE;
        return state.after;
    }

    private static void revealHiding(YukkuriEntity entity, LivingEntity caller) {
        if (!(entity.level() instanceof ServerLevel level)) return;
        for (var witness : Senses.witnesses(level, entity.getEyePosition(), null, Cue.HOUSEMATE_VOICE, entity)) {
            var listener = witness.body();
            if (listener.profile().dangerToYukkuri() && listener.isAlive() && !listener.inert()) {
                listener.predator().heardPrey(entity);
            }
        }
        GameplayLog.event(entity, "social", "greet reflex gave away hiding caller={} pos={}",
                caller.getUUID(), GameplayLog.at(entity.position()));
    }

    /** Plays the short true-feeling after-beat once the reflex greeting finishes. */
    static void playAfter(YukkuriEntity entity, UUID callerId, After after) {
        if (!canSpeak(entity) || entity.life().isSleeping()) return;
        if (isFleeing(entity)) {
            // While running, show only the after-beat face/line without overriding the run clip.
            entity.forceReaction(after.face, after.event, FaceRules.Tier.SHORT, resolveLiving(entity, callerId));
            return;
        }
        entity.forceReaction(after.clip, after.face, after.event, resolveLiving(entity, callerId));
        GameplayLog.limited(entity, "social", "greet_after", 40,
                "greet after-beat kind={} face={} line={} caller={}", after, after.face, after.event, callerId);
    }

    private static LivingEntity resolveLiving(YukkuriEntity entity, UUID id) {
        if (id == null || !(entity.level() instanceof ServerLevel level)) return null;
        return level.getEntity(id) instanceof LivingEntity living ? living : null;
    }

    /** Ensures the event id has a priority registered (checked by tests). */
    public static int priorityOf(State state) {
        return NativeDialogue.priority(state.event);
    }

    /** Whether {@code entity} may pick harsh {@code cocky} slur variants in {@code greet_angry} toward {@code caller}. */
    public static boolean allowsGreetSlur(YukkuriEntity entity, UUID caller) {
        if (caller != null && entity.pet().ownedBy(caller)) return false;
        if (entity.status().identity().companion()) return false;
        var p = entity.life().personality();
        return p.temperament().cocky() >= 0.35 && p.boldness() >= 60;
    }
}
