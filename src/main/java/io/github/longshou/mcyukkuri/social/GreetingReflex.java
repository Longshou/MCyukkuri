package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.dialogue.SpeechAddress;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.interaction.WheelService;
import io.github.longshou.mcyukkuri.mind.EmotionCourse;
import io.github.longshou.mcyukkuri.mind.EmotionEvent;
import io.github.longshou.mcyukkuri.mind.ForcedCall;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.predator.PreyEyes;
import io.github.longshou.mcyukkuri.settlement.DenBarrier;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.PunishmentReaction;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
    /** Minimum interval (ticks) between witness torment notifications triggered by one victim. */
    private static final int WITNESS_INTERVAL = 100;
    /** Gap (ticks) after the reflex line finishes before the after-beat surfaces. */
    private static final int AFTER_GAP = 6;
    /** Length (ticks, 1.2 s) of the player's spoken shout: repeat shouts during it are ignored server-side. */
    public static final long SHOUT_CALL_TICKS = 24L;
    private static final Map<ServerLevel, Map<UUID, Long>> SHOUT_UNTIL = new WeakHashMap<>();

    public enum State {
        GLAD("hello", "open_smile", YukkuriAction.GREET, null),
        SHY("greet_shy", "shy_peek", YukkuriAction.SHY, null),
        SLEEPY("greet_sleepy", "waking", YukkuriAction.GREET, After.STARTLE),
        MOUTH_FULL("greet_mouth_full", "mouth_full", YukkuriAction.GREET, null),
        HURT("greet_hurt", "squeezed_frown", YukkuriAction.BRACE, After.SOB),
        AFRAID("greet_afraid", "forced_smile_teary", YukkuriAction.TREMBLE, After.STARTLE),
        BEATEN("greet_beaten", "teary_frown", YukkuriAction.TREMBLE, After.SOB),
        ANGRY("greet_angry", "jaw_drag", YukkuriAction.PUFF, After.RESENT),
        EXHAUSTED("greet_exhausted", "winded_heavy", YukkuriAction.DROOP, null),
        TORMENT_PUZZLED("greet_puzzled", "confused_small", YukkuriAction.GREET, null),
        TORMENT_BOTHERED("greet_bothered", "annoyed", YukkuriAction.MOOD_FLICK, After.RESENT),
        TORMENT_PLEAD("greet_plead", "teary", YukkuriAction.BEG, After.SOB),
        TORMENT_BROKEN("greet_broken", "broken_howl", YukkuriAction.TREMBLE, After.WAIL);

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
        WAIL("greet_after_sob", "broken_swim", YukkuriAction.COWER),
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

    /** Whether this event is one of the reflex greetings (excluded from everyday silencing). */
    public static boolean isReflexEvent(String event) {
        return event != null && (event.startsWith("greet_") && !event.startsWith("greet_after_"));
    }

    /** Whether this event belongs to the greeting reflex or its short after-beat. */
    public static boolean isGreetingLineEvent(String event) {
        return isReflexEvent(event) || (event != null && event.startsWith("greet_after_"));
    }

    /** Whether a living juvenile or baby is nearby (care kin or visible within 8 blocks). */
    public static boolean hasBabyNear(YukkuriEntity entity) {
        if (!(entity.level() instanceof ServerLevel level)) return false;
        return !level.getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(8),
                y -> y != entity && y.isAlive() && !y.family().adult()
                        && (Bonds.careKin(entity, y) || Senses.sees(entity, y))).isEmpty();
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
     * Single query for "does this body remember being directly struck by this caller?"
     * Backed solely by {@code body.danger().offenseOf(caller)}; own owner slaps stay under {@link OwnerFear}.
     */
    public static boolean recentlyStruckBy(YukkuriEntity entity, UUID caller) {
        if (caller == null || entity.pet().ownedBy(caller)) return false;
        var offense = entity.danger().offenseOf(caller);
        return offense.active() && "struck_me".equals(offense.victimKind());
    }

    public static boolean isHiding(YukkuriEntity entity) {
        String id = entity.getBehaviorId();
        if (Behaviors.THREAT_HIDE.equals(id) || Behaviors.COVER_HIDE.equals(id)
                || entity.status().reactions().threat().stage() == ThreatReaction.Stage.HIDE) {
            return true;
        }
        var home = entity.habitat().shelter();
        return home != null && home.holds(entity) && DenBarrier.sealed(home);
    }

    public static boolean isFleeing(YukkuriEntity entity) {
        return entity.isPanicking() || entity.fleeing()
                || entity.status().reactions().threat().stage() == ThreatReaction.Stage.RETREAT;
    }

    /** Whether the body is actively hiding (threat/cover hide or sealed den) and unseen by a player caller; never true for peers. */
    public static boolean isHiddenFrom(YukkuriEntity entity, LivingEntity caller) {
        if (!(caller instanceof Player)) return false;
        return isHiding(entity) && (!Senses.sees(caller, entity) || PreyEyes.inCover(entity));
    }

    private static boolean tryBeginShout(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return false;
        long now = level.getGameTime();
        var byPlayer = SHOUT_UNTIL.computeIfAbsent(level, ignored -> new HashMap<>());
        long until = byPlayer.getOrDefault(player.getUUID(), Long.MIN_VALUE);
        if (now < until) {
            GameplayLog.limited(player, "social", "shout_cooldown", 20,
                    "greet shout ignored reason=calling player={} left={}", player.getUUID(), until - now);
            return false;
        }
        byPlayer.put(player.getUUID(), now + SHOUT_CALL_TICKS);
        return true;
    }

    /** Stagger delay (ticks) before a body answers an all-round shout: near and quick first, far, slow, timid and hidden later. */
    public static int shoutDelayTicks(double distance, int boldness, int intelligence, boolean hidden) {
        return GreetingMath.shoutDelayTicks(distance, boldness, intelligence, hidden);
    }

    /** Warmth multiplier for a GLAD greeting: an own pet that likes its owner answers a little warmer than a stranger. */
    public static float gladWarmth(boolean owned, int closeness) {
        return GreetingMath.gladWarmth(owned, closeness);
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

    /** Player right-click entry (in reach, everyone including the own pet). */
    public static Answered answerPlayer(YukkuriEntity entity, Player player) {
        return answer(entity, player, true, "click", false);
    }

    /** Scheduled reply from a body that heard the player's all-round shout. */
    public static Answered answerHail(YukkuriEntity entity, Player player) {
        return answer(entity, player, true, "hail", true);
    }

    /** Peer greeting entry (routes non-apology peer greetings through the exact same reflex). */
    public static Answered answerPeer(YukkuriEntity entity, YukkuriEntity peer, String why) {
        return answer(entity, peer, false, why, false);
    }

    /** Player right-click with empty hands on a body in sight out of arm's reach, up to {@link WheelService#VOICE} blocks. */
    public static void answerTargetedShout(ServerPlayer player, int entityId) {
        if (!player.isAlive() || player.isSpectator()
                || !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) return;
        if (!(player.level().getEntity(entityId) instanceof YukkuriEntity target) || !target.isAlive()
                || target.level() != player.level()) return;
        double distSq = player.distanceToSqr(target);
        if (distSq > WheelService.VOICE * WheelService.VOICE || !player.hasLineOfSight(target)) return;
        double reach = player.entityInteractionRange();
        if (distSq <= reach * reach) {
            target.social().clickedTalk(player);
            return;
        }
        if (!tryBeginShout(player)) return;
        notifyHuntersOfShout(player);
        if (target.life().isSleeping()) {
            GameplayLog.limited(target, "social", "shout_asleep", 40,
                    "greet shout unheard reason=asleep caller={}", player.getUUID());
            return;
        }
        var reply = answer(target, player, true, "shout", true);
        GameplayLog.event(target, "social", "greet shout target player={} accepted={} distance={}",
                player.getUUID(), reply.spoke(), Math.round(Math.sqrt(distSq) * 10) / 10.0);
    }

    /** Player shouts a greeting all round from the yard wheel: every awake body that hears answers, staggered by its own numbers. */
    public static void hailAll(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || !(player.level() instanceof ServerLevel level)) return;
        if (!tryBeginShout(player)) return;
        long now = level.getGameTime();
        var at = player.getEyePosition();
        int heard = 0, scheduled = 0, hunters = 0;
        for (var body : Senses.withinReach(level, at, Cue.OWNER_CALL, null)) {
            if (!Senses.hears(body, at, null, Cue.OWNER_CALL)) continue;
            heard++;
            if (body.profile().dangerToYukkuri()) {
                hunters++;
                body.predator().heardShout(player);
            }
            if (!canSpeak(body) || body.life().isSleeping()
                    || body.social().answeringPlayer(now) || body.social().hailScheduled(now)) continue;
            var p = body.life().personality();
            int delay = shoutDelayTicks(body.distanceTo(player), p.boldness(), p.intelligence(), isHiddenFrom(body, player));
            body.social().scheduleHail(player.getUUID(), now + delay);
            scheduled++;
        }
        GameplayLog.world(level, "social", "hail all player={} heard={} scheduled={} hunters={}",
                player.getUUID(), heard, scheduled, hunters);
    }

    /** Alerts predators within hearing of a shout so they decide by hunger, courage and hour whether to come and look. */
    private static void notifyHuntersOfShout(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) return;
        var at = player.getEyePosition();
        for (var body : Senses.withinReach(level, at, Cue.OWNER_CALL, null)) {
            if (!body.profile().dangerToYukkuri()) continue;
            if (Senses.hears(body, at, null, Cue.OWNER_CALL)) body.predator().heardShout(player);
        }
    }

    /**
     * Core reflex handler for player clicks, shouts, hails and peer greetings.
     * Unconscious, dying, stiff, inert, and broken-mind bodies stay silent.
     * While a body is still finishing a player greeting answer, further player greetings are ignored cleanly.
     */
    private static Answered answer(YukkuriEntity entity, LivingEntity caller, boolean directPlayer, String why, boolean shouted) {
        if (!canSpeak(entity)) {
            GameplayLog.limited(entity, "social", "greet_silent", 40,
                    "greet reflex silent caller={} why={} dying={} sleeping={} drugSleep={} nonYukkuri={}",
                    caller == null ? null : caller.getUUID(), why,
                    entity.body().dying(), entity.life().isSleeping(), entity.life().drugSleep(), entity.mind().nonYukkuri());
            return new Answered(false, State.GLAD, null, isFleeing(entity), isHiddenFrom(entity, caller));
        }

        long now = entity.level().getGameTime();
        if (directPlayer && entity.social().answeringPlayer(now)) {
            GameplayLog.limited(entity, "social", "greet_cooldown", 20,
                    "greet reflex ignored reason=answering caller={} why={}", caller == null ? null : caller.getUUID(), why);
            return new Answered(false, State.GLAD, null, isFleeing(entity), isHiddenFrom(entity, caller));
        }
        boolean woke = false;
        if (entity.life().isSleeping()) {
            if (shouted) return new Answered(false, State.SLEEPY, null, false, isHiddenFrom(entity, caller));
            woke = entity.life().wakeForGreeting(caller);
            if (!woke) return new Answered(false, State.SLEEPY, null, false, false);
        }

        boolean fleeing = isFleeing(entity);
        boolean hidden = directPlayer && isHiddenFrom(entity, caller);
        var outcome = entity.mind().forcedCall().press(ForcedCall.Kind.GREET, caller.getUUID(), now, false, profileOf(entity), !directPlayer);
        State state = resolveState(entity, caller, outcome, woke);
        if (hidden && (state == State.GLAD || state == State.SHY || state == State.EXHAUSTED || state == State.TORMENT_PUZZLED)) {
            state = State.AFRAID;
        }

        // Costs: glad greeting from someone safe leaves normal talk() warmth (never praise/teaching); an own pet that likes its owner is warmer.
        if (state == State.GLAD && directPlayer && caller instanceof Player player) {
            boolean owned = entity.pet().owned(player);
            float warm = gladWarmth(owned, entity.life().personality().relation(player.getUUID()).closeness());
            float factor = entity.life().personality().talk(player.getUUID(), true);
            if (factor > 0) {
                entity.dailyLife().comfort(Math.round(5 * factor * warm));
                entity.mind().easeScaled(Math.abs(EmotionEvent.COMFORTED.delta()) * warm, factor, "warm", player.getUUID());
            }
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

        // Hiding (or cover in grass) gives itself away when the reflex blurts out a greeting.
        if (hidden) revealHiding(entity, caller);

        // Speech admission: direct player greeting marks ownerAction so neighbor chatter / gap never swallows it;
        // any non-greeting line is cut cleanly (a running player greeting was already rejected above).
        if (directPlayer) entity.ownerAction();
        if (now < entity.speechEnd()) {
            entity.interruptSpeech();
        }

        String lineEvent = state.event;
        if (state == State.GLAD && !directPlayer && "first_meet".equals(why)) {
            lineEvent = "peer_stranger_greet";
        }
        String face = chooseFace(entity, caller, state, outcome, hidden, fleeing);
        YukkuriAction clip = hidden ? YukkuriAction.TREMBLE : chooseClip(entity, state);

        // Keep flight bodies on their run pose; a hidden body trembles in place with muffled audio and no bubble text (queued lines keep muffling).
        if (hidden) entity.muffleNextSpeech();
        if (hidden) {
            entity.getLookControl().setLookAt(caller, 20, 20);
            entity.forceReaction(clip, face, lineEvent, caller);
        } else if (fleeing) {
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

        // Schedule the after-reflex beat (startled at own mouth, sobbing, or resentful) and hold the answer cooldown through it.
        After after = chooseAfter(state, hidden, ownerSafeForAfter(entity, caller));
        long answerEnd = Math.max(fleeing ? now + 20 : now + clip.durationTicks(), entity.speechEnd());
        if (after != null) {
            long afterAt = Math.max(now + 30, entity.speechEnd()) + AFTER_GAP;
            entity.social().scheduleGreetAfter(caller.getUUID(), afterAt, after);
            answerEnd = Math.max(answerEnd, afterAt);
        } else {
            entity.social().clearGreetAfter();
        }
        if (directPlayer) {
            entity.social().markGreetAnswer(answerEnd);
        }

        GameplayLog.event(entity, "social",
                "greet reflex caller={} why={} state={} stage={} strain={} level={} streak={} face={} line={} hiding_giveaway={} muffled={} muffle_queued={} fleeing={}",
                caller.getUUID(), why, state, outcome.stage(),
                Math.round(outcome.strain() * 100) / 100f,
                Math.round(outcome.level() * 100) / 100f,
                outcome.streak(), face, lineEvent, hidden, entity.speechMuffled(), entity.hasQueuedMuffle(), fleeing);
        return new Answered(true, state, outcome, fleeing, hidden);
    }

    private static boolean ownerSafeForAfter(YukkuriEntity entity, LivingEntity caller) {
        return caller != null && entity.pet().ownedBy(caller.getUUID())
                && entity.humanRelation(caller) != SpeechAddress.HumanRelation.OWNER_HOSTILE;
    }

    private static String chooseFace(YukkuriEntity entity, LivingEntity caller, State state, ForcedCall.Outcome outcome,
                                     boolean hiding, boolean fleeing) {
        if (state == State.GLAD && caller instanceof YukkuriEntity peer) {
            return entity.social().peerGreetingFaceFor(peer);
        }
        var personality = entity.life().personality();
        if (state == State.GLAD) {
            return GreetingMath.gladFace(personality.relation(caller.getUUID()).closeness(), entity.pet().ownedBy(caller.getUUID()),
                    personality.temperament().cocky());
        }
        if (state == State.SHY) {
            var feeling = entity.mind().feeling();
            if (feeling.kind() == EmotionCourse.Kind.GRIEF && !feeling.fading()) return "forlorn";
            var contact = SocialDisposition.contact(entity, caller);
            return contact.wariness() >= 0.30 || contact.closeness() < 0 ? "wary_squint" : state.face;
        }
        if (state == State.SLEEPY && outcome.angry()) return "grumpy_wake";
        // The bold gape, the timid are uneasy.
        if (state == State.TORMENT_PUZZLED && personality.boldness() >= 50) return "confused";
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
        // The timid swallow their anger, the others throw it at the caller.
        if (state == State.ANGRY && personality.boldness() < 45) return "jaw_wave";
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
        long now = entity.level().getGameTime();
        var caller = resolveLiving(entity, callerId);
        boolean hidden = isHiddenFrom(entity, caller);
        boolean fleeing = isFleeing(entity);
        if (hidden) entity.muffleNextSpeech();
        if (!hidden && fleeing) {
            // While running, show only the after-beat face/line without overriding the run clip.
            entity.forceReaction(after.face, after.event, FaceRules.Tier.SHORT, caller);
        } else {
            entity.forceReaction(after.clip, after.face, after.event, caller);
        }
        entity.social().markGreetAnswer(Math.max(fleeing ? now + 20 : now + after.clip.durationTicks(), entity.speechEnd()));
        GameplayLog.limited(entity, "social", "greet_after", 40,
                "greet after-beat kind={} face={} line={} muffled={} muffle_queued={} caller={}",
                after, after.face, after.event, entity.speechMuffled(), entity.hasQueuedMuffle(), callerId);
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
