package io.github.longshou.mcyukkuri.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client-only switches; nothing here affects server state. */
public final class ClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue WOUND_PERF_LOG;
    private static final ModConfigSpec.IntValue WHEEL_USES;
    /** How often the wheel has to have been used before its first-use hint stops showing. */
    static final int WHEEL_LEARNED = 2;
    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("render");
        WOUND_PERF_LOG = builder.comment("Log wound rendering cost ([render], INFO, about every 5 seconds). Default off.")
                .define("woundPerfLog", false);
        builder.pop();
        builder.push("hints");
        WHEEL_USES = builder.comment("Times the care wheel has been used; the first-use hint shows below 2.")
                .defineInRange("wheelUses", 0, 0, WHEEL_LEARNED);
        builder.pop();
        SPEC = builder.build();
    }
    static boolean woundPerfLog() { return SPEC.isLoaded() && WOUND_PERF_LOG.get(); }
    static boolean wheelLearned() { return SPEC.isLoaded() && WHEEL_USES.get() >= WHEEL_LEARNED; }
    static void wheelUsed() {
        if (!SPEC.isLoaded() || wheelLearned()) return;
        WHEEL_USES.set(WHEEL_USES.get() + 1);
        SPEC.save();
    }
    private ClientConfig() {}
}
