package io.github.longshou.mcyukkuri.dialogue;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/** Server-only transient admission state; deliberately never saved in entity NBT. */
public final class SpeechTiming {
    private long start, end, next, quiet;
    private int priority = -1;
    private boolean addressed;
    private String event = "";
    private final Map<String, Integer> openMatters = new HashMap<>();

    /**
     * No line starts while one runs, except an urgent one (wounds, fright, loss: its own natural priority is 3 or more, never a floor a
     * caller gave it) of a higher priority than the line it breaks in on. Inside the gap after a finished line, a new urgent event enters
     * at once while repeats of the same cry keep the gap. After an ordinary line (priority below 2) a further quiet keeps chatter apart.
     */
    private boolean available(long now, int incomingPriority, boolean urgent, String incomingEvent, boolean freshCall, boolean breaksRunning) {
        if (now < end) return breaksRunning || urgent && incomingPriority > priority;
        if (urgent && (freshCall || distinct(incomingEvent))) return true;
        if (now < opens(incomingPriority)) return urgent && incomingPriority > priority;
        return !(now < quiet && incomingPriority < 2);
    }

    /** What a body goes on to say after its own cry belongs to that cry: a beat follows it after a breath, any other line after the gap. */
    private long opens(int incomingPriority) { return incomingPriority == 2 && priority >= 3 ? end + SpeechTurn.TURN_BREATH : next; }

    /** Whether {@code incomingEvent} is a named event other than the one this body spoke last. */
    public boolean distinct(String incomingEvent) {
        return incomingEvent != null && !incomingEvent.isEmpty() && !incomingEvent.equals(event);
    }

    /** Whether a line opened on this exact tick (so a same-hit secondary trigger does not queue behind it). */
    public boolean startedAt(long now) { return end > 0 && start == now; }

    /** Whether a line may start now (the body's own turn among its neighbours is checked beside this, in {@code YukkuriEntity}).
     *  Whether a refused line waits or ends is decided there too. */
    public boolean canSpeak(long now, int incomingPriority, boolean urgent) {
        return canSpeak(now, incomingPriority, urgent, "");
    }

    public boolean canSpeak(long now, int incomingPriority, boolean urgent, String incomingEvent) {
        return canSpeak(now, incomingPriority, urgent, incomingEvent, false);
    }

    public boolean canSpeak(long now, int incomingPriority, boolean urgent, String incomingEvent, boolean freshCall) {
        return available(now, incomingPriority, urgent, incomingEvent, freshCall, false);
    }

    public boolean canSpeak(long now, int incomingPriority, boolean urgent, String incomingEvent, boolean freshCall, boolean breaksRunning) {
        return available(now, incomingPriority, urgent, incomingEvent, freshCall, breaksRunning);
    }

    /** Whether the speaker is between lines: nothing running and the gap after the last one over. */
    public boolean idle(long now) { return now >= next; }

    /** The first tick a line of {@code incomingPriority} may start: after the last line (and, below a performance floor, after its
     *  chatter quiet); {@code now} itself when that is already past. A beat that must be heard defers to this tick. */
    public long nextStart(long now, int incomingPriority) {
        return nextStart(now, incomingPriority, false, "");
    }

    public long nextStart(long now, int incomingPriority, boolean urgent, String incomingEvent) {
        return nextStart(now, incomingPriority, urgent, incomingEvent, false);
    }

    public long nextStart(long now, int incomingPriority, boolean urgent, String incomingEvent, boolean freshCall) {
        return nextStart(now, incomingPriority, urgent, incomingEvent, freshCall, false);
    }

    public long nextStart(long now, int incomingPriority, boolean urgent, String incomingEvent, boolean freshCall, boolean breaksRunning) {
        if (breaksRunning) return now;
        if (urgent && (freshCall || distinct(incomingEvent))) return incomingPriority > priority ? now : Math.max(now, end);
        return Math.max(now, Math.max(opens(incomingPriority), incomingPriority < 2 ? quiet : 0));
    }

    /**
     * The first tick a non-urgent line that answers the owner's own act may start: it ignores the gap and the chatter quiet after the
     * running line and cuts a running line below the urgent rank once that line has been heard for {@code dwell} ticks (so click spam does
     * not stutter). A running urgent line (a cry, rank 3 or more) is cut only by an urgent line (the ordinary urgent path), so the reply
     * waits for its end. {@code now} itself when nothing runs.
     */
    public long ownerStart(long now, int dwell) {
        if (now >= end) return now;
        return priority >= 3 ? end : Math.max(now, Math.min(end, start + dwell));
    }

    /** Keeps the door shut at least until {@code until}: a nearby line still fading staggers the retry. */
    public void defer(long until) { quiet = Math.max(quiet, until); }

    public boolean admit(long now, int duration, int incomingPriority, boolean urgent) {
        return admit(now, duration, incomingPriority, urgent, "");
    }

