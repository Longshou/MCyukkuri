package io.github.longshou.mcyukkuri.client.capture;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.client.Camera;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.interaction.CareMenu;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.scores.ScoreHolder;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.lwjgl.glfw.GLFW;

/** Opt-in render-target recorder. Scene actions still run through the museum's normal start functions. */
public final class MuseumCapture {
    private record Scene(String id, String field, int[] ticks, int[][] chunks, String view, String[] reads, JsonObject settings) {}
    private record Frame(int requested, long tick, long gameTime, long poseFrame, double seconds, String file,
                         boolean visible, boolean focused, boolean cameraReady, CaptureScreen.MagnifierFrame magnifier) {}
    private static final Gson JSON = new Gson();
    private static final Path ROOT = Path.of(System.getProperty("mcyukkuri.capture.output"));
    private static final Scene[] PLAN = readPlan();
    private static final List<Frame> FRAMES = new ArrayList<>();
    private static final List<CompletableFuture<Void>> WRITES = new ArrayList<>();
    private static CompletableFuture<Long> start;
    private static Scene current;
    private static int nextScene;
    private static int nextFrame;
    private static long began;
    private static long nextReadyCheck;
    private static CompletableFuture<Integer> follow;
    private static String followSelector;
    private static int followId=-1;
    private static long cameraFrame=-1;
    private static boolean rateSet;
    private static boolean sectionsRefreshed;
    private static CaptureScreen screenCapture;

    public static double[] camera(Camera camera,float partial) {
        if (!Boolean.getBoolean("mcyukkuri.capture")) return null;
        if (screenCapture != null) {
            var aim = screenCapture.aim(Minecraft.getInstance(), camera, partial);
            if (aim == null) return null;
            var eye = camera.getPosition();
            return new double[]{eye.x, eye.y, eye.z, Math.toDegrees(Math.atan2(-aim.x, aim.z)),
                    -Math.toDegrees(Math.atan2(aim.y, aim.horizontalDistance()))};
        }
        if(current==null||current.settings==null)return null;
        var settings=current.settings;var eye=camera.getPosition();double x=eye.x,y=eye.y,z=eye.z,tx,ty,tz;
        if(settings.has("look_at")) {
            if(settings.has("position")) {
                var fixed=settings.getAsJsonArray("position");x=fixed.get(0).getAsDouble();y=fixed.get(1).getAsDouble();z=fixed.get(2).getAsDouble();
            }
            var target=settings.getAsJsonArray("look_at");tx=target.get(0).getAsDouble();ty=target.get(1).getAsDouble();tz=target.get(2).getAsDouble();
        } else {
            var mc=Minecraft.getInstance();var entity=mc.level.getEntity(followId);
            if(entity==null)return null;
            var pose=PoseTap.previous(entity.getUUID().toString());
            double yaw;
            if(pose!=null) {
                yaw=Math.toRadians(pose.get("yaw").getAsDouble());
            } else if(settings.has("follow_schedule")) {
                yaw=Math.toRadians(entity instanceof YukkuriView view
                        ? Mth.rotLerp(partial, view.previousBodyYaw(), view.bodyYaw())
                        : entity.getYRot());
            } else {
                return null;
            }
            var at=entity.getPosition(partial);
            var offset=settings.getAsJsonArray("offset");double left=offset.get(0).getAsDouble(),up=offset.get(1).getAsDouble(),front=offset.get(2).getAsDouble();
            x=at.x+left*Math.cos(yaw)-front*Math.sin(yaw);y=at.y+up;z=at.z+left*Math.sin(yaw)+front*Math.cos(yaw);
            tx=at.x;ty=at.y+entity.getBbHeight()*.6;tz=at.z;
        }
        double dx=tx-x,dy=ty-y,dz=tz-z;
        var result=new double[]{x,y,z,Math.toDegrees(Math.atan2(-dx,dz)),-Math.toDegrees(Math.atan2(dy,Math.hypot(dx,dz)))};
        cameraFrame=PoseTap.frameId();
        return result;
    }

    private MuseumCapture() {}

