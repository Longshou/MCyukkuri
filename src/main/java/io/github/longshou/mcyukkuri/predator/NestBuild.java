package io.github.longshou.mcyukkuri.predator;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.intent.Attempts;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.MouthReach.Take;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.world.SearchBudget.Result;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/** A founding errand. The frame is the work already done; the mouth is the twig in transit. */
final class NestBuild {
    private enum Phase { SURVEY, SOURCE, GATHER, PLACE }
    private static final int SURVEY_RADIUS = 4;
    private static final String LOOK = YukkuriAction.LOOK_AROUND.id();
    private final YukkuriEntity body;
    private final PredatorLife flight;
    private long day = Long.MIN_VALUE;
    private Attempts sites = new Attempts(3);
    private boolean surveyed;
    private PredatorNestSearch search;
    private BlockPos nestSeen;
    private FoundingFrame frame;
    private CanopySite site;
    private Phase phase;
    private Vec3 crown;
    private int corner, corners, elapsed, gesture;
    private ItemEntity stick;
    private BlockPos leaf;
    private Vec3 sourceFeet;

    NestBuild(YukkuriEntity body, PredatorLife flight) { this.body = body; this.flight = flight; }

    private ServerLevel level() { return (ServerLevel) body.level(); }
    private MouthOccupancy mouth() { return body.component(YukkuriComponents.MOUTH); }

    private boolean homeless() {
        return !body.habitat().hasMemory() && (body.life().home() == null || body.life().naturalHome()) && flight.broodPad()==null;
    }

    private boolean eligible() {
        return body.family().adult() && body.status().identity().wild()
                && !HumanCommerce.protectedAnimal(body) && EventHooks.canEntityGrief(level(), body);
    }

    private boolean needsAttention() {
        return body.life().drowsy() || body.life().hasUrgentNeed() || level().isRaining()
                || !(mouth().purpose() == Purpose.NEST || mouth().freeForExternalWork());
    }

    private Attempts sitesToday() {
        long today = level().getGameTime() / FoundingFrame.DAY;
        if (day != today) { day = today; sites = new Attempts(3); surveyed = false; }
        return sites;
    }

    boolean wantsSurvey() {
        return !sitesToday().exhausted() && !surveyed && frame == null && body.life().home() == null && !body.habitat().hasMemory()
                && !needsAttention() && eligible();
    }

    /** The pressure to finish a nest the founder has already framed. Read-only: {@link #watch} keeps the record, {@link #start}
     *  inspects the site. An unloaded address is still the founder's memory. */
    double framePressure() {
        if (frame == null || !frame.dimension().equals(level().dimension().location().toString())) return 0;
        var pos = BlockPos.of(frame.pos());
        if (!level().hasChunksAt(pos.offset(-2, 0, -2), pos.offset(2, 0, 2))) return 0;
        if (pos.distSqr(body.blockPosition()) > PredatorNestSearch.RADIUS * PredatorNestSearch.RADIUS) return 0;
        return frame.pressure(level().getGameTime(), homeless(), needsAttention() || !eligible());
    }

    /** The founder's own clock: keeps its record of the frame block true (the block taken over, the founder back, the nest done). */
    void watch() {
        if (frame == null || !frame.dimension().equals(level().dimension().location().toString())) return;
        var pos = BlockPos.of(frame.pos());
        if (!level().hasChunksAt(pos.offset(-2, 0, -2), pos.offset(2, 0, 2))) return;
        if (!(level().getBlockEntity(pos) instanceof PredatorNestFrameBlock.FrameEntity block) || !body.getUUID().equals(block.founder())) {
            frame = null;
            return;
        }
        if (pos.distSqr(body.blockPosition()) > PredatorNestSearch.RADIUS * PredatorNestSearch.RADIUS) return;
        block.founderPresent();
        frame = frame.observed(block.getBlockState().getValue(PredatorNestFrameBlock.TWIGS));
        if (!homeless()) { block.setFounder(null); frame = null; }
    }

