package io.github.longshou.mcyukkuri.dialogue;

/** How a line takes its turn. Only a synchronized clip marker may replace a non-urgent breath on the beat. */
public enum SpeechMode {
    NORMAL, DEFERRED, SYNCHRONIZED;

    public boolean canSpeak(SpeechTiming timing, long now, int priority, boolean urgent) {
        return canSpeak(timing, now, priority, urgent, "");
    }

    public boolean canSpeak(SpeechTiming timing, long now, int priority, boolean urgent, String event) {
        return canSpeak(timing, now, priority, urgent, event, false);
    }

    public boolean canSpeak(SpeechTiming timing, long now, int priority, boolean urgent, String event, boolean freshCall) {
        return canSpeak(timing, now, priority, urgent, event, freshCall, false);
    }

    public boolean canSpeak(SpeechTiming timing, long now, int priority, boolean urgent, String event, boolean freshCall, boolean breaksRunning) {
        if (this == SYNCHRONIZED && !urgent)
            return now >= timing.end() || timing.ordinaryRunning(now);
        return timing.canSpeak(now, priority, urgent, event, freshCall, breaksRunning);
    }
}
