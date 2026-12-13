package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.body.BodyPart;
import io.github.longshou.mcyukkuri.body.BodyWound;
import io.github.longshou.mcyukkuri.body.WoundSurface;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.settlement.SettlementSociety;
import io.github.longshou.mcyukkuri.social.Bonds;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.YukkuriStatus;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/**
 * The one recognition test (docs/FEATURES.md). A yukkuri knows another by its accessory (komicolle 40720 No.11518847).
 * Without it, a clever observer still sees who it is; aquatic Marisa is the one innate exception. Neither route depends on
 * the observer's badge, kinship or friendship (user correction 2026-10-18). A parent that cannot see past the missing hat
 * treats its own child as a hatless stranger: no feeding, no defending, the same contempt; unless it saw (or heard) the hat
 * come off that young, which it remembers ({@link #wentBare}, user ruling).
 *
 * <p>Land observers recognise a hatless peer when their effective intelligence meets {@link Gate#SEES_PAST_HAT}.
 */
public final class Recognition {
    /** Project threshold: three active facial injuries, or any severe injury. */
    public static final int MONSTER_FACE_WOUNDS = 3;

    private Recognition() {}

    /** Aquatic Marisa knows the hatless as yukkuri by nature; other observers still need sufficient intellect. */
    public static boolean seesPastAccessory(YukkuriEntity observer) {
        return observer.profile().aquatic() || observer.life().personality().temperament().is(Gate.SEES_PAST_HAT);
    }

    /** A set-down or ridden physical hat is visible to other yukkuri; unresolved custody only calms its owner. */
    private static boolean custodiedInOwnHat(YukkuriEntity target) {
        var hat = PlacedHatEntity.find(target);
        return hat != null && target.distanceToSqr(hat) <= 64;
    }
    /** {@code observer} knows {@code target} as a yukkuri (and as itself, so kin as kin). */
    public static boolean recognizes(YukkuriEntity observer, YukkuriEntity target) { return via(observer, target) != null; }

    /**
     * How {@code observer} knows {@code target}, or null when it does not: the accessory on it or its own hat beside it, an observer
     * clever enough to see past a missing one, or a parent that saw (or heard) this young's hat come off and has known the bare
     * body since (user ruling: a dim parent that did not perceive the loss does not know its hatless young).
     */
    public static String via(YukkuriEntity observer, YukkuriEntity target) {
        if (observer == target) return "self";
        if (target.life().hasAccessory()) return "accessory";
        // A band of outcasts that travels together knows its own junk-covered member on sight (candidate C); an outsider still
        // goes by the hat alone, so this never reaches past the band's own membership.
        if (junkCovered(target) && SettlementSociety.sameBand(observer, target)) return "band_crew";
        if (custodiedInOwnHat(target)) return "own_hat";
        if (seesPastAccessory(observer)) return "sees_past";
        return observer.headwear().sawGoBare(target) ? "witnessed_loss" : null;
    }

    /**
     * {@code body}'s hat just left its head ({@code cause}): each parent that perceives it (sight, or the cry it gives) and could not
     * otherwise tell the bare body for its young remembers this loss. Only the parents of the young: other observers still go by the
     * hat (the contempt for the hatless stays the rule).
     */
    static void wentBare(YukkuriEntity body, String cause) {
        if (!(body.level() instanceof ServerLevel level) || !body.isAlive()) return;
        for (var witness : Senses.witnesses(level, body.getEyePosition(), null, Cue.ACCESSORY_CRY, body)) {
            var parent = witness.body();
            if (!Bonds.parentOf(parent, body) || seesPastAccessory(parent)) continue;
            parent.headwear().rememberBare(body.getUUID(), body.life().custody().since());
            GameplayLog.event(parent, "kin", "saw_bare parent={} young={} via={} cause={}", parent.getId(), body.getUUID(),
                    witness.via().name().toLowerCase(Locale.ROOT), cause);
        }
    }
    /** The observer cannot tell that this living hatless individual is a yukkuri; kin are no exception. */
    public static boolean unrecognizedHatless(YukkuriEntity observer, YukkuriEntity target) {
        return observer != target && target.isAlive() && !junkCovered(target) && !recognizes(observer, target);
    }
    public static boolean junkCovered(YukkuriEntity target) { return target.life().custody().junk() != null; }
    /** Unrecognised and nobody's property, not a predator: may be bullied, driven off or hunted (pets and owned are safe, C11). */
    public static boolean fairGame(YukkuriEntity observer, YukkuriEntity target) {
        return unrecognizedHatless(observer, target) && YukkuriStatus.identity(target).free() && !target.profile().dangerToYukkuri();
    }
    /** Remains are known as a yukkuri when the hat was on at death, or by an observer clever enough. */
    public static boolean remainsRecognized(YukkuriEntity observer, CompoundTag remains) {
        return !remains.contains("Accessory") || remains.getBoolean("Accessory") || seesPastAccessory(observer);
    }

    /** Count visibly damaged regions, rather than treating internal illness or low health as a torn appearance. */
    public static long damagedRegions(YukkuriEntity target) {
        if (target.body().wounds().isEmpty()) return 0;
        var mesh = WoundSurface.get(target.subspecies().assetId());
        return target.body().wounds().stream().filter(w -> w.severity() >= 2 && mesh.valid(w))
                .map(w -> BodyPart.of(mesh, w)).distinct().count();
    }
    private static boolean injury(BodyWound wound) {
        return switch (wound.kind()) {
            case SCRATCH, TEAR, DENT, SCORCH -> true;
            default -> false;
        };
    }
    /** Count individual active facial wounds, including light wounds; scars and dirt do not count. */
    public static long faceWounds(YukkuriEntity target) {
        if (target.body().wounds().isEmpty()) return 0;
        var mesh = WoundSurface.get(target.subspecies().assetId());
        return target.body().wounds().stream().filter(w -> injury(w) && mesh.valid(w))
                .filter(w -> BodyPart.of(mesh, w) == BodyPart.FRONT).count();
    }
    /** A grade-three active injury qualifies on any body region. */
    public static long severeWounds(YukkuriEntity target) {
        if (target.body().wounds().isEmpty()) return 0;
        var mesh = WoundSurface.get(target.subspecies().assetId());
        return target.body().wounds().stream().filter(w -> injury(w) && w.severity() >= 3 && mesh.valid(w)).count();
    }
    /** A living hatless body with three facial wounds or at least one severe injury. */
    public static boolean grotesque(YukkuriEntity target) {
        if (!target.isAlive() || target.life().hasAccessory() || junkCovered(target)) return false;
        return faceWounds(target) >= MONSTER_FACE_WOUNDS || severeWounds(target) > 0;
    }
}
