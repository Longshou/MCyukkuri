package io.github.longshou.mcyukkuri.client;

import com.mojang.logging.LogUtils;
import io.github.longshou.mcyukkuri.command.OperatorHands;
import io.github.longshou.mcyukkuri.command.OperatorHands.Press;
import io.github.longshou.mcyukkuri.command.OperatorHands.Request;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The head and the hand of the player at the screen while a scene is recorded in the first person: it turns and walks to where the script puts
 * it the way a player does instead of jumping there, and presses the real keys for what the script asks ({@link OperatorHands}): it aims at
 * the body, holds the wheel's key, moves the pointer over the category to the action and lets go. Runs once per game tick.
 */
public final class FirstPersonDirector {
    /** The share of a turn still left it makes in one tick, and the most and the least it turns (degrees). */
    private static final float EASE = .24f, FASTEST = 13, SLOWEST = .35f;
    /** Blocks it walks in one tick; a farther way than {@link #CUT} is a cut to another place. */
    private static final double PACE = .2, CUT = 7;
    private static final float ON_TARGET = 2;

    private static long lastTick;
    private static float yaw, pitch, goalYaw, goalPitch;
    private static Vec3 at, goalAt;
    private static Request doing;
    /** Ticks since the request began, since a key went down, and since the wheel's key went down. */
    private static int step, pressed, open;
    private static boolean squeezing, set;

    private FirstPersonDirector() {}

    /** A new recording: nothing asked before counts any more. */
    public static void begin() {
        while (OperatorHands.next() != null) { }
        doing = null;
        set = false;
        lastTick = -1;
        pressed = 0;
        release();
    }

    private static void release() {
        var options = Minecraft.getInstance().options;
        options.keyAttack.setDown(false);
        options.keyUse.setDown(false);
        CareWheelClient.KEY.setDown(false);
        squeezing = false;
    }

    public static void tick() {
        var mc = Minecraft.getInstance();
        var self = mc.player;
        if (self == null || mc.level == null) return;
        if (set && mc.screen != null && !(mc.screen instanceof ReceivingLevelScreen)) {
            // A window over the picture holds the whole recording: it is shut and named in the log.
            LogUtils.getLogger().warn("[first-person] shut {} opened during {}", mc.screen.getClass().getSimpleName(), doing);
            mc.setScreen(null);
        }
        if (mc.level.getGameTime() == lastTick) return;
        lastTick = mc.level.getGameTime();
        follow(self);
        if (doing == null && (doing = OperatorHands.next()) != null) step = 0;
        if (doing != null && act(mc, self, doing, step++)) doing = null;
        move(self);
    }

    /** Wherever the server has just put it is where it goes and looks from now on. */
    private static void follow(LocalPlayer self) {
        if (!set) {
            set = true;
            yaw = goalYaw = self.getYRot();
            pitch = goalPitch = self.getXRot();
            at = goalAt = self.position();
            return;
        }
        if (self.position().distanceToSqr(at) > 1e-6) goalAt = self.position();
        if (Math.abs(Mth.wrapDegrees(self.getYRot() - yaw)) > .01f || Math.abs(self.getXRot() - pitch) > .01f) {
            goalYaw = self.getYRot();
            goalPitch = self.getXRot();
        }
        if (goalAt.distanceTo(at) > CUT) {
            at = goalAt;
            yaw = goalYaw;
            pitch = goalPitch;
        }
    }

    private static void move(LocalPlayer self) {
        if (!CareWheelHud.active()) {
            yaw += turn(Mth.wrapDegrees(goalYaw - yaw));
            pitch += turn(goalPitch - pitch);
        }
        var way = goalAt.subtract(at);
        at = way.length() <= PACE ? goalAt : at.add(way.normalize().scale(PACE));
        self.setPos(at);
        self.setDeltaMovement(Vec3.ZERO);
        self.setYRot(yaw);
        self.setXRot(pitch);
        self.setYHeadRot(yaw);
        self.yRotO = self.yHeadRotO = yaw;
        self.xRotO = pitch;
        self.xo = self.xOld = at.x;
        self.yo = self.yOld = at.y;
        self.zo = self.zOld = at.z;
    }

