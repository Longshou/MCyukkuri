package io.github.longshou.mcyukkuri.entity.presentation;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.pet.PetScenes;
import io.github.longshou.mcyukkuri.social.BondLevels;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.TraceRecorder;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;

/**
 * The one entry of a performance: the body, a semantic id and its facts. The selector (simply {@code moments.json}) picks the row;
 * Java writes no face, clip, tick or tier. A form that cannot play the row's clip descends the fallback chain (clip base, then the
 * family's default row, then idle with the family's face); in this package the chain is only recorded, so nothing visible changes.
 */
public final class Performances {
    private static final Set<String> FALLBACKS = ConcurrentHashMap.newKeySet();

    public static boolean play(YukkuriEntity body, String semantic, Facts facts) {
        return play(body, semantic, facts, 0);
    }

    /** Show the reaction immediately even when the listener needs a moment to answer aloud. */
    public static boolean play(YukkuriEntity body, String semantic, Facts facts, int speechDelay) {
        String family = Moments.performanceFamily(semantic);
        String row = Moments.performanceRow(semantic, facts);
        if (!ExpressionClips.hasClip(body.assetId(), Moments.clip(row))) fallback(body, semantic, row, family);
        fit(body, semantic, row, family);
        boolean shown = body.showPerformance(feeling(semantic, row), row, face(semantic, facts), facts.line(), facts.listener(),
                facts.onSpoken(), facts.priority(), speechDelay);
        TraceRecorder.performed(body, semantic, row, facts, shown);
        return shown;
    }

    /**
     * {@link #play} for one of several bodies that meet the same event on the same tick (a family, a party, the witnesses of one hit):
     * each answers after its own noticing time ({@link #notice}), so they do not start the same face and line in one frame (G4). The
     * row is still chosen by each body's own facts when it plays.
     */
    public static void playNoticed(YukkuriEntity body, String semantic, Facts facts) {
        PetScenes.later(body, notice(body), () -> {
            if (body.isAlive() && !play(body, semantic, facts) && facts.onSpoken() != null)
                facts.onSpoken().accept(false);
        });
    }

    /** The quickest and slowest noticing time (ticks) and the individual spread on top: one second at most, so the answer still reads as
     *  the answer to the event, and at least a few ticks apart between a quick and a slow body so their beats do not start as one. */
    private static final int NOTICE_QUICK = 2, NOTICE_SLOW = 16, NOTICE_SPREAD = 5;

    /** How long this body takes to take in an event: the bold and clever (Temperament.curious) quickest, plus its own fixed spread. */
    public static int notice(YukkuriEntity body) {
        double quick = body.life().personality().temperament().curious();
        var id = body.getUUID();
        int spread = (int) Math.floorMod(id.getMostSignificantBits() ^ id.getLeastSignificantBits(), (long) NOTICE_SPREAD + 1);
        return NOTICE_QUICK + (int) Math.round((NOTICE_SLOW - NOTICE_QUICK) * (1 - quick)) + spread;
    }

    /**
     * The relation fact of {@code body} to {@code party}, the one an event happened to (G3, P1: a witness reacts by its relation, below
     * the party): {@code kin} for a recognised mate or care kin, {@code friend} for a recognised attached friend, else none ("").
     */
    public static String relation(YukkuriEntity body, YukkuriEntity party) {
        if (!(body.level() instanceof ServerLevel level) || !body.life().canRecognize(party)) return "";
        if (Bonds.careOrMate(body, party)) return "kin";
        return YukkuriWorldData.get(level).affinity(body.getUUID(), party.getUUID()) >= BondLevels.AFFINITY_ATTACHED ? "friend" : "";
    }

    /**
     * The face the same facts select, for a beat or a log that names the face the performance declares before it may be refused: the
     * row's opening face, stepped down to what the entry says is felt ({@link PresentationFit#cap}).
     */
    public static String face(String semantic, Facts facts) {
        String row = Moments.performanceRow(semantic, facts);
        return PresentationFit.cap(PresentationFit.RULES, Moments.face(row, 0, Moments.familyFace(Moments.performanceFamily(semantic))),
                PresentationFit.feeling(PresentationFit.RULES, feeling(semantic, row)));
    }

    /** The clip the same facts select, for a beat or a log that names the action the performance declares before it may be refused. */
    public static String clip(String semantic, Facts facts) {
        return Moments.clip(Moments.performanceRow(semantic, facts));
    }

    /**
     * The feeling key of a selected row ({@link PresentationFit#feeling}): the entry's classification describes its default row; a row a
     * fact chose ({@code when}: a scared, a bold, a fled individual) is that individual's own feeling, so only its tears are checked.
     */
    private static String feeling(String semantic, String row) {
        return row.equals(Moments.performanceDefault(semantic)) ? semantic : semantic + PresentationFit.CHOSEN;
    }

    /** The `[presentation] fit` trace of the selected row against the entry's cause and the body's form and stage: log only. */
    private static void fit(YukkuriEntity body, String semantic, String row, String family) {
        String authored = Moments.face(row, 0, Moments.familyFace(family));
        var entry = PresentationFit.feeling(PresentationFit.RULES, feeling(semantic, row));
        String shown = PresentationFit.cap(PresentationFit.RULES, authored, entry);
        if (!shown.equals(authored))
            GameplayLog.limited(body, "presentation", "cap:" + semantic, 200, "fit enforced reason=cause rule={} semantic={} row={} face={} shown={} entry={}",
                    PresentationFit.RULES.cites().get("cause"), semantic, row, authored, shown, entry);
        for (var misfit : PresentationFit.entry(PresentationFit.RULES, semantic, row, shown,
                Moments.clip(row), body.assetId(), !body.isBaby()))
            GameplayLog.limited(body, "presentation", misfit.key(), 200, "fit {}", PresentationFit.line(PresentationFit.RULES, misfit));
    }

    /** One line per form and row (a missing clip is a data gap, not a per-call event). */
    private static void fallback(YukkuriEntity body, String semantic, String row, String family) {
        String target = target(body.assetId(), Moments.clip(row), family);
        if (FALLBACKS.add(body.assetId()+'|'+row))
            GameplayLog.event(body, "presentation", "presentation_fallback semantic={} row={} form={} target={}",
                    semantic, row, body.assetId(), target);
    }

    private static String target(String asset, String clip, String family) {
        for (String base = Moments.clipBase(clip); !base.isEmpty(); base = Moments.clipBase(base))
            if (ExpressionClips.hasClip(asset, base)) return "clip_base:"+base;
        String row = Moments.familyDefault(family);
        return ExpressionClips.hasClip(asset, Moments.clip(row)) ? "family_default:"+row : "idle:"+Moments.familyFace(family);
    }

    private Performances() {}
}
