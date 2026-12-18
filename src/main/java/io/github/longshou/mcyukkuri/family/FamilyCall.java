package io.github.longshou.mcyukkuri.family;

import java.util.UUID;

/** One spoken round. Its addressee, speaker and emission identify the reply, independently of either clip. */
record FamilyCall(UUID parent, UUID child, long spoken, long speechEnd, long end, Kind kind) {
    enum Kind { SEARCH, BECKON, GLASS }

    boolean live(long now) { return now >= spoken && now <= Math.max(end, speechEnd); }

    boolean beckonsAfter(long after, long now) {
        return kind == Kind.BECKON && spoken > after && live(now);
    }

    private long turn(long nextSpeech) {
        return kind == Kind.SEARCH ? nextSpeech : Math.max(speechEnd, nextSpeech);
    }

    boolean canAnswer(long now, long nextSpeech) {
        return live(now) && now >= turn(nextSpeech);
    }

    boolean canStillAnswer(long now, long nextSpeech) {
        return live(now) && live(Math.max(now, turn(nextSpeech)));
    }

    boolean accepts(FamilyCall reply, long now) {
        return equals(reply) && live(now);
    }
}