    private static float turn(float left) {
        float size = Math.abs(left);
        return size <= SLOWEST ? left : Math.signum(left) * Mth.clamp(size * EASE, SLOWEST, FASTEST);
    }

    /** One tick of what is asked; true once it is done. */
    private static boolean act(Minecraft mc, LocalPlayer self, Request request, int step) {
        if (squeezing && request.press() != Press.SQUEEZE) {
            // The fingers open first.
            mc.options.keyAttack.setDown(false);
            squeezing = false;
        }
        var target = mc.level.getEntity(request.targetId());
        if (target == null) {
            LogUtils.getLogger().warn("[first-person] {} has no body to act on", request);
            release();
            return true;
        }
        return switch (request.press()) {
            case WHEEL -> wheel(self, target, request.key(), step);
            case USE -> {
                boolean busy = HandHoldClient.held() != null || HandHoldClient.pointing() != null;
                if (step < 8 || !busy && !onTarget(self, target) && step < 40) yield false;
                yield press(mc.options.keyUse);
            }
            case ITEM -> {
                if (step < 12 || !onTarget(self, target) && step < 40) yield false;
                if (!press(mc.options.keyUse)) yield false;
                var server = mc.getSingleplayerServer();
                var uuid = self.getUUID();
                server.execute(() -> server.getPlayerList().getPlayer(uuid).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));
                yield true;
            }
            case TAP -> press(mc.options.keyAttack);
            case SQUEEZE -> {
                if (!squeezing) KeyMapping.click(mc.options.keyAttack.getKey());
                mc.options.keyAttack.setDown(true);
                squeezing = true;
                yield true;
            }
            case EASE -> true;
        };
    }

    /** A short press. True once the key is up again. */
    private static boolean press(KeyMapping key) {
        if (pressed++ == 0) {
            KeyMapping.click(key.getKey());
            key.setDown(true);
            return false;
        }
        if (pressed < 4) return false;
        key.setDown(false);
        pressed = 0;
        return true;
    }

    private static boolean onTarget(LocalPlayer self, Entity target) {
        var to = target.position().add(0, target.getBbHeight() * .55, 0).subtract(at.add(0, self.getEyeHeight(), 0));
        goalYaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
        goalPitch = (float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance()));
        return Math.abs(Mth.wrapDegrees(goalYaw - yaw)) < ON_TARGET && Math.abs(goalPitch - pitch) < ON_TARGET;
    }

    /** Aim, hold the key, over the category to the action, a moment on it, let go. */
    private static boolean wheel(LocalPlayer self, Entity target, String key, int step) {
        if (step == 0) open = 0;
        if (open == 0) {
            if (HandHoldClient.held() == null && !onTarget(self, target) && step < 40) return false;
            KeyMapping.click(CareWheelClient.KEY.getKey());
            CareWheelClient.KEY.setDown(true);
            open = 1;
            return false;
        }
        var places = CareWheelHud.places(key);
        if (places == null) {
            if (open++ < 40) return false;
            LogUtils.getLogger().warn("[first-person] no {} on the wheel of {}", key, target);
            CareWheelClient.KEY.setDown(false);
            return true;
        }
        open = Math.max(open, 41);
        int t = open++ - 41;
        double[] group = places[0], entry = places[1];
        if (t < 24) {
            double in = smooth((t - 3) / 5.0), out = smooth((t - 12) / 5.0);
            CareWheelHud.steer(Mth.lerp(out, group[0] * in, entry[0]), Mth.lerp(out, group[1] * in, entry[1]));
            return false;
        }
        CareWheelClient.KEY.setDown(false);
        return true;
    }

    private static double smooth(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
