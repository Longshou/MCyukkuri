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
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import io.github.longshou.mcyukkuri.client.FirstPersonDirector;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.interaction.CareMenu;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.scores.ScoreHolder;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.lwjgl.glfw.GLFW;

/** Opt-in render-target recorder. Scene actions still run through the museum's normal start functions. */
public final class MuseumCapture {
    private record Scene(String id, String field, String dimension, int[] ticks, int[][] chunks, String view, String[] reads, JsonObject settings) {}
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
    private record FollowPlan(String actor, String partner) {}
    private static CompletableFuture<Integer> follow;
    private static String followSelector;
    private static int followId=-1;
    private static CompletableFuture<Integer> followPartner;
    private static String partnerSelector;
    private static int followPartnerId=-1;
    private static long cameraFrame=-1;
    private static long refreshedTick;
    private static boolean followBlocks;
    // Lockstep: shortly before the first frame the world is frozen and then advanced one tick per step. A step runs the server
    // tick, waits for its packets to reach the client, then runs one client tick. Every frame is rendered with the partial tick
    // pinned (CapturePartialMixin), so each saved image shows the finished tick at the same moment of it. The game logic
    // (entities, scheduled functions, hair) advances per tick and never per render frame or wall second.
    private static final int FREEZE_LEAD = 10;
    private static final int PACKET_FRAMES = 2;
    private static volatile long serverTime = -1;
    private static volatile long frozenAt = -1;
    private static boolean lockstep;
    private static long lockTime = -1;
    private static boolean stepping;
    private static boolean clientStepped;
    private static int stepFrames;
    // Second protagonist (settings.follow_extra): after each primary shot the camera shows it for a few render frames, one more
    // image is saved into <scene>/b/, and the camera goes back; the pair is matched by the requested tick.
    private static final int SETTLE_FRAMES = 1;
    private static final List<Frame> FRAMES_B = new ArrayList<>();
    private static CompletableFuture<Integer> follow2;
    private static int followId2 = -1;
    private static boolean secondary;
    private static int secondaryFrames;
    private static int settled = SETTLE_FRAMES;
    private static int pendingRequested;
    // Line of sight: each view keeps the offset it chose until something stands in the way for more than a moment.
    private static final int GRACE_TICKS = 4;
    private static final long FRESH = -2;
    private static final int[] chosen = new int[2];
    private static final long[] blockedAt = {FRESH, FRESH};
    private static final int[] lastTarget = {-1, -1};
    private static final int[] lastPartner = {-1, -1};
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
        } else if(settings.has("tracks")) {
            // Follow translation alone. A turn in a crowded room must not swing the lens through the other actors.
            var entity=Minecraft.getInstance().level.getEntity(secondary?followId2:followId);
            if(entity==null)return null;
            var at=entity.getPosition(partial);
            var track=settings.getAsJsonArray("tracks").get(secondary?1:0).getAsJsonArray();
            long tick=entity.level().getGameTime()-start.join();
            int shot=0;
            while(shot+1<track.size()&&track.get(shot+1).getAsJsonArray().get(0).getAsLong()<=tick)shot++;
            var view=track.get(shot).getAsJsonArray();
            var lens=view.get(1).getAsJsonArray();var aim=view.get(2).getAsJsonArray();
            x=at.x+lens.get(0).getAsDouble();y=at.y+lens.get(1).getAsDouble();z=at.z+lens.get(2).getAsDouble();
            tx=at.x+aim.get(0).getAsDouble();ty=at.y+aim.get(1).getAsDouble();tz=at.z+aim.get(2).getAsDouble();
        } else {
            var mc=Minecraft.getInstance();var entity=mc.level.getEntity(secondary?followId2:followId);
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
            var partner=(!secondary && followPartnerId>=0) ? mc.level.getEntity(followPartnerId) : null;
            if(partner!=null && partner!=entity && partner.isAlive()) {
                double yawDeg=Math.toDegrees(yaw);
                double pYawDeg=partner instanceof YukkuriView pView
                        ? Mth.rotLerp(partial, pView.previousBodyYaw(), pView.bodyYaw())
                        : partner.getYRot();
                var pAt=partner.getPosition(partial);
                var plan=CaptureCameraMath.pairCandidates(
                        new CaptureCameraMath.Vec3d(at.x, at.y, at.z), entity.getBbHeight(), yawDeg,
                        new CaptureCameraMath.Vec3d(pAt.x, pAt.y, pAt.z), partner.getBbHeight(), pYawDeg,
                        partner instanceof Player);
                tx=plan.aim().x();ty=plan.aim().y();tz=plan.aim().z();
                var lens=clearPairView(mc, entity, partner, plan);
                x=lens.x;y=lens.y;z=lens.z;
            } else {
                var offset=settings.getAsJsonArray("offset");double left=offset.get(0).getAsDouble(),up=offset.get(1).getAsDouble(),front=offset.get(2).getAsDouble();
                tx=at.x;ty=at.y+entity.getBbHeight()*.6;tz=at.z;
                var lens=clearView(mc,entity,new Vec3(tx,ty,tz),at,yaw,left,up,front);
                x=lens.x;y=lens.y;z=lens.z;
            }
        }
        double dx=tx-x,dy=ty-y,dz=tz-z;
        var result=new double[]{x,y,z,Math.toDegrees(Math.atan2(-dx,dz)),-Math.toDegrees(Math.atan2(dy,Math.hypot(dx,dz)))};
        cameraFrame=PoseTap.frameId();
        return result;
    }

    // Camera spots tried in order, all in the arc in front of the face (never beside or behind it, where a face cannot be read):
    // {angle from straight ahead in degrees (NaN = the asked one, -NaN-style mirror handled below), radius factor, extra height}.
    private static final double[][] SPOTS = {
            {Double.NaN, 1, 0}, {-1000, 1, 0}, {0, 1, .1}, {40, 1.1, .1}, {-40, 1.1, .1}, {65, 1.2, .15}, {-65, 1.2, .15},
            {0, 1.7, .4}, {30, 1.7, .4}, {-30, 1.7, .4}, {0, .6, 0}, {25, .6, 0}, {-25, .6, 0},
            {0, 1.0, .95}, {0, 1.25, .7}};

    private static Vec3 spot(Vec3 at, double yaw, double left, double up, double front, int index) {
        double radius = Math.hypot(left, front), angle = Math.atan2(left, front);
        double[] s = SPOTS[index];
        if (s[0] == -1000) angle = -angle;                       // the other side of the face
        else if (!Double.isNaN(s[0])) angle = Math.toRadians(s[0]);
        double l = radius * s[1] * Math.sin(angle), f = radius * s[1] * Math.cos(angle);
        return new Vec3(at.x + l * Math.cos(yaw) - f * Math.sin(yaw), at.y + up + s[2], at.z + l * Math.sin(yaw) + f * Math.cos(yaw));
    }

    private static boolean isFaceBlockingFoliage(net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (state.isAir()) return false;
        return state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN) || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.FERN) || state.is(Blocks.SUGAR_CANE) || state.is(Blocks.VINE)
                || state.is(BlockTags.LEAVES) || state.is(BlockTags.TALL_FLOWERS);
    }

    /** 2 = target seen, clear of foliage and passers-by, room around lens; 1 = seen but crowded/passer-by near sightline; 0 = blocked. */
    private static int quality(Minecraft mc, Entity target, Entity partner, Vec3 from, Vec3 to) {
        var level = mc.level;
        BlockPos lens = BlockPos.containing(from);
        if (level.getBlockState(lens).isCollisionShapeFullBlock(level, lens)) return 0;
        if (level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, target)).getType() != HitResult.Type.MISS) return 0;
        double totalDist = from.distanceTo(to);
        int samples = Math.max(1, (int) Math.ceil(totalDist / 0.25));
        for (int i = 0; i <= samples; i++) {
            double alpha = (double) i / samples;
            BlockPos bp = BlockPos.containing(Mth.lerp(alpha, from.x, to.x), Mth.lerp(alpha, from.y, to.y), Mth.lerp(alpha, from.z, to.z));
            if (isFaceBlockingFoliage(level, bp)) return 0;
        }
        boolean crowded = false;
        var vFrom = new CaptureCameraMath.Vec3d(from.x, from.y, from.z);
        var vTo = new CaptureCameraMath.Vec3d(to.x, to.y, to.z);
        for (Entity other : level.getEntities(target, new AABB(from, to).inflate(1.2),
                e -> e instanceof LivingEntity && !(e instanceof Player) && e.isAlive())) {
            if (other == partner || other == target.getVehicle() || other.getVehicle() == target) continue;
            if (partner != null && (other == partner.getVehicle() || other.getVehicle() == partner)) continue;
            AABB box = other.getBoundingBox().inflate(.05);
            if (box.contains(to)) continue;   // overlapping the target itself is not standing in front of it
            if (box.contains(from) || box.clip(from, to).isPresent()) return 0;
            Vec3 c = box.getCenter();
            if (CaptureCameraMath.crowdsSightline(vFrom, vTo, new CaptureCameraMath.Vec3d(c.x, c.y, c.z), other.getBbWidth() * 0.5)) {
                crowded = true;
            }
        }
        if (crowded) return 1;
        for (int k = 0; k < 8; k++) {
            Vec3 around = from.add(Math.cos(k * Math.PI / 4) * 1.5, 0, Math.sin(k * Math.PI / 4) * 1.5);
            if (level.clip(new ClipContext(from, around, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, target)).getType() != HitResult.Type.MISS) return 1;
        }
        return 2;
    }

    private static Vec3 clearPairView(Minecraft mc, Entity target, Entity partner, CaptureCameraMath.PairPlan plan) {
        int view = 0;
        if (lastTarget[view] != target.getId() || lastPartner[view] != partner.getId()) {
            lastTarget[view] = target.getId();
            lastPartner[view] = partner.getId();
            chosen[view] = 0;
            blockedAt[view] = FRESH;
        }
        long now = mc.level.getGameTime();
        Vec3 targetHead = target.position().add(0, target.getBbHeight() * 0.6, 0);
        Vec3 partnerHead = partner.position().add(0, partner.getBbHeight() * 0.55, 0);
        boolean checkPartner = target.distanceTo(partner) <= 8.5;
        var spots = plan.candidates();
        int idx = Math.min(chosen[view], spots.length - 1);
        Vec3 current = new Vec3(spots[idx].x(), spots[idx].y(), spots[idx].z());
        int have = quality(mc, target, partner, current, targetHead);
        if (checkPartner) have = Math.min(have, quality(mc, target, partner, current, partnerHead));
        if (have == 2) {
            blockedAt[view] = -1;
            return current;
        }
        if (blockedAt[view] != FRESH) {
            if (blockedAt[view] < 0) blockedAt[view] = now;
            if (now - blockedAt[view] < GRACE_TICKS) return current;
        }
        int best = idx, bestQuality = have;
        Vec3 bestSpot = current;
        for (int i = 0; i < spots.length && bestQuality < 2; i++) {
            if (i == idx) continue;
            Vec3 alt = new Vec3(spots[i].x(), spots[i].y(), spots[i].z());
            int q = quality(mc, target, partner, alt, targetHead);
            if (checkPartner) q = Math.min(q, quality(mc, target, partner, alt, partnerHead));
            if (q > bestQuality) {
                best = i;
                bestQuality = q;
                bestSpot = alt;
            }
        }
        chosen[view] = best;
        blockedAt[view] = bestQuality == 2 ? -1 : now;
        return bestSpot;
    }

    /** The camera spot for this view: the chosen one while it is good; when it is not for GRACE_TICKS (a passer-by gets that long
     *  to walk through), the best spot of the arc (an open one first). A new target is placed at once. */
    private static Vec3 clearView(Minecraft mc, Entity target, Vec3 aim, Vec3 at, double yaw, double left, double up, double front) {
        int view = secondary ? 1 : 0;
        if (lastTarget[view] != target.getId() || lastPartner[view] != -1) {
            lastTarget[view] = target.getId();
            lastPartner[view] = -1;
            chosen[view] = 0;
            blockedAt[view] = FRESH;
        }
        long now = mc.level.getGameTime();
        Vec3 current = spot(at, yaw, left, up, front, chosen[view]);
        int have = quality(mc, target, null, current, aim);
        if (have == 2) {
            blockedAt[view] = -1;
            return current;
        }
        if (blockedAt[view] != FRESH) {
            if (blockedAt[view] < 0) blockedAt[view] = now;
            if (now - blockedAt[view] < GRACE_TICKS) return current;
        }
        int best = chosen[view], bestQuality = have;
        Vec3 bestSpot = current;
        for (int i = 0; i < SPOTS.length && bestQuality < 2; i++) {
            if (i == chosen[view]) continue;
            Vec3 alternative = spot(at, yaw, left, up, front, i);
            int q = quality(mc, target, null, alternative, aim);
            if (q > bestQuality) {
                best = i;
                bestQuality = q;
                bestSpot = alternative;
            }
        }
        chosen[view] = best;
        blockedAt[view] = bestQuality == 2 ? -1 : now;
        return bestSpot;
    }

    private MuseumCapture() {}

    private static ServerLevel sceneLevel(MinecraftServer server, Scene scene) {
        if (scene.dimension == null || scene.dimension.isEmpty()) return server.overworld();
        var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(scene.dimension)));
        return level != null ? level : server.overworld();
    }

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
        begin(new Scene("manual-" + System.currentTimeMillis(), "", "", ticks, new int[0][], "", new String[0], new JsonObject()));
        start = CompletableFuture.completedFuture(mc.level.getGameTime());
        return 1;
    }

    /** The player at the screen is the scene's scripted owner and the picture is what it sees. */
    private static boolean firstPerson(Scene scene) { return scene.settings != null && scene.settings.has("first_person"); }

    private static void begin(Scene scene) {
        screenCapture = scene.settings.has("screen") ? new CaptureScreen(
                scene.settings.get("screen").getAsString(), scene.settings.get("target").getAsString(),
                scene.settings.has("magnifier_distance") ? scene.settings.get("magnifier_distance").getAsDouble() : null) : null;
        Minecraft.getInstance().options.hideGui = screenCapture == null && !scene.settings.has("first_person_hand") && !firstPerson(scene);
        if (firstPerson(scene)) FirstPersonDirector.begin();
        current = scene;
        nextFrame = 0;
        follow=null;followSelector=null;followId=-1;cameraFrame=-1;sectionsRefreshed=false;refreshedTick=-1;followBlocks=false;
        followPartner=null;partnerSelector=null;followPartnerId=-1;
        follow2=null;followId2=-1;secondary=false;secondaryFrames=0;settled=SETTLE_FRAMES;
        FRAMES_B.clear();
        for(int view=0;view<2;view++){lastTarget[view]=-1;lastPartner[view]=-1;blockedAt[view]=FRESH;chosen[view]=0;}
        lockstep=false;lockTime=-1;stepping=false;clientStepped=false;stepFrames=0;
        FRAMES.clear();
        WRITES.clear();
        began = System.nanoTime();
        CaptureProfile.begin();
        try {
            Files.createDirectory(ROOT.resolve(scene.id));
            PoseTap.begin(ROOT.resolve(scene.id), scene.settings != null && scene.settings.has("pose_rows_only"));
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
        long entered = CaptureProfile.now();
        CaptureProfile.frame();
        try {
            drive();
        } finally {
            CaptureProfile.add(CaptureProfile.FRAME, entered);
        }
    }

    private static void drive() {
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
                var level = sceneLevel(server, scene);
                for (int[] chunk : scene.chunks) level.getChunk(chunk[0] >> 4, chunk[1] >> 4);
                server.getCommands().performPrefixedCommand(source, scene.view);
                // Give the client two seconds to receive and render the terrain before starting the scene.
                server.getCommands().performPrefixedCommand(source, "schedule function mcylab:capture/" + scene.id + " 40t");
                return level.getGameTime() + 40;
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
        // The ordinary scene reset (about a vanilla second after the button) unfreezes the world: freeze after it.
        if (!lockstep && tick >= Math.max(20, current.ticks[0] - FREEZE_LEAD)) freeze(mc);
        if (tick >= 0 && current.settings != null) {
            if (follow != null && follow.isDone()) {
                int nextId = follow.join();
                follow = null;
                followBlocks = false;
                if (nextId != followId) {
                    followId = nextId;
                    mc.levelRenderer.needsUpdate();
                }
            }
            if (followPartner != null && followPartner.isDone()) {
                int nextId = followPartner.join();
                followPartner = null;
                if (nextId != followPartnerId) {
                    followPartnerId = nextId;
                }
            }
            FollowPlan plan = wantedFollow(current.settings, tick);
            String wanted = plan == null ? null : plan.actor();
            String wantedPartner = plan == null ? null : plan.partner();
            if (wanted != null && follow == null) {
                boolean changed = !wanted.equals(followSelector);
                boolean refresh = tick % 20 == 0 && tick != refreshedTick;
                if (changed || refresh || followId < 0) {
                    if (refresh) refreshedTick = tick;
                    // A new or refreshed target is in place before the frame is shot; one never found is retried without holding it.
                    followBlocks = changed || followId >= 0;
                    followSelector = wanted;
                    follow = find(mc, wanted);
                }
            }
            if (wantedPartner == null || wantedPartner.isEmpty()) {
                partnerSelector = null;
                followPartnerId = -1;
            } else if (followPartner == null) {
                boolean pChanged = !wantedPartner.equals(partnerSelector);
                if (pChanged || followPartnerId < 0 || tick % 20 == 0) {
                    if (pChanged) followPartnerId = -1;
                    partnerSelector = wantedPartner;
                    followPartner = find(mc, wantedPartner);
                }
            }
            if (follow2 != null && follow2.isDone()) {
                int nextId = follow2.join();
                follow2 = null;
                if (nextId != followId2) {
                    followId2 = nextId;
                    mc.levelRenderer.needsUpdate();
                }
            }
            // The second protagonist is looked up again every second: a selector that found no one yet (or someone who left) retries.
            if (current.settings.has("follow_extra") && follow2 == null && (followId2 < 0 || tick % 20 == 0)) {
                follow2 = find(mc, current.settings.get("follow_extra").getAsString());
            }
        }
        long evaluating = CaptureProfile.now();
        boolean metricHit=PoseTap.evaluateFrame();
        CaptureProfile.add(CaptureProfile.EVALUATE, evaluating);
        boolean screenReady = screenCapture == null || screenCapture.ready(mc, tick);
        boolean ready = (!lockstep || lockstepReady(mc)) && !followBlocks;
        boolean scheduled = ready && nextFrame < current.ticks.length && tick >= current.ticks[nextFrame];
        boolean shot = ready && (screenCapture == null
                ? scheduled || !current.settings.has("sample_window") && tick >= 0
                    && nextFrame < current.ticks.length && (PoseTap.markerFrame() || metricHit)
                : scheduled && screenReady);
        boolean dual = screenCapture == null && current.settings != null && current.settings.has("follow_extra");
        if (secondary) {
            // This render showed the second protagonist: never a primary shot. Let the new view settle a few frames, then save it.
            shot = false;
            if (followId2 < 0) {
                secondary = false;
            } else if (++secondaryFrames >= SETTLE_FRAMES && cameraFrame == PoseTap.frameId()) {
                takeSecondary(mc, tick);
                secondary = false;
                settled = 0;
                mc.levelRenderer.needsUpdate();
            }
        } else if (dual) {
            if (settled < SETTLE_FRAMES) {
                settled++;
                shot = false;   // back on the first protagonist: wait for its view to draw before sampling it
            }
        }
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
            long shooting = CaptureProfile.now();
            NativeImage pixels = Screenshot.takeScreenshot(mc.getMainRenderTarget());
            CaptureProfile.add(CaptureProfile.SHOT, shooting);
            if (mc.screen instanceof AbstractContainerScreen<?> screen && screen.getMenu() instanceof CareMenu care) {
                LogUtils.getLogger().info("[capture] scene={} tick={} actions={}", current.id, tick, Long.bitCount(care.actions()));
            }
            if (nextFrame == current.ticks.length) readScene(current, mc);
            if (dual && followId2 >= 0) {
                secondary = true;
                secondaryFrames = 0;
                pendingRequested = requested;
                mc.levelRenderer.needsUpdate();
            }
            WRITES.add(CompletableFuture.runAsync(() -> {
                try (pixels) {
                    pixels.writeToFile(output);
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
            }, Util.ioPool()));
        }
        // Next tick once this one is done: nothing left to shoot of it (a shot waiting for its menu or view holds the world).
        if (lockstep && ready && nextFrame < current.ticks.length && !secondary && !(dual && settled < SETTLE_FRAMES)
                && !(scheduled && !shot)) {
            long stepping = CaptureProfile.now();
            step(mc);
            CaptureProfile.add(CaptureProfile.STEP, stepping);
        }
        long finishing = CaptureProfile.now();
        PoseTap.finishFrame(shot);
        CaptureProfile.add(CaptureProfile.FINISH, finishing);
        if (nextFrame != current.ticks.length || secondary || WRITES.stream().anyMatch(write -> !write.isDone())) return;
        WRITES.forEach(CompletableFuture::join);
        try {
            if (!FRAMES_B.isEmpty()) Files.writeString(ROOT.resolve(current.id).resolve("b").resolve("frames.json"), JSON.toJson(FRAMES_B));
            Files.writeString(ROOT.resolve(current.id).resolve("frames.json"), JSON.toJson(FRAMES));
            PoseTap.end();
            CaptureProfile.report(current.id, FRAMES.size());
            LogUtils.getLogger().info("[capture] scene={} frames={} seconds={}", current.id, FRAMES.size(), (System.nanoTime() - began) / 1e9);
            if (screenCapture != null) screenCapture.close(mc);
            screenCapture = null;
            unfreeze(mc);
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

    /** Server thread, after every server tick (a frozen world still loops, with an unchanged time). */
    public static void serverTick(ServerTickEvent.Post event) {
        serverTime = event.getServer().overworld().getGameTime();
    }

    /** The client's own time must equal the server's after each stepped tick: a time packet that crossed the step would add one. */
    public static void clientTick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (lockstep && lockTime >= 0 && level != null && level.tickRateManager().runsNormally()) level.setGameTime(lockTime + 1);
        if (current != null && firstPerson(current)) FirstPersonDirector.tick();
    }

    /** Every frame of a lockstep capture shows the end of its tick. */
    public static boolean pinned() {
        return lockstep;
    }

    private static void freeze(Minecraft mc) {
        lockstep = true;
        lockTime = -1;
        frozenAt = -1;
        stepping = false;
        stepFrames = 0;
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            server.tickRateManager().setFrozen(true);
            frozenAt = server.overworld().getGameTime();
        });
    }

    private static void unfreeze(Minecraft mc) {
        lockstep = false;
        var server = mc.getSingleplayerServer();
        server.execute(() -> server.tickRateManager().setFrozen(false));
    }

    /** Run exactly one more server tick. No step packet: the client steps itself once the tick is finished and delivered. */
    private static void step(Minecraft mc) {
        stepping = true;
        clientStepped = false;
        stepFrames = 0;
        var server = mc.getSingleplayerServer();
        server.execute(() -> server.tickRateManager().setFrozenTicksToRun(1));
    }

    /** Advances the freeze and step handshake once per frame; true when this frame shows tick {@code lockTime} complete. */
    private static boolean lockstepReady(Minecraft mc) {
        var client = mc.level.tickRateManager();
        if (lockTime < 0) {
            // Both sides frozen; let the last packets of the final live tick arrive, then take the server's time.
            if (frozenAt < 0 || !client.isFrozen() || ++stepFrames < PACKET_FRAMES) return false;
            lockTime = frozenAt;
            mc.level.setGameTime(lockTime);
            stepFrames = 0;
            return false;
        }
        if (!stepping) return true;
        if (serverTime <= lockTime) return false;
        if (!clientStepped) {
            if (++stepFrames < PACKET_FRAMES) return false;
            client.setFrozenTicksToRun(1);
            clientStepped = true;
            return false;
        }
        if (client.frozenTicksToRun() > 0) return false;
        // That frame already drew the new tick; the next one is the first to use its pose for the camera.
        lockTime++;
        stepping = false;
        clientStepped = false;
        stepFrames = 0;
        return false;
    }

    private static CompletableFuture<Integer> find(Minecraft mc, String selector) {
        var server = mc.getSingleplayerServer();
        var observer = mc.player.getUUID();
        return server.submit(() -> {
            if (selector.length() == 36 && selector.indexOf('-') == 8) {
                try {
                    UUID uuid = UUID.fromString(selector);
                    for (var level : server.getAllLevels()) {
                        var hit = level.getEntity(uuid);
                        if (hit != null) return hit.getId();
                    }
                    return -1;
                } catch (IllegalArgumentException ignored) {}
            }
            try {
                var targets = new EntitySelectorParser(new StringReader(selector), true).parse()
                        .findEntities(server.getPlayerList().getPlayer(observer).createCommandSourceStack());
                return targets.isEmpty() ? -1 : targets.getFirst().getId();
            } catch (CommandSyntaxException error) {
                throw new IllegalArgumentException("Invalid capture follow selector", error);
            }
        });
    }

    private static void takeSecondary(Minecraft mc, long tick) {
        String file = String.format("tick-%06d-at-%06d-frame-%06d.png", pendingRequested, tick, PoseTap.frameId());
        long window = mc.getWindow().getWindow();
        FRAMES_B.add(new Frame(pendingRequested, tick, mc.level.getGameTime(), PoseTap.frameId(), (System.nanoTime() - began) / 1e9, file,
                GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_VISIBLE) != 0, GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) != 0, true, null));
        Path output = ROOT.resolve(current.id).resolve("b").resolve(file);
        NativeImage pixels = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        WRITES.add(CompletableFuture.runAsync(() -> {
            try (pixels) {
                Files.createDirectories(output.getParent());
                pixels.writeToFile(output);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }, Util.ioPool()));
    }

    private static FollowPlan wantedFollow(JsonObject settings, long tick) {
        if (settings.has("follow_schedule")) {
            FollowPlan chosen = null;
            for (var item : settings.getAsJsonArray("follow_schedule")) {
                var entry = item.getAsJsonArray();
                if (chosen == null || tick >= entry.get(0).getAsLong()) {
                    String actor = entry.get(1).getAsString();
                    String partner = (entry.size() >= 3 && !entry.get(2).isJsonNull()) ? entry.get(2).getAsString() : null;
                    chosen = new FollowPlan(actor, partner == null || partner.isEmpty() ? null : partner);
                } else {
                    break;
                }
            }
            if (chosen != null) return chosen;
        }
        return settings.has("follow") ? new FollowPlan(settings.get("follow").getAsString(), null) : null;
    }

    /** The playground's labels stand right over the face of a body looked at from close by: they are no part of what the owner's eyes show. */
    public static void nameTag(RenderNameTagEvent event) {
        if (current != null && firstPerson(current)) event.setCanRender(TriState.FALSE);
    }

    public static void renderScreen(ScreenEvent.Render.Pre event) {
        if (screenCapture != null) screenCapture.render(event);
    }

    public static void fov(ViewportEvent.ComputeFov event) {
        if (screenCapture != null) screenCapture.fov(event);
    }
}