    /** The founder's clock: its record of the frame, then its look at the ground. */
    /** The founder's own clock, while it is not already committed to building: once a frame or a flight owns the body
     *  ({@link #start} has run), {@link #lay} and the build flow alone keep the frame record true. */
    void clock() {
        if (flight.founding()) return;
        watch();
        look();
    }

    /** Whether the founder has seen a tree worth surveying: read-only, what {@link #look} remembers. */
    boolean seesSite() {
        return wantsSurvey() && (site != null || search != null && search.seesCanopySite());
    }

    /** The founder's clock: it looks over the ground in budgeted slices while it lacks a home, and remembers what it saw (a free nest, a
     *  canopy site, nothing to be had). It takes and starts nothing. */
    private void look() {
        if (!wantsSurvey()) { cancelSearch(); site = null; nestSeen = null; return; }
        if (flight.founding() || !body.onGround() || body.tickCount % 5 != 0 || nestSeen != null || site != null) return;
        if (search != null && !search.current(level(), body)) cancelSearch();
        if (search == null) search = new PredatorNestSearch(level(), body, true);
        var result = search.advance(body, pos -> sites.excluded(pos.toShortString(), null), flight::lostNestPenalty, false);
        if (result == Result.DEFERRED) return;
        if (result == Result.FOUND) { nestSeen = search.claimable(); site = search.selected(); }
        else {
            surveyed = true;
            GameplayLog.limited(body, "predator", "nest_build_no_canopy_site", 200, "nest build refused reason=no_canopy_site");
        }
        cancelSearch();
    }

    /** Takes the free nest the look saw, as the body's own homing decision; false when it is no longer there to take. */
    boolean claimSeen() {
        if (nestSeen == null) return false;
        var pos = nestSeen;
        nestSeen = null;
        if (level().hasChunkAt(pos) && level().getBlockState(pos).is(ModBlocks.PREDATOR_NEST.get())
                && level().getBlockEntity(pos) instanceof CareBlockEntity bed && bed.canClaim(body)
                && body.life().assignHome(GlobalPos.of(level().dimension(), pos))) return true;
        sitesToday().fail(pos.toShortString(), Reason.NO_ROOM, 0, null);
        return false;
    }

    private Result scan() {
        var result = search.advance(body, pos -> sites.excluded(pos.toShortString(), null), flight::lostNestPenalty);
        if (result != Result.DEFERRED) {
            site = search.selected();
            cancelSearch();
        }
        return result;
    }

    /** Begins the work; false when the framed site no longer takes a founder (the frame is let go and the site refused for today). */
    boolean start() {
        if (frame != null) {
            site = CanopySite.inspect(level(), body, BlockPos.of(frame.pos()));
            if (site == null) { reject(BlockPos.of(frame.pos()), "site_changed", Reason.NO_ROOM); return false; }
            GameplayLog.event(body, "predator", "nest work chosen site={} twigs={} age={}", site.cell(), frame.twigs(), level().getGameTime() - frame.since());
            startTrip();
            return true;
        }
        if (site != null && !CanopySite.available(level(), site.cell())) {
            reject(site.cell(), "site_changed", Reason.NO_ROOM);
            site = null;
            return false;
        }
        phase(Phase.SURVEY);
        crown = null;
        corners = body.life().personality().temperament().curious() >= .5 ? 8 : 4;
        return true;
    }

    String activity() {
        return switch (phase) {
            case SURVEY -> Behaviors.PREDATOR_SURVEY;
            case SOURCE, GATHER -> Behaviors.PREDATOR_GATHER;
            case PLACE -> Behaviors.PREDATOR_BUILD;
        };
    }

    String animation() {
        if (phase == Phase.SURVEY && !body.predatorFlying()) return LOOK;
        if (gesture == 0) return body.predatorFlying() ? "predator_fly" : null;
        return phase == Phase.PLACE ? Behaviors.NEST_PLACE : Behaviors.NEST_HARVEST;
    }

