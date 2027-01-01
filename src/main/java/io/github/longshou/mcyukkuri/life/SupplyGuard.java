package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.social.Temperament;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;

enum SupplyGuard {
    BOWL, WATER;

    boolean guards(Temperament occupant, int grade, boolean careParent, float need) {
        return guards(occupant, grade, careParent, need, false);
    }

    boolean guards(Temperament occupant, int grade, boolean careParent, float need, boolean spoiledBully) {
        if (spoiledBully) return true;
        if (grade >= 2 || careParent || !occupant.is(Gate.BOLDISH)) return false;
        return occupant.is(Gate.HARSH) || (this == WATER ? need >= 70 : need < 25);
    }
}