    private static Scene[] readPlan() {
        try {
            return JSON.fromJson(Files.readString(ROOT.resolve("plan.json")), Scene[].class);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("museumcapture")
                .then(Commands.literal("shot").then(Commands.argument("delay", IntegerArgumentType.integer(1))
                        .executes(ctx -> manual(new int[] {IntegerArgumentType.getInteger(ctx, "delay")}))))
                .then(Commands.literal("sequence")
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 30))
                                .then(Commands.argument("fps", IntegerArgumentType.integer(1, 20))
                                        .executes(ctx -> {
                                            int fps = IntegerArgumentType.getInteger(ctx, "fps");
                                            return manual(IntStream.range(0, IntegerArgumentType.getInteger(ctx, "seconds") * fps)
                                                    .map(i -> 1 + Math.round(i * 20f / fps)).toArray());
                                        })))));
    }

    private static int manual(int[] ticks) {
        if (current != null) throw new IllegalStateException("A capture is already running");
        Minecraft mc = Minecraft.getInstance();
        begin(new Scene("manual-" + System.currentTimeMillis(), "", ticks, new int[0][], "", new String[0],new JsonObject()));
        start = CompletableFuture.completedFuture(mc.level.getGameTime());
        return 1;
    }

    private static void begin(Scene scene) {
        screenCapture = scene.settings.has("screen") ? new CaptureScreen(
                scene.settings.get("screen").getAsString(), scene.settings.get("target").getAsString(),
                scene.settings.has("magnifier_distance") ? scene.settings.get("magnifier_distance").getAsDouble() : null) : null;
        Minecraft.getInstance().options.hideGui = screenCapture == null && !scene.settings.has("first_person_hand");
        current = scene;
        nextFrame = 0;
        follow=null;followSelector=null;followId=-1;cameraFrame=-1;sectionsRefreshed=false;
        rateSet=false;
        FRAMES.clear();
        WRITES.clear();
        began = System.nanoTime();
        try {
            Files.createDirectory(ROOT.resolve(scene.id));
            PoseTap.begin(ROOT.resolve(scene.id));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void readScene(Scene completed, Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var observer = mc.player.getUUID();
        // Direct commands retain their output; scheduled functions suppress it. Never open the readout GUI here.
        server.submit(() -> {
            var source = server.getPlayerList().getPlayer(observer).createCommandSourceStack().withPermission(4)
                    .withSource(new CommandSource() {
                        public void sendSystemMessage(Component message) {
                            LogUtils.getLogger().info("[capture-read] scene={} observer={} tick={} {}",
                                    completed.id, observer, server.overworld().getGameTime(), message.getString());
                        }
                        public boolean acceptsSuccess() { return true; }
                        public boolean acceptsFailure() { return true; }
                        public boolean shouldInformAdmins() { return false; }
                    });
            for (String command : completed.reads) server.getCommands().performPrefixedCommand(source, command);
        }).join();
    }

    public static void frame(RenderFrameEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        // Loading screens and remote worlds have no integrated museum to drive.
        if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null
                || (mc.screen != null && screenCapture == null) || mc.getOverlay() != null) return;
        if (current == null) {
            if (System.nanoTime() < nextReadyCheck) return;
            if (start == null) {
                var server = mc.getSingleplayerServer();
                start = server.submit(() -> {
                    var board = server.getScoreboard();
                    var objective = board.getObjective("museum");
                    var ready = objective == null ? null : board.getPlayerScoreInfo(ScoreHolder.forNameOnly("#ready"), objective);
                    return ready != null && ready.value() == 1 ? 1L : 0L;
                });
                return;
            }
            if (!start.isDone()) return;
            long ready = start.join();
            start = null;
            if (ready == 0) {
                nextReadyCheck = System.nanoTime() + 1_000_000_000L;
                return;
            }
            if (nextScene == PLAN.length) return;
            begin(PLAN[nextScene++]);
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            Scene scene = current;
            start = server.submit(() -> {
                var source = server.getPlayerList().getPlayer(uuid).createCommandSourceStack().withPermission(4);
                if (nextScene > 1) server.getCommands().performPrefixedCommand(source,
                        "function mcylab:field/" + PLAN[nextScene - 2].field + "/clear");
                // Load the scene's field before sending the player to its fixed view.
                for (int[] chunk : scene.chunks) server.overworld().getChunk(chunk[0] >> 4, chunk[1] >> 4);
                server.getCommands().performPrefixedCommand(source, scene.view);
                // Give the client two seconds to receive and render the terrain before starting the scene.
                server.getCommands().performPrefixedCommand(source, "schedule function mcylab:capture/" + scene.id + " 40t");
                return server.overworld().getGameTime() + 40;
            });
            return;
        }
        if (!start.isDone()) return;
        long tick = mc.level.getGameTime() - start.join();
        if (tick >= 0 && !sectionsRefreshed) {
            // Vanilla rebuilds the visible-section graph only when the camera crosses an 8-block cell. A fixed camera set
            // before the field's chunks arrived would keep an empty graph (sky only, no terrain or entities) all scene long.
            sectionsRefreshed = true;
            mc.levelRenderer.needsUpdate();
        }
        if (tick >= 20 && !rateSet) {
            rateSet = true;
            // The ordinary scene reset restores 20 TPS. Apply the capture rate after that reset,
            // one vanilla second after the button, before the requested recording window;
            // never alter the reset or the scene itself.
            if (current.settings != null && current.settings.has("tick_rate")) {
                float rate = current.settings.get("tick_rate").getAsFloat();
                var server = mc.getSingleplayerServer(); var observer = mc.player.getUUID();
                server.execute(() -> server.getCommands().performPrefixedCommand(
                        server.getPlayerList().getPlayer(observer).createCommandSourceStack().withPermission(4), "tick rate " + rate));
            }
        }
        if (tick >= 0 && current.settings != null) {
            if (follow != null && follow.isDone()) {
                int nextId = follow.join();
                follow = null;
                if (nextId != followId) {
                    followId = nextId;
                    mc.levelRenderer.needsUpdate();
                }
            }
            String wanted = wantedFollow(current.settings, tick);
            if (wanted != null && !wanted.equals(followSelector) && follow == null) {
                followSelector = wanted;
                var server = mc.getSingleplayerServer();
                var observer = mc.player.getUUID();
                String selector = wanted;
                follow = server.submit(() -> {
                    try {
                        var targets = new EntitySelectorParser(new StringReader(selector), true).parse()
                                .findEntities(server.getPlayerList().getPlayer(observer).createCommandSourceStack());
                        return targets.isEmpty() ? -1 : targets.getFirst().getId();
                    } catch (CommandSyntaxException error) {
                        throw new IllegalArgumentException("Invalid capture follow selector", error);
                    }
                });
            }
        }
        boolean metricHit=PoseTap.evaluateFrame();
        boolean screenReady = screenCapture == null || screenCapture.ready(mc, tick);
        boolean scheduled = nextFrame < current.ticks.length && tick >= current.ticks[nextFrame];
        boolean shot = screenCapture == null
                ? scheduled || !current.settings.has("sample_window") && tick >= 0
                    && nextFrame < current.ticks.length && (PoseTap.markerFrame() || metricHit)
                : scheduled && screenReady;
        boolean cameraReady=current.settings==null||!(current.settings.has("follow")||current.settings.has("follow_schedule")||current.settings.has("look_at"))
                ||cameraFrame==PoseTap.frameId();
        if (shot) {
            int requested = scheduled ? current.ticks[nextFrame++] : (int)tick;
            // Never fabricate missed frames by saving the same render repeatedly.
            while (nextFrame < current.ticks.length && current.ticks[nextFrame] <= tick) nextFrame++;
            String file = String.format("tick-%06d-at-%06d-frame-%06d.png", requested, tick, PoseTap.frameId());
            long window = mc.getWindow().getWindow();
            FRAMES.add(new Frame(requested, tick, mc.level.getGameTime(), PoseTap.frameId(), (System.nanoTime() - began) / 1e9, file,
                    GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_VISIBLE) != 0,
                    GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) != 0, cameraReady,
                    screenCapture == null ? null : screenCapture.magnifierFrame()));
            Path output = ROOT.resolve(current.id).resolve(file);
            NativeImage pixels = Screenshot.takeScreenshot(mc.getMainRenderTarget());
            if (mc.screen instanceof AbstractContainerScreen<?> screen && screen.getMenu() instanceof CareMenu care) {
                LogUtils.getLogger().info("[capture] scene={} tick={} actions={}", current.id, tick, Long.bitCount(care.actions()));
            }
            if (nextFrame == current.ticks.length) readScene(current, mc);
            WRITES.add(CompletableFuture.runAsync(() -> {
                try (pixels) {
                    pixels.writeToFile(output);
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
            }, Util.ioPool()));
        }
        PoseTap.finishFrame(shot);
        if (nextFrame != current.ticks.length || WRITES.stream().anyMatch(write -> !write.isDone())) return;
        WRITES.forEach(CompletableFuture::join);
        try {
            Files.writeString(ROOT.resolve(current.id).resolve("frames.json"), JSON.toJson(FRAMES));
            PoseTap.end();
            LogUtils.getLogger().info("[capture] scene={} frames={} seconds={}", current.id, FRAMES.size(), (System.nanoTime() - began) / 1e9);
            if (screenCapture != null) screenCapture.close(mc);
            screenCapture = null;
            current = null;
            start = null;
            if (PLAN.length > 0 && nextScene == PLAN.length) {
                Files.writeString(ROOT.resolve("complete.json"), "{\"scenes\":" + nextScene + "}");
                mc.stop();
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static String wantedFollow(JsonObject settings, long tick) {
        if (settings.has("follow_schedule")) {
            String chosen = null;
            for (var item : settings.getAsJsonArray("follow_schedule")) {
                var entry = item.getAsJsonArray();
                if (chosen == null || tick >= entry.get(0).getAsLong()) {
                    chosen = entry.get(1).getAsString();
                } else {
                    break;
                }
            }
            if (chosen != null) return chosen;
        }
        return settings.has("follow") ? settings.get("follow").getAsString() : null;
    }

    public static void renderScreen(ScreenEvent.Render.Pre event) {
        if (screenCapture != null) screenCapture.render(event);
    }

    public static void fov(ViewportEvent.ComputeFov event) {
        if (screenCapture != null) screenCapture.fov(event);
    }
}
