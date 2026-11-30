package io.github.longshou.mcyukkuri.plant;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyLife;

/** Who the stasis chiller turns into a manju: a shaved, bare-headed young Reimu or Marisa. */
public final class ManjuAdmission {
    /** All three hair parts gone (BodyLife.hairLoss bits 0-2). */
    public static final int SHAVED = 7;

    private ManjuAdmission() {}

    public static boolean ok(boolean reimuOrMarisa, boolean babyOrJuvenile, int hairLoss, boolean accessory, boolean nonYukkuri) {
        return reimuOrMarisa && babyOrJuvenile && (hairLoss & SHAVED) == SHAVED && !accessory && !nonYukkuri;
    }

    public static boolean ok(YukkuriEntity body) {
        var variant = body.getVariant();
        var stage = body.family().stage();
        return body.isAlive() && ok(variant == YukkuriVariant.REIMU || variant == YukkuriVariant.MARISA,
                stage == FamilyLife.Stage.BABY || stage == FamilyLife.Stage.JUVENILE, body.body().hairLoss(),
                body.life().hasAccessory(), body.mind().nonYukkuri());
    }
}