    private void phase(Phase next) { phase = next; elapsed = gesture = 0; }

    void tick(int legLimit) {
        if (++elapsed > legLimit) { failed("leg_timeout", Reason.NO_PATH); return; }
        if (!eligible() || !homeless() || body.life().inSleepTime() || level().isRaining() || body.life().hasUrgentNeed()) { flight.stop(); return; }
        switch (phase) {
            case SURVEY -> survey();
            case SOURCE -> source();
            case GATHER -> gather();
            case PLACE -> place();
        }
    }

    private Vec3 crown(BlockPos tree) {
        int y = tree.getY();
        int radius = SURVEY_RADIUS + Mth.ceil(body.getBbWidth() / 2);
        for (var column : BlockPos.betweenClosed(tree.offset(-radius, 0, -radius), tree.offset(radius, 0, radius))) {
            if (!level().hasChunkAt(column)) continue;
            y = Math.max(y, level().getHeight(Heightmap.Types.MOTION_BLOCKING, column.getX(), column.getZ()));
        }
        return Vec3.atBottomCenterOf(tree.atY(y + 1));
    }

    private void survey() {
        if (search != null) {
            var result = scan();
            if (result == Result.NOT_FOUND) { failed("no_canopy_site", Reason.NO_ROOM); return; }
            if (result == Result.DEFERRED) return;
        }
        if (elapsed <= ClipMarkers.of(LOOK).length()) return;
        if (crown == null) {
            crown = crown(site.cell());
            corner = IntStream.range(0, 4).boxed().sorted(Comparator.comparingDouble(i -> body.distanceToSqr(surveyPoint(i))))
                    .filter(i -> flight.canFlyToFeet(surveyPoint(i))).findFirst().orElse(-1);
            if (corner < 0) { failed("no_survey_route", Reason.NO_PATH); return; }
            GameplayLog.event(body, "predator", "nest survey begin crown={} circles={}", crown, corners / 4);
            corners += corner;
        }
        // Complete the loop, then look down over the chosen site before searching for a twig.
        if (corner <= corners + 1) {
            if (!body.predatorFlying() && body.isLeashed()) { flight.stop(); return; }
            body.setPredatorFlying(true);
            var goal = corner > corners ? crown : surveyPoint(corner);
            if (!CanopySite.clearBody(level(), body, goal)) { failed("survey_obstructed", Reason.NO_ROOM); return; }
            if (body.onGround() || body.distanceToSqr(goal) > 1) {
                flight.flyToFeet(goal, false);
                return;
            }
            corner++;
            return;
        }
        GameplayLog.event(body, "predator", "nest site selected site={} stand={} tree_height={}", site.cell(), site.stand(), site.height());
        startTrip();
    }

    private Vec3 surveyPoint(int index) {
        double angle = index * Math.PI / 2;
        return crown.add(Math.cos(angle) * SURVEY_RADIUS, 0, Math.sin(angle) * SURVEY_RADIUS);
    }

    private void startTrip() {
        phase(mouth().purpose() == Purpose.NEST ? Phase.PLACE : Phase.SOURCE);
    }

    private void source() {
        stick = level().getEntitiesOfClass(ItemEntity.class, body.getBoundingBox().inflate(16), this::looseStick).stream()
                .min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
        if (stick != null) {
            sourceFeet = itemStand(stick);
            if (sourceFeet != null) { phase(Phase.GATHER); return; }
            stick = null;
        }
        var stand = BlockPos.containing(site.stand());
        var leaves = new ArrayList<BlockPos>();
        for (var pos : BlockPos.betweenClosed(stand.offset(-4, -2, -4), stand.offset(4, 5, 4))) {
            if (level().hasChunkAt(pos) && level().getBlockState(pos).is(BlockTags.LEAVES)
                    && SurfaceApproach.supported(body, leafFeet(pos))) leaves.add(pos.immutable());
        }
        leaves.sort(Comparator.comparingDouble(pos -> site.stand().distanceToSqr(leafFeet(pos))));
        leaf = leaves.stream().limit(8).filter(pos -> flight.canFlyToFeet(leafFeet(pos))).findFirst().orElse(null);
        if (leaf == null) { failed("no_reachable_twig_source", Reason.NO_CONTACT); return; }
        sourceFeet = leafFeet(leaf);
        phase(Phase.GATHER);
    }

