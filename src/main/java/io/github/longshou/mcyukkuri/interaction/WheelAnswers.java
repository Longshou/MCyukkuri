package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.dialogue.NativeDialogue;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.motor.MouthGates;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Set;
import net.minecraft.world.entity.player.Player;

/**
 * The pet's immediate, visible answer to a wheel click, shown once for every verb from the click path ({@link WheelService#act}): the
 * "I heard you" beat of an accepted verbal click, and the refusal that comes from the pet's own state. The beat is chosen by the pet's own
 * numbers ({@link AnswerBeat}); a click that continues a run of clicks shows a more visible beat and never more stats.
 */
final class WheelAnswers {
    /** The verbal clicks that are acknowledged on accept: ask, ask if good, stern question, scold, praise and the invitations. */
    private static final Set<CareAction> VERBAL = Set.of(CareAction.ASK, CareAction.ASK_GOOD, CareAction.QUESTION, CareAction.COLD, CareAction.PRAISE,
            CareAction.SING, CareAction.EXERCISE, CareAction.SHOW_RUMP, CareAction.LIE_COMMAND);
    /** Invitations to play: a refusal of one is the designed {@code invite_refuse} event. */
    private static final Set<CareAction> INVITE = Set.of(CareAction.SING, CareAction.EXERCISE, CareAction.SHOW_RUMP, CareAction.LIE_COMMAND);
    /** How long the pet stands and turns to the owner for the beat when it is free to. */
    private static final int ATTEND_TICKS = 24;
    /** Energy under which a pet is drowsy: it half wakes and turns slowly. */
    private static final float DROWSY_ENERGY = 30;
    private static Set<String> lined;

    private WheelAnswers() {}

    static boolean verbal(CareAction action) { return VERBAL.contains(action); }

    static AnswerBeat.Stats stats(YukkuriEntity pet, Player owner) {
        var personality = pet.life().personality();
        var life = pet.life();
        var id = pet.getUUID();
        long seed = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        return new AnswerBeat.Stats(SocialDisposition.ownerDread(pet, owner.getUUID()), pet.pet().obedience(), personality.selfControl(),
                personality.boldness(), personality.attachment(), personality.friendliness(), seed,
                life.isSleeping() || life.energy() < DROWSY_ENERGY, life.hasUrgentNeed());
    }

    /** True when the pet's mouth holds an item, bite, kit or child, so open-mouth smiling faces fall back to {@code closed_smile}. */
    static boolean mouthOccupied(YukkuriEntity pet) {
        var mouth = pet.component(YukkuriComponents.MOUTH);
        return MouthGates.wheelMouthOccupied(mouth.purpose(), mouth.kitInMouth(),
                !pet.getMouthItem().isEmpty(), !pet.getMouthBodyFood().isEmpty(),
                !pet.getCarriedItem().isEmpty(), ParentCarry.mouthCarrying(pet));
    }

    /** The designed line event when it has lines yet, else the existing one that stands in for it (until the dialogue package lands). */
    static String lineFor(AnswerBeat beat) {
        if (beat.event().isEmpty()) return "";
        if (lined == null) lined = NativeDialogue.events();
        return lined.contains(beat.event()) ? beat.event() : beat.interim();
    }

    /** Shows the beat with its line and optional bounded clip (only while free on the ground). The designed event's lines
     *  are split by the beat its numbers chose (the variant), so the line is picked in that variant and always fits the face;
     *  a stand-in or a shared event (afraid, busy) speaks by temperament and owner relation. */
    static boolean show(YukkuriEntity pet, AnswerBeat beat, Player listener) {
        String line = lineFor(beat);
        String face = AnswerBeat.closedIfMouthFull(beat.face(), mouthOccupied(pet));
        boolean playClip = beat.clip() != null && beat.clipTicks() > 0
                && !pet.operations().restrained() && !pet.isPassenger()
                && !pet.isInWaterOrBubble() && !pet.life().isSleeping();
        if (line.isEmpty() || line.equals(beat.interim())) {
            return playClip ? pet.showReaction(beat.clip(), face, line, beat.clipTicks(), beat.tier(), listener)
                    : pet.showReaction(face, line, beat.tier(), listener);
        }
        boolean shown = playClip ? pet.showReaction(beat.clip(), face, "", beat.clipTicks(), beat.tier(), listener)
                : pet.showReaction(face, "", beat.tier());
        if (shown) pet.speakCueTo(line, beat.variant(), listener);
        return shown;
    }

