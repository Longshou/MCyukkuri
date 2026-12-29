package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import java.util.ArrayDeque;
import java.util.function.Consumer;

/**
 * What one body did to another as seen by the other: an offer is only a cue on the receiver, and the receiver's own deciding pass
 * (once it sees or hears the source) applies its half - hurt, fright, contact memory. The source never writes the receiver's state.
 */
public final class PeerCues {
    private static final int KEPT = 4;
    private record Entry(YukkuriEntity source, Cue cue, Consumer<YukkuriEntity> reaction) {}
    private final YukkuriEntity body;
    private final ArrayDeque<Entry> cues = new ArrayDeque<>();

    public PeerCues(YukkuriEntity body) { this.body = body; }

    /** Offer {@code reaction}: it runs on the receiving body, in its deciding pass, if it perceives {@code source} by then. */
    public void offer(YukkuriEntity source, Consumer<YukkuriEntity> reaction) {
        offer(source, Cue.PUFF, reaction);
    }

    /** As {@link #offer(YukkuriEntity, Consumer)}, hearing {@code source} with {@code cue}'s carry range. */
    public void offer(YukkuriEntity source, Cue cue, Consumer<YukkuriEntity> reaction) {
        if (cues.size() < KEPT) cues.add(new Entry(source, cue, reaction));
    }

    /** The receiver's deciding pass. */
    public void decide() {
        for (Entry entry; (entry = cues.poll()) != null; ) {
            var source = entry.source();
            if (source.isAlive() && source.level() == body.level()
                    && (Senses.sees(body, source) || Senses.hears(body, Senses.soundPoint(source), null, entry.cue()))) entry.reaction().accept(body);
        }
    }
}
