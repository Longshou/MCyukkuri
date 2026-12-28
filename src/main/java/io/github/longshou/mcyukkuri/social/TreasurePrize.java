package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import java.util.UUID;

/** A kept treasure two young housemates both want to play with: wanted by boredom, more by the one it belongs to. */
record TreasurePrize(PlacedTreasureEntity display) implements Contest.Prize {
    @Override public String kind() { return "treasure"; }
    @Override public String where() { return display.blockPosition().toString(); }
    @Override public boolean present(YukkuriEntity probe) { return display.isAlive() && !display.isRemoved(); }
    @Override public int need(YukkuriEntity body) { return body.dailyLife().boredom(); }
    @Override public int importance(YukkuriEntity body) {
        return (int) Math.round(15 + 30 * SocialDisposition.ramp(body.dailyLife().boredom(), 10, 90) + (display.belongsTo(body) ? 20 : 0));
    }
    @Override public String winLine() { return "contest_won_toy"; }
    @Override public boolean admits(YukkuriEntity body) { return !body.family().adult(); }
    /** Children squabbling over a toy puff and complain; they do not knock each other about. */
    @Override public boolean playOnly() { return true; }
    @Override public void settle(YukkuriEntity body, boolean won, UUID rival) { body.treasure().contested(display, won); }
}