    public boolean admit(long now, int duration, int incomingPriority, boolean urgent, String incomingEvent) {
        return admit(now, duration, incomingPriority, urgent, incomingEvent, false);
    }

    public boolean admit(long now, int duration, int incomingPriority, boolean urgent, String incomingEvent, boolean freshCall) {
        return admit(now, duration, incomingPriority, urgent, incomingEvent, freshCall, false);
    }

    public boolean admit(long now, int duration, int incomingPriority, boolean urgent, String incomingEvent, boolean freshCall, boolean breaksRunning) {
        if (!available(now, incomingPriority, urgent, incomingEvent, freshCall, breaksRunning)) return false;
        begin(now, duration, incomingPriority, false, incomingEvent);
        return true;
    }

    /** {@code toPerson}: the line is an answer to a person, which another such answer does not talk over. */
    public void begin(long now, int duration, int incomingPriority, boolean toPerson) {
        begin(now, duration, incomingPriority, toPerson, "");
    }

    public void begin(long now, int duration, int incomingPriority, boolean toPerson, String spokenEvent) {
        priority = incomingPriority;
        addressed = toPerson;
        event = spokenEvent == null ? "" : spokenEvent;
        start = now;
        end = now + duration;
        next = end + 30 + duration / 2;
        quiet = end + gap(duration, incomingPriority);
    }

    /** The quiet after a line before the next ordinary line: longer after chatter, the line's own length after a performance line. */
    static int gap(int duration, int priority) {
        return priority == 0 ? 200 : priority == 1 ? 120 : 30 + duration / 2;
    }
    public long end() { return end; }
    /** Event id of the most recently begun line (empty when none or interrupted). */
    public String event() { return event; }
    /** Whether the last line begun was an answer to a person. */
    public boolean addressed() { return addressed; }
    /** Whether an ordinary line (below the urgent rank of cries, 3) is still being said. */
    public boolean ordinaryRunning(long now) { return now < end && priority < 3; }
    public record Matter(String key, int severity) {}

    public static boolean humanMatterSemantic(String semantic) {
        return "fear.human_retreat".equals(semantic) || "anger.human_retreat".equals(semantic)
                || "fear.human_watch".equals(semantic) || "anger.human_cower".equals(semantic)
                || "fear.cower".equals(semantic)
                || "joy.human_greeting".equals(semantic) || "fear.human_greeting_wary".equals(semantic)
                || "sad.beg_food".equals(semantic) || "joy.mood_turn".equals(semantic);
    }

    public static int humanPhaseRank(String phase, String semantic) {
        if (phase != null && !phase.isEmpty()) {
            return switch (phase) {
                case "noticed", "looked" -> 1;
                case "wary" -> 2;
                case "draw_back", "approached", "held" -> 3;
                case "ended" -> 4;
                default -> 2;
            };
        }
        return "fear.human_retreat".equals(semantic) ? 3 : "fear.human_watch".equals(semantic) ? 1 : 2;
    }

    /** Morning rested wake uses {@code awake_morning} during Minecraft morning (23000..23999 or 0..5999); otherwise {@code awake}. */
    public static String awakeEvent(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        return (t < 6000L || t >= 23000L) ? "awake_morning" : "awake";
    }

    /** Resolves the episode matter key and severity shared by every speech path (returns null for ungated events). */
    public static Matter matterFor(String semantic, String event, String listenerId, String reason, String phase,
                                   int coldSeverity, int hungrySeverity) {
        return matterFor(semantic, event, listenerId, true, reason, phase, coldSeverity, hungrySeverity);
    }