    /**
     * The pet turns to the owner: head always, body and stance when it is free to stop. Being addressed by its owner (called, scolded,
     * praised, questioned) stops the pet's own leisure first (T4: a song, a dance, exercise, a nuzzle ends, so the answer's clip and face
     * are not painted over a pose that is still singing); an invitation to play is no call to stop, and sleep, meals and duties keep their
     * own rules.
     */
    private static void turnTo(Player owner, YukkuriEntity pet, CareAction action) {
        pet.getLookControl().setLookAt(owner, 30, 30);
        if (pet.isPanicking()) pet.heed();
        if (!INVITE.contains(action) && pet.dailyLife().active()) {
            String activity = pet.dailyLife().activity();
            pet.dailyLife().stop();
            GameplayLog.event(pet, "interaction", "interrupted activity={} action={} player={}", activity, action.key(), owner.getUUID());
        }
        var life = pet.life();
        if (!life.isSleeping() && life.mealTicks() == 0 && !pet.dailyLife().active() && !pet.pet().busy() && !pet.isPassenger())
            pet.pet().conscience().attend(owner, ATTEND_TICKS);
    }

    /** An accepted verbal click, or one inside the throttle of the click before it: the pet turns and shows it heard. */
    static void acknowledge(Player owner, YukkuriEntity pet, CareAction action) {
        boolean escalated = pet.pet().care().clickContinues(pet.level().getGameTime(), action);
        var beat = AnswerBeat.ack(stats(pet, owner), action == CareAction.COLD || action == CareAction.QUESTION, escalated);
        turnTo(owner, pet, action);
        boolean shown = pet.showReaction(beat.face(), "", beat.tier());
        GameplayLog.event(pet, "interaction", "ack action={} latency=0 variant={} face={} shown={} escalated={} player={}",
                action.key(), beat.variant(), beat.face(), shown, escalated, owner.getUUID());
    }

    /** A refusal from the pet's own state: it says so itself, by its numbers, as an event of its own. */
    static void refused(Player owner, YukkuriEntity pet, CareAction action, String reason) {
        boolean escalated = pet.pet().care().clickContinues(pet.level().getGameTime(), action);
        var beat = AnswerBeat.refusal(reason, INVITE.contains(action), stats(pet, owner), escalated);
        turnTo(owner, pet, action);
        boolean shown = show(pet, beat, owner);
        GameplayLog.event(pet, "interaction", "event {} reason={} action={} variant={} face={} shown={} escalated={} player={}",
                beat.event(), reason, action.key(), beat.variant(), beat.face(), shown, escalated, owner.getUUID());
    }

    /** The plain praise that landed (E02): range-shifted beat and clip by the pet's numbers and {@code "warm"} fatigue. */
    static AnswerBeat praised(Player owner, YukkuriEntity pet, float fBefore) {
        var s = stats(pet, owner);
        boolean deep = AnswerBeat.praiseDeepened(s, fBefore);
        var beat = AnswerBeat.praised(s, fBefore, mouthOccupied(pet));
        GameplayLog.event(pet, "interaction", "event {} variant={} face={} clip={} f={} deep={} player={}",
                beat.event(), beat.variant(), beat.face(), beat.clip() == null ? "none" : beat.clip().id(),
                Math.round(fBefore * 100) / 100f, deep, owner.getUUID());
        return beat;
    }
}
