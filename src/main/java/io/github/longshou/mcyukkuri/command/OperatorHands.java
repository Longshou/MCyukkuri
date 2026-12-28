package io.github.longshou.mcyukkuri.command;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The scripted owner of a scene filmed in the first person ({@code demo --view first}): the player at the screen is the owner itself, and
 * what the scene's script does with its hands is asked of that client, which presses the real keys and opens the real wheel
 * ({@code FirstPersonDirector}). Only the hidden recording client ever runs so; everywhere else the owner is a fake player acting at once.
 */
public final class OperatorHands {
    public enum Press { WHEEL, USE, SQUEEZE, EASE, TAP, ITEM, CUT, PROFILE }

    /** One thing asked of the hands: {@code key} names the wheel's entry. */
    public record Request(Press press, String key, int targetId) {}

    private static final Queue<Request> ASKED = new ConcurrentLinkedQueue<>();
    private static final Set<String> ON_WHEEL = Set.of("lift", "rub", "flick", "cold", "ask", "ask_good", "question", "praise", "sing", "exercise",
            "show_rump", "lie_command", "lay_down", "dislike", "take_accessory", "unwrap", "remove_badge");

    private OperatorHands() {}

    public static boolean firstPerson() { return Boolean.getBoolean("mcyukkuri.capture") && Boolean.getBoolean("mcyukkuri.capture.first"); }

    /** The next thing to do, taken from the queue; null when there is none. */
    public static Request next() { return ASKED.poll(); }

    /** Puts a scripted click on the player's hands; false when it is no matter of the mouse and the script does it itself. */
    static boolean ask(String item, YukkuriEntity target) {
        String key = item.toLowerCase(Locale.ROOT);
        var press = switch (key) {
            case "grip", "hand_squeeze" -> Press.SQUEEZE;
            case "hand_ease" -> Press.EASE;
            case "hand_stroke", "hand_beckon" -> Press.TAP;
            case "release", "hand_end", "cmd_free" -> Press.USE;
            default -> key.startsWith("wheel_") || key.startsWith("cmd_") || ON_WHEEL.contains(key) ? Press.WHEEL : null;
        };
        if (press == null) return false;
        ASKED.add(new Request(press, key.startsWith("wheel_") ? key.substring("wheel_".length()) : key, target.getId()));
        return true;
    }

    static void useItem(YukkuriEntity target) { ASKED.add(new Request(Press.ITEM, "", target.getId())); }

    static void cut(YukkuriEntity target, String site) { ASKED.add(new Request(Press.CUT, site, target.getId())); }

    static void profile(YukkuriEntity target) { ASKED.add(new Request(Press.PROFILE, "profile", target.getId())); }

    /** A real player's own client has to hear where the script has put it; a fake one has none. */
    static void placed(ServerPlayer player) {
        if (!(player instanceof FakePlayer)) player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
    }
}