    private Vec3 leafFeet(BlockPos pos) { return Vec3.atBottomCenterOf(pos.above()); }

    private boolean looseStick(ItemEntity item) {
        return item.isAlive() && !item.hasPickUpDelay() && item.getItem().is(Items.STICK) && body.distanceToSqr(item) <= 16 * 16;
    }

    private Vec3 itemStand(ItemEntity item) {
        double reach = MouthPlacement.position(body).subtract(body.position()).horizontalDistance();
        return SurfaceApproach.contactStands(body, item.position(), reach, null, at -> Math.abs(at.y - item.getY()) < .15)
                .stream().limit(4).filter(flight::canFlyToFeet).findFirst().orElse(null);
    }

    private void gather() {
        if (stick != null && (!stick.isAlive() || !stick.getItem().is(Items.STICK))
                || leaf != null && (!level().hasChunkAt(leaf) || !level().getBlockState(leaf).is(BlockTags.LEAVES))
                || !SurfaceApproach.supported(body, sourceFeet)) { failed("twig_source_changed", Reason.NO_CONTACT); return; }
        if (!flight.landForBuild(sourceFeet)) return;
        if (!mouth().freeForExternalWork()) { flight.stop(); return; }
        if (stick != null) {
            if (!face(stick.position())) return;
            var took = ItemContact.take(body, stick, one -> { mouth().set(Purpose.NEST, one); return true; });
            if (took == Take.WAITING) return;
            if (took == Take.GONE) { failed("stick_out_of_reach", Reason.NO_CONTACT); return; }
            GameplayLog.event(body, "predator", "nest twig taken source=stick drop={} remaining={}", stick.getUUID(), stick.getItem().getCount());
        } else {
            if (!face(Vec3.atBottomCenterOf(site.cell()))) return;
            if (++gesture < ClipMarkers.of(Behaviors.NEST_HARVEST).length()) return;
            var point = MouthPlacement.position(body);
            level().sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, level().getBlockState(leaf)),
                    point.x, sourceFeet.y + .015, point.z, 6, .04, .03, .04, .02);
            mouth().set(Purpose.NEST, new ItemStack(Items.STICK));
            GameplayLog.event(body, "predator", "nest twig taken source=leaf block={}", leaf);
        }
        stick = null;
        leaf = null;
        phase(Phase.PLACE);
    }

    private boolean canPlaceAt(BlockPos cell) {
        if (frame == null) return body.life().home() == null && CanopySite.available(level(), cell);
        return level().getBlockEntity(cell) instanceof PredatorNestFrameBlock.FrameEntity block && body.getUUID().equals(block.founder());
    }

    private void place() {
        var cell = site.cell();
        var current = CanopySite.inspect(level(), body, cell);
        if (current == null || !current.stand().equals(site.stand()) || !canPlaceAt(cell)) {
            failed("site_changed", Reason.NO_ROOM); return;
        }
        if (!flight.landForBuild(current.stand()) || !face(current.pad())) return;
        if (++gesture < ClipMarkers.of(Behaviors.NEST_PLACE).length()) return;
        if (!mouth().handOne(Purpose.NEST, twig -> lay(cell))) { failed("placement_or_claim_refused", Reason.NO_ROOM); return; }
        flight.stop();
    }

    private boolean lay(BlockPos pos) {
        var old = level().getBlockState(pos);
        int twigs = old.isAir() ? 0 : old.getValue(PredatorNestFrameBlock.TWIGS);
        if (twigs < PredatorNestFrameBlock.MAX_TWIGS) {
            var next = ModBlocks.PREDATOR_NEST_FRAME.get().defaultBlockState().setValue(PredatorNestFrameBlock.TWIGS, twigs + 1);
            if (!level().setBlock(pos, next, Block.UPDATE_ALL)) return false;
            if (frame == null) {
                ((PredatorNestFrameBlock.FrameEntity) level().getBlockEntity(pos)).setFounder(body.getUUID());
                frame = new FoundingFrame(level().dimension().location().toString(), pos.asLong(), twigs + 1, level().getGameTime());
                body.setPersistenceRequired();
                if (twigs > 0) GameplayLog.event(body, "predator", "nest frame adopted site={} kept_twigs={}", pos, twigs);
            } else frame = frame.observed(twigs + 1);
            GameplayLog.event(body, "predator", "nest frame twigs={} site={}", twigs + 1, pos);
            return true;
        }
        var previous = (PredatorNestFrameBlock.FrameEntity) level().getBlockEntity(pos);
        // The frame is one cell (unchanged this package); the finished nest is the real 2x2 aerie. A site with no real
        // room for the other three cells fails the completion cleanly here, the same way a missing claim already did.
        if (!((LargeNestBlock) ModBlocks.PREDATOR_NEST.get()).placeNatural(level(), pos, Direction.NORTH)) return false;
        if (!body.life().assignHome(GlobalPos.of(level().dimension(), pos))) {
            level().setBlock(pos, old, Block.UPDATE_ALL);
            ((PredatorNestFrameBlock.FrameEntity) level().getBlockEntity(pos)).restoreFounder(previous);
            return false;
        }
        if (frame == null) GameplayLog.event(body, "predator", "nest frame adopted site={} kept_twigs={}", pos, twigs);
        frame = null;
        GameplayLog.event(body, "predator", "nest built home={} twigs={}", pos, twigs + 1);
        return true;
    }

    private boolean face(Vec3 contact) {
        float yaw = SurfaceApproach.yaw(body.position(), contact);
        SurfaceApproach.face(body, yaw);
        return Math.abs(Mth.wrapDegrees(body.bodyYaw() - yaw)) <= 10;
    }

    void failed(String reason, Reason why) {
        reject(site == null ? null : site.cell(), reason, why);
        flight.stop();
    }

    private void reject(BlockPos pos, String reason, Reason why) {
        if (pos == null) surveyed = true;
        else {
            sitesToday().fail(pos.toShortString(), why, 0, null);
            if (frame != null && level().hasChunksAt(pos.offset(-2, 0, -2), pos.offset(2, 0, 2))) {
                if (level().getBlockEntity(pos) instanceof PredatorNestFrameBlock.FrameEntity block && body.getUUID().equals(block.founder()))
                    block.setFounder(null);
                frame = null;
            }
        }
        GameplayLog.limited(body, "predator", "nest_build_" + reason, 200,
                "nest build refused reason={} site={} used={}", reason, pos == null ? "none" : pos, sites.used());
    }

    private void cancelSearch() {
        if (search != null) { search.cancel(body); search = null; }
    }

    void stop() {
        cancelSearch();
        site = null; stick = null; leaf = null; gesture = 0;
        if (body.onGround()) mouth().releaseItems(Purpose.NEST, 20);
    }

    void save(CompoundTag tag) {
        if (frame == null) return;
        var data = new CompoundTag();
        data.putString("Dimension", frame.dimension());
        data.putLong("Pos", frame.pos());
        data.putInt("Twigs", frame.twigs());
        data.putLong("Since", frame.since());
        tag.put("FoundingFrame", data);
    }

    void load(CompoundTag tag) {
        var data = tag.getCompound("FoundingFrame");
        frame = data.contains("Pos") ? new FoundingFrame(data.getString("Dimension"), data.getLong("Pos"),
                data.getInt("Twigs"), data.getLong("Since")) : null;
    }
}
