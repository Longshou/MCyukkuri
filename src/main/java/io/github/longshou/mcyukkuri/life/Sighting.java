package io.github.longshou.mcyukkuri.life;

import java.util.function.Supplier;

/**
 * Where an errand would go, as the body last saw it: the passive clock looks (paced, and only while the want is plausible), the
 * chooser's offer reads {@link #get} (nothing to search, nothing written), and the want's begin {@link #take}s it. A want with no
 * sighting is not offered, so a search that finds nothing never cuts the work below it.
 */
public final class Sighting<T> {
    private T seen;
    private long staleAt, nextLook;

    /** Looks again when the pace allows (a fresh result replaces the old one; a miss keeps nothing). */
    public void look(long now, int every, int keep, Supplier<T> scan) {
        if (seen != null && now >= staleAt) seen = null;
        if (now < nextLook) return;
        nextLook = now + every;
        seen = scan.get();
        staleAt = now + keep;
    }

    /** What the last look found while it is fresh, else null. Reads only. */
    public T get(long now) { return seen != null && now < staleAt ? seen : null; }

    /** The sighting handed to its errand: gone afterwards, so the next errand needs a new look. */
    public T take(long now) {
        var found = get(now);
        seen = null;
        return found;
    }

    /** Forgets what was seen (the look runs again at its next pace). */
    public void forget() { seen = null; }
}