    /** Resolves the episode matter key and severity; {@code humanListener} prevents predator/yukkuri listeners from entering the {@code human:} namespace. */
    public static Matter matterFor(String semantic, String event, String listenerId, boolean humanListener, String reason, String phase,
                                   int coldSeverity, int hungrySeverity) {
        String sem = semantic == null ? "" : semantic;
        String ev = event == null ? "" : event;
        String rsn = reason == null ? "" : reason;
        String ph = phase == null ? "" : phase;
        boolean hasListener = listenerId != null && !listenerId.isEmpty();
        if ("sad.cold_complaint".equals(sem) || sem.isEmpty() && NativeDialogue.isColdEvent(ev)) {
            return new Matter("cold", Math.max(1, coldSeverity));
        }
        if (NativeDialogue.isHungryEvent(ev) && (sem.isEmpty() || "sad.forage_hungry".equals(sem) || "sad.child_hungry".equals(sem)
                || "sad.infant_starvation".equals(sem) || "sad.house_hungry".equals(sem)
                || "sad.quarrel_child_hungry".equals(sem))) {
            return new Matter("hungry", Math.max(1, hungrySeverity));
        }
        // Key human matters by person AND reason so a new reason (e.g. came_running) is never silenced by stranger_near.
        if (humanListener && hasListener && (humanMatterSemantic(sem) || !rsn.isEmpty())) {
            String reasonKey = !rsn.isEmpty() ? rsn : (!sem.isEmpty() ? sem : ev);
            return new Matter("human:" + listenerId + ":" + reasonKey, humanPhaseRank(ph, sem));
        }
        if ("sad.wait_child".equals(sem) && hasListener) {
            return new Matter("wait_child:" + listenerId, 1);
        }
        if ("owner_lost".equals(ev)) {
            return new Matter("owner_lost", 1);
        }
        if ("sad.child_lost".equals(sem) || "sad.child_missing".equals(sem)
                || "fear.lost_parent".equals(sem) || "sad.search_lost_parent".equals(sem)
                || sem.isEmpty() && NativeDialogue.isLostParentEvent(ev)) {
            return new Matter("lost_parent", 1);
        }
        if (NativeDialogue.isProtectTauntEvent(ev) || "kin_stand".equals(ev) || "kin_beg".equals(ev)
                || "anger.protect_taunt".equals(sem)) {
            int sev = "kin_stand".equals(ev) ? 3 : "kin_beg".equals(ev) ? 1 : 2;
            return new Matter(hasListener ? "protect:" + listenerId : "protect", sev);
        }
        if ("shaken_after".equals(ev)) {
            return new Matter("shaken_after", 1);
        }
        if ("child_spotted".equals(ev) || "child_sees_parent".equals(ev)) {
            return new Matter(hasListener ? "spotted:" + listenerId : "spotted:" + ev, 1);
        }
        if ("reunion_relief".equals(ev) || "reunion_brief".equals(ev) || "reunion_scold".equals(ev)
                || "reunion_comfort".equals(ev) || "reunion_home".equals(ev) || "reunion_child".equals(ev)
                || "kin_returned".equals(ev)) {
            return new Matter((hasListener ? "reunion:" + listenerId : "reunion") + ":" + ev, 1);
        }
        return null;
    }

    /** Chorus-only key for held-kin witness lines: caps nearby crowd voices without writing a lasting open-matter block. */
    public static String chorusKey(String event, String listenerId) {
        if (!isHeldKinEvent(event)) return "";
        return listenerId != null && !listenerId.isEmpty() ? "held_kin:" + listenerId : "held_kin";
    }

    private static boolean isHeldKinEvent(String event) {
        return event != null && switch (event) {
            case "kin_lift_dare_not", "kin_held_fear", "kin_lift_follow", "kin_held_creep",
                 "kin_held_follow", "kin_lift_plead", "kin_held_plead", "kin_lift_protest",
                 "kin_held_scold", "kin_lift_attack", "kin_held_ram",
                 "kin_plea_nuzzle", "kin_plea_kowtow", "kin_plea_cry", "kin_charge",
                 "kin_plea_nuzzle_more", "kin_plea_kowtow_more", "kin_plea_cry_more", "kin_charge_more",
                 "kin_held_weep" -> true;
            default -> false;
        };
    }

    // An open matter holds how far it has got at its worst severity: 2s-1 the reaction has been shown and its words are still owed,
    // 2s they have been said. So a restarted act does not show its opening again, and a line that waits for its turn is still said.

    private static int owed(int severity) { return 2 * severity - 1; }
    private static int voiced(int severity) { return 2 * severity; }
    private int reached(String key) { return openMatters.getOrDefault(key, 0); }

    /** Pure read: whether a line about {@code key} at {@code severity} is still to be said. */
    public boolean allowsMatter(String key, int severity) {
        return key == null || key.isEmpty() || reached(key) < voiced(severity);
    }

    /** Records that the line was said; returns false when the same matter at equal or worse severity had been voiced already. */
    public boolean admitMatter(String key, int severity) {
        if (key == null || key.isEmpty()) return true;
        if (!allowsMatter(key, severity)) return false;
        openMatters.put(key, voiced(severity));
        return true;
    }

    /** Records that the reaction opening this matter has been shown, whether or not its words have been heard yet. */
    public void openMatter(String key, int severity) { openMatters.merge(key, owed(severity), Math::max); }

    /** Pure read: whether this matter has had its opening at {@code severity} or worse. */
    public boolean matterOpened(String key, int severity) { return reached(key) >= owed(severity); }

    /** As {@link #matterOpened}, of any matter whose key starts with {@code prefix}. */
    public boolean openedUnder(String prefix, int severity) {
        return openMatters.entrySet().stream().anyMatch(m -> m.getKey().startsWith(prefix) && m.getValue() >= owed(severity));
    }

    public void clearMatter(String key) {
        if (key != null && !key.isEmpty()) openMatters.remove(key);
    }

    public void clearMatchingMatters(Predicate<String> resolved) { openMatters.keySet().removeIf(resolved); }

    public void clearAllMatters() { openMatters.clear(); }

    public void interrupt() { start = end = next = quiet = 0; priority = -1; event = ""; }
}
