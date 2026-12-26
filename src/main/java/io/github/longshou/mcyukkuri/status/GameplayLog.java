package io.github.longshou.mcyukkuri.status;

import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Server-side event context and bounded throttling; never owns or changes gameplay state. */
public final class GameplayLog {
    private static final Map<Entity, Map<String, Window>> WINDOWS = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<String, Window>> WORLD_WINDOWS = new WeakHashMap<>();

    private GameplayLog() {}
    public static void forget(ServerLevel level, Set<UUID> ids) {
        WINDOWS.keySet().removeIf(entity -> ids.contains(entity.getUUID()));
        WORLD_WINDOWS.remove(level);
    }

    /** Detail switch for per-frame sampling ("[aqdiag]"); off by default: {@code /yukkuri aqdiag on|off} or -Dmcyukkuri.aqdiag=true. */
    private static volatile boolean detail = Boolean.getBoolean("mcyukkuri.aqdiag");
    private static final Map<String, Long> DETAIL_LAST = new HashMap<>();

    public static boolean detailEnabled() { return detail; }

    public static LiteralArgumentBuilder<CommandSourceStack> detailCommand() {
        return Commands.literal("aqdiag").requires(source -> source.hasPermission(2))
                .then(Commands.literal("on").executes(context -> { detail = true; context.getSource().sendSuccess(() -> Component.literal("aqdiag logging on"), false); return 1; }))
                .then(Commands.literal("off").executes(context -> { detail = false; context.getSource().sendSuccess(() -> Component.literal("aqdiag logging off"), false); return 1; }));
    }

    /** Detail line for {@code key} at most once per {@code minTicks} game ticks (0: every call); only while the detail switch is on. */
    public static void detail(Entity at, String key, int minTicks, String message) {
        if (!detail || at == null || at.level().isClientSide) return;
        long now = at.level().getGameTime();
        if (minTicks > 0) {
            Long before = DETAIL_LAST.get(key);
            if (before != null && now - before < minTicks) return;
            DETAIL_LAST.put(key, now);
            if (DETAIL_LAST.size() > 2048) DETAIL_LAST.clear();
        }
        MCYukkuri.LOGGER.info("[aqdiag] t={} {}: {}", now, key, message);
    }

    public static String at(Vec3 p) {
        return p == null ? "null" : String.format(Locale.ROOT, "(%.2f,%.2f,%.2f)", p.x, p.y, p.z);
    }

    /** Finite transactions and actual transitions should call this only after the result is known. */
    public static void event(Entity source, String category, String message, Object... values) {
        if (source == null || source.level().isClientSide) return;
        event(source, category, message, 0, values);
    }

    private static void event(Entity source, String category, String message, int suppressed, Object... values) {
        Object[] args = new Object[7 + values.length];
        args[0] = category;
        args[1] = source instanceof YukkuriEntity y ? y.getVariant().assetId() : source.getType().getDescriptionId();
        args[2] = source.getId();
        args[3] = source.getUUID();
        args[4] = source.level().getGameTime();
        args[5] = source.level().dimension().location();
        args[6] = source.blockPosition().toShortString();
        System.arraycopy(values, 0, args, 7, values.length);
        MCYukkuri.LOGGER.info("[{}] {} #{} uuid={} t={} dim={} pos={} " + message, args);
        TraceRecorder.event(source, category, message, suppressed, values);
        TraceRecorder.ringLog(source, category, message, values);
    }

    /** Repeated automatic refusals: stable per-entity keys, with suppressed count on the next emitted line. */
    public static void limited(Entity source, String category, String key, int minTicks, String message, Object... values) {
        int suppressed = admit(source, category, key, minTicks);
        if (suppressed >= 0) limitedEvent(source, category, suppressed, message, values);
    }

    /** Evaluates diagnostic-only values synchronously after admission. */
    public static void limited(Entity source, String category, String key, int minTicks, String message, Supplier<Object[]> values) {
        int suppressed = admit(source, category, key, minTicks);
        Object[] arguments = Window.arguments(suppressed, values);
        if (arguments != null) limitedEvent(source, category, suppressed, message, arguments);
    }

    /** Checks the window before the caller builds expensive observation values. A negative result skips the line. */
    public static int admit(Entity source, String category, String key, int minTicks) {
        if (source == null || source.level().isClientSide) return -1;
        Map<String, Window> windows = WINDOWS.computeIfAbsent(source, ignored -> new HashMap<>());
        return Window.enter(windows, source.level().getGameTime(), category, key, minTicks);
    }

    /** Emits once after a successful {@link #admit} for this source and category. */
    public static void limitedEvent(Entity source, String category, int suppressed, String message, Object... values) {
        event(source, category, message + suffix(suppressed), suppressed, values);
    }

    /** Transactions without a live entity must include their stable token, group or block identity. */
    public static void world(ServerLevel level, String category, String message, Object... values) {
        world(level, category, message, 0, values);
    }

    private static void world(ServerLevel level, String category, String message, int suppressed, Object... values) {
        Object[] args = new Object[3 + values.length];
        args[0] = category;
        args[1] = level.getGameTime();
        args[2] = level.dimension().location();
        System.arraycopy(values, 0, args, 3, values.length);
        MCYukkuri.LOGGER.info("[{}] t={} dim={} " + message, args);
        TraceRecorder.world(level, category, message, suppressed, values);
        TraceRecorder.ringWorldLog(level, category, message, values);
    }

    public static void worldLimited(ServerLevel level, String category, String key, int minTicks, String message, Object... values) {
        int suppressed = admitWorld(level, category, key, minTicks);
        if (suppressed >= 0) world(level, category, message + suffix(suppressed), suppressed, values);
    }

    public static void worldLimited(ServerLevel level, String category, String key, int minTicks, String message, Supplier<Object[]> values) {
        int suppressed = admitWorld(level, category, key, minTicks);
        Object[] arguments = Window.arguments(suppressed, values);
        if (arguments != null) world(level, category, message + suffix(suppressed), suppressed, arguments);
    }

    private static int admitWorld(ServerLevel level, String category, String key, int minTicks) {
        Map<String, Window> windows = WORLD_WINDOWS.computeIfAbsent(level, ignored -> new HashMap<>());
        return Window.enter(windows, level.getGameTime(), category, key, minTicks);
    }

    static String format(String message, Object... values) {
        StringBuilder out = new StringBuilder();
        int from = 0;
        for (Object value : values) {
            int marker = message.indexOf("{}", from);
            if (marker < 0) break;
            out.append(message, from, marker).append(String.valueOf(value));
            from = marker + 2;
        }
        return out.append(message.substring(from)).toString();
    }

    private static String suffix(int suppressed) { return suppressed == 0 ? "" : " (suppressed=" + suppressed + ")"; }

    static final class Window {
        private static final int MAX_KEYS = 64;
        private final long tick;
        private int suppressed;
        private Window(long tick) { this.tick = tick; }

        static int enter(Map<String, Window> windows, long now, String category, String key, int minTicks) {
            String slot = category + ":" + key;
            Window previous = windows.get(slot);
            if (previous != null && now >= previous.tick && now - previous.tick < Math.max(1, minTicks)) {
                if (previous.suppressed < Integer.MAX_VALUE) previous.suppressed++;
                return -1;
            }
            int suppressed = previous == null ? 0 : previous.suppressed;
            if (previous == null && windows.size() >= MAX_KEYS) windows.clear();
            windows.put(slot, new Window(now));
            return suppressed;
        }

        static Object[] arguments(int suppressed, Supplier<Object[]> values) {
            return suppressed < 0 ? null : values.get();
        }
    }
}
