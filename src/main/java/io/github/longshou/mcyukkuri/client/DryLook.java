package io.github.longshou.mcyukkuri.client;

import io.github.longshou.mcyukkuri.entity.YukkuriView;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;

/**
 * How a body that has lost its flesh (after a birth, from long hunger) comes to look it, and how it fills out again: it grows thinner and
 * duller over a few seconds, and the wrinkles are there with its next face, never from one frame to the next.
 */
final class DryLook {
    /** Ticks until it shows in full (project design). */
    private static final int OVER = 80;
    private static final Map<YukkuriView, DryLook> SEEN = new WeakHashMap<>();
    private int before, grade, skin;
    private long since;
    private String face = "";

    private DryLook(int grade) { before = this.grade = skin = grade; }

    static DryLook of(YukkuriView body) {
        int now = body.dryGrade();
        var look = SEEN.computeIfAbsent(body, key -> new DryLook(now));
        if (now != look.grade) {
            look.before = look.grade;
            look.grade = now;
            look.since = body.level().getGameTime();
            look.face = body.getExpressionId();
        }
        return look;
    }
    private float share(YukkuriView body, float partial) { return (float) Mth.smoothstep(Math.clamp((body.level().getGameTime() - since + partial) / OVER, 0f, 1f)); }

    /** The grade of the wrinkles in its face. */
    int skin(YukkuriView body) {
        if (skin != grade && (!body.getExpressionId().equals(face) || body.level().getGameTime() - since >= OVER)) skin = grade;
        return skin;
    }
    float width(YukkuriView body, float partial) {
        return Mth.lerp(share(body, partial), HairWoundAssets.drainWidth(before), HairWoundAssets.drainWidth(grade));
    }
    /** The colour its skin is dulled with. */
    int tint(YukkuriView body, float partial) {
        int from = HairWoundAssets.drainTint(before), to = HairWoundAssets.drainTint(grade), out = 0;
        float share = share(body, partial);
        for (int shift = 16; shift >= 0; shift -= 8) out |= Math.round(Mth.lerp(share, from >> shift & 255, to >> shift & 255)) << shift;
        return out;
    }
}
