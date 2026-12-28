package io.github.longshou.mcyukkuri.settlement;

import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyLife.Stage;
import io.github.longshou.mcyukkuri.headwear.JunkHeadwear;
import io.github.longshou.mcyukkuri.human.GarbageBinBlock;
import io.github.longshou.mcyukkuri.human.GarbageBinBlockEntity;
import io.github.longshou.mcyukkuri.intent.DriveMath;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.life.MealRoute;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.Toxins;
import io.github.longshou.mcyukkuri.life.TravelRange;
import io.github.longshou.mcyukkuri.life.YukkuriLife;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Shove;
import io.github.longshou.mcyukkuri.motor.geom.RamContact;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * One real serving from a street bin. A standing bin keeps its contents out of reach: the body shoves it from one side and it
 * falls the other way only if the shove beats its load. A fallen bin is rummaged at its open mouth.
 */
public final class GarbageSearch implements MotorOwner {
    private static final int RADIUS = 8;
    /** Width of the selected adult body export (12.8 units, body_geometry.json): a shove's mass is relative to it. */
    private static final double ADULT_WIDTH = .8;
    /** Extra run-up from the adjacent stand so the collision stroke reads before recoil. */
    private static final double RAM_RUN_UP = .18;
    private enum Phase { WALK, SNIFF, RAM, RAM_TIPPED, NOSE_IN, BRAID_APPROACH, MOUTH_APPROACH, CARRY, RETREAT }

    /** The stand to work from; {@code fall} is where a standing bin goes when shoved from {@code stand}, null at a fallen bin's mouth. */
    private record Point(GarbageBinBlockEntity bin, BlockPos stand, Direction fall) {
        Vec3 approach() {
            var center = Vec3.atBottomCenterOf(stand);
            return fall == null ? center : center.subtract(Vec3.atLowerCornerOf(fall.getNormal()).scale(RAM_RUN_UP));
        }
        float yaw() {
            var inward = fall == null ? bin.getBlockState().getValue(GarbageBinBlock.FACING).getOpposite() : fall;
            return SurfaceApproach.yaw(Vec3.ZERO, Vec3.atLowerCornerOf(inward.getNormal()));
        }
    }
    private final YukkuriEntity body;
    private Point point;
    /** The bin stand the clock's look found (a memory the offer is made from), good while the bin has something for it; {@code plan} only takes it. */
    private Point sighted;
    private BlockPos refusedDrop;
    private Vec3 aim;
    private Phase phase;
    private long nextScan, nextTake, deadline;
    /** It gave this bin up: the chooser refuses the errand on {@link #facts} once it ends, also when something else stops the retreat. */
    private boolean failed;
    private int rams;
    private MealRoute braid;
    private Vec3 braidContact;
    private Shove stroke;
    /** Every leg on foot (to the stand, round to the other side, away from a person, away with the loot) is this one route. */
    private final GoTo.Travel travel = new GoTo.Travel();

    public GarbageSearch(YukkuriEntity body) { this.body = body; }
    private ServerLevel level() { return (ServerLevel)body.level(); }
    private long now() { return level().getGameTime(); }
    @Override public String ownerId() { return Behaviors.HOUSE_SCAVENGE; }
    @Override public boolean active() { return rummaging() || phase == Phase.RAM || phase == Phase.RAM_TIPPED; }
    public boolean rummaging() { return phase == Phase.NOSE_IN; }
    public boolean targeting(BlockPos pos) { return point != null && point.bin().getBlockPos().equals(pos) && phase != Phase.RETREAT && phase != Phase.CARRY; }

    private boolean eligible() {
        var brood = body.family().brood();
        var identity = body.status().identity();
        // A fed stray still goes for a bin when its own bare head would wear what the bin holds.
        boolean bareStray = identity == Identity.STRAY && wantsJunk();
        if (body.life().nutrition() >= 40 && !bareStray || body.family().stage() == Stage.BABY
                || brood != null && !brood.cancelled && !brood.complete()
                || body.profile().dangerToYukkuri() || body.profile().houseBody() || body.isPassenger()
                || body.isInWaterOrBubble() || body.isOnFire() || body.settlement().underway()
                || body.settlement().settlementMember() || SettlementEvents.shelterBarred(body)
                || !body.habitat().mouthFreeForLoad()) return false;
        if (identity == Identity.STRAY) return true;
        var family = FamilyData.get(level());
        return identity == Identity.WILD_FAMILY && !hasKin(family, body.family().partner())
                && !hasKin(family, body.family().mother()) && !hasKin(family, body.family().father())
                && family.children(body.getUUID()).stream().noneMatch(child -> hasKin(family, child))
                && (body.habitat().shelter() == null || !body.habitat().shelter().hasFoodFor(body));
    }

    private static boolean hasKin(FamilyData family, UUID id) {
        if (id == null) return false;
        var person = family.person(id);
        return person == null || person.status != FamilyData.Status.DEAD && person.status != FamilyData.Status.REMOVED;
    }

    /** The bin it could go through now when a stand at one is already known, else null. Reads only. */
    public BlockPos wantedTarget() {
        return sighted != null && stillThere(sighted) ? sighted.bin().getBlockPos() : null;
    }
    /** What giving up the bin at {@code pos} turns on: its own hunger, and how the bin lies and what is left in it. */
    public Object facts(BlockPos pos) {
        return level().getBlockEntity(pos) instanceof GarbageBinBlockEntity bin
                ? List.of(YukkuriLife.band(body.life().nutrition()), bin.tipped(), bin.load()) : "gone";
    }

    /** The passive clock's look (YukkuriLife.tick): remember a bin stand it can walk to, so the errand is only offered once one is known. */
    public void look() {
        if (body.tickCount % 10 != 0 || phase != null || now() < nextScan || now() < nextTake || !eligible() || wantedTarget() != null) return;
        nextScan = now() + 80;
        var here = body.blockPosition();
        var options = new ArrayList<Point>();
        for (int z = (here.getZ() - RADIUS) >> 4; z <= (here.getZ() + RADIUS) >> 4; z++)
            for (int x = (here.getX() - RADIUS) >> 4; x <= (here.getX() + RADIUS) >> 4; x++) {
                var chunk = level().getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var candidate : chunk.getBlockEntities().values()) {
                    if (!(candidate instanceof GarbageBinBlockEntity bin) || bin.isRemoved()) continue;
                    var pos = bin.getBlockPos();
                    if (here.distSqr(pos) > RADIUS * RADIUS || (serving(bin) < 0 && topFood(bin) == null)
                            || body.drive().refused(new DriveMath.Key(YukkuriLife.DOMAIN, "garbage", pos), facts(pos))) continue;
                    for (var point : points(bin)) if (allowedByFamily(point.stand()) && body.life().dryStand(point.stand())) options.add(point);
                }
            }
        sighted = options.stream().sorted(Comparator.comparingDouble(p -> here.distSqr(p.stand()))).limit(4)
                .filter(p -> SurfaceApproach.canApproach(body, p.approach())).findFirst().orElse(null);
    }

    /** Take the stand the look found and start for it; false when it has gone stale (the bin emptied, broken or refused meanwhile). */
    public boolean plan() {
        var found = sighted;
        sighted = null;
        if (found == null || !wants0(found)) return false;
        point = found;
        aim = point.approach();
        travel.stop();
        phase = Phase.WALK; rams = 0;
        GameplayLog.event(body, "forage", "garbage approach point={} tipped={}", point.bin().getBlockPos(), point.fall() == null);
        return true;
    }
    /** The sighted bin is still there with something worth taking, and the body may go (the cheap part; the route was found by the look). */
    private boolean stillThere(Point found) {
        return now() >= nextTake && eligible() && !found.bin().isRemoved() && (serving(found.bin()) >= 0 || topFood(found.bin()) != null);
    }
    private boolean wants0(Point found) { return stillThere(found) && SurfaceApproach.canApproach(body, found.approach()); }

    /** A fallen bin is worked at its mouth; a standing one from any side whose opposite side is open for it to fall into. */
    private ArrayList<Point> points(GarbageBinBlockEntity bin) {
        var out = new ArrayList<Point>();
        var pos = bin.getBlockPos();
        if (bin.tipped()) out.add(new Point(bin, pos.relative(bin.getBlockState().getValue(GarbageBinBlock.FACING)), null));
        else for (var side : Direction.Plane.HORIZONTAL)
            if (GarbageBinBlock.canFall(level(), pos, side.getOpposite())) out.add(new Point(bin, pos.relative(side), side.getOpposite()));
        return out;
    }

    private boolean allowedByFamily(BlockPos target) {
        var data = FamilyData.get(level());
        for (var child : data.children(body.getUUID()))
            if (level().getEntity(child) instanceof YukkuriEntity young && !young.family().adult() && young.life().foundShelter() != null
                    && young.blockPosition().distSqr(target) > TravelRange.NURSE_RADIUS * TravelRange.NURSE_RADIUS) return false;
        return true;
    }

    /** Food first; a junk headwear only for a bare head that would wear it; then loose scraps a stray carries off. */
    private int serving(GarbageBinBlockEntity bin) {
        int junk = -1, scrap = -1;
        boolean hungry = body.life().nutrition() < 40;
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            var stack = bin.getItem(slot);
            if (hungry && edible(stack)) return slot;
            if (junk < 0 && JunkHeadwear.isItem(stack) && wantsJunk()) junk = slot;
            if (hungry && scrap < 0 && scrap(stack)) scrap = slot;
        }
        return junk >= 0 ? junk : scrap;
    }
    private boolean edible(ItemStack stack) {
        return !stack.isEmpty() && !stack.is(Items.ROTTEN_FLESH) && Toxins.dose(stack) == 0 && body.life().seeksFood(stack);
    }
    /** Edible loose food resting on top of a standing bin (reachable without tipping). */
    private net.minecraft.world.entity.item.ItemEntity topFood(GarbageBinBlockEntity bin) {
        if (bin.tipped() || body.life().nutrition() >= 40) return null;
        var top = bin.getBlockPos().above();
        return level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new AABB(top).inflate(0.25, 0.35, 0.25),
                it -> it.isAlive() && !it.hasPickUpDelay() && edible(it.getItem()))
                .stream().min(Comparator.comparingDouble(body::distanceToSqr)).orElse(null);
    }
    private boolean wantsJunk() {
        return JunkHeadwear.fits(body) && JunkHeadwear.accepts(body, SocialDisposition.contact(body, null));
    }
    private static boolean scrap(ItemStack stack) { return stack.is(Items.PAPER) || stack.is(Items.STICK) || stack.is(Items.FEATHER); }

    /** A bin's loot is in its mouth and it stands where it may set it down. Reads only. */
    public boolean canResumeCarry() {
        return body.habitat().carryingGarbage() && body.onGround() && !body.isPassenger() && !body.blockPosition().equals(refusedDrop);
    }

    public boolean resumeCarry() {
        if (!canResumeCarry()) return false;
        phase = Phase.CARRY;
        return true;
    }

    public boolean tick() {
        if (phase == Phase.CARRY || phase == Phase.RETREAT) {
            if (aim != null && (phase == Phase.CARRY || now() < deadline)) {
                var move = walk();
                if (move == SurfaceApproach.Result.MOVING || move == SurfaceApproach.Result.WAITING) return true;
            }
            return false;
        }
        if (point == null) return false;
        var bin = point.bin();
        var pos = bin.getBlockPos();
        if (!rummaging() && (!present(bin) || (serving(bin) < 0 && topFood(bin) == null))) {
            retreat(Vec3.atCenterOf(pos), "emptied_or_broken"); return true;
        }
        if (body.life().personality().temperament().is(Gate.WARY)) {
            var person = level().getEntitiesOfClass(LivingEntity.class, body.getBoundingBox().inflate(3),
                    y -> (y instanceof AbstractVillager || y instanceof Player && !y.isSpectator()) && body.distanceToSqr(y) <= 9
                            && body.hasLineOfSight(y)).stream().findFirst().orElse(null);
            if (person != null) { retreat(person.position(), "person_near"); return true; }
        }
        if (rummaging()) {
            if (body.motor().current() == stroke) return true;
            if (!(body.motor().last() instanceof Outcome.Done)) return giveUp("rummage_obstructed");
            if (!body.habitat().carryingGarbage()) { stop(); return false; }
            travel.stop();
            phase = Phase.CARRY;
            aim = DefaultRandomPos.getPosAway(body, 3, 1, Vec3.atCenterOf(pos));
            return true;
        }
        if (!eligible() || !allowedByFamily(point.stand())) { stop(); return false; }
        if (active()) {
            if (body.motor().current() == stroke) return true;
            if (!(body.motor().last() instanceof Outcome.Done)) return giveUp("ram_obstructed");
            if (phase == Phase.RAM_TIPPED && bin.tipped()) Performances.play(body, "fear.bin_tipped", Facts.of(""));
        }
        // Someone stood the bin up, or it fell meanwhile: work from where the bin now is.
        if (bin.tipped() != (point.fall() == null)) {
            var next = points(bin).stream().filter(p -> body.life().dryStand(p.stand()))
                    .min(Comparator.comparingDouble(p -> body.distanceToSqr(Vec3.atBottomCenterOf(p.stand())))).orElse(null);
            if (next == null) return giveUp("bin_blocked");
            walkTo(next, phase == Phase.RAM_TIPPED && bin.tipped() ? "knocked_over" : "bin_changed");
            return true;
        }
        if (phase == Phase.WALK || phase == Phase.MOUTH_APPROACH) {
            var winner = level().getEntitiesOfClass(YukkuriEntity.class, new AABB(point.stand()).inflate(1),
                    y -> y != body && y.life().usingGarbage(pos) && y.distanceToSqr(aim) <= 1
                            && (y.distanceToSqr(aim) < body.distanceToSqr(aim) || y.distanceToSqr(aim) == body.distanceToSqr(aim) && y.getId() < body.getId()));
            if (!winner.isEmpty()) {
                // On a standing bin, let a second hungry stray try another open side so two can tip a heavy bin together.
                if (!bin.tipped()) {
                    var other = points(bin).stream()
                            .filter(p -> !p.stand().equals(point.stand()) && body.life().dryStand(p.stand())
                                    && level().getEntitiesOfClass(YukkuriEntity.class, new AABB(p.stand()).inflate(0.6),
                                    y -> y != body && y.life().usingGarbage(pos)).isEmpty())
                            .min(Comparator.comparingDouble(p -> body.distanceToSqr(Vec3.atBottomCenterOf(p.stand())))).orElse(null);
                    if (other != null) { walkTo(other, "join_other_side"); return true; }
                }
                return giveUp("other_at_mouth");
            }
            var move = walk();
            // Coming down off a fallen bin it hopped onto, the way is only planned again once it has landed.
            if (move == SurfaceApproach.Result.BLOCKED && body.onGround()) return giveUp("no_route");
            if (move != SurfaceApproach.Result.ARRIVED) return true;
            SurfaceApproach.halt(body);
            float yaw = point.yaw();
            SurfaceApproach.face(body, yaw);
            if (Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) > Face.FACE_ARRIVED) return true;
            if (phase == Phase.MOUTH_APPROACH) return noseIn(bin);
            phase = Phase.SNIFF; deadline = now() + ClipMarkers.of(Behaviors.BIN_SNIFF).length();
            GameplayLog.event(body, "forage", "garbage sniff point={} tipped={}", pos, bin.tipped());
            return true;
        }
        if (phase == Phase.BRAID_APPROACH) {
            var move = walk();
            if (move != SurfaceApproach.Result.BLOCKED) {
                if (move != SurfaceApproach.Result.ARRIVED) return true;
                SurfaceApproach.face(body, braid.yaw());
                if (Math.abs(Mth.wrapDegrees(braid.yaw() - body.yBodyRot)) > Face.FACE_ARRIVED) return true;
                if (body.life().takeBinWithBraid(braid, braidContact, bin, receiver -> handBraidFood(bin, receiver))) {
                    stop();
                    return false;
                }
            }
            walkTo(point, "braid_contact_lost");
            phase = Phase.MOUTH_APPROACH;
            return true;
        }
        if (body.distanceToSqr(aim) > .25) { retreat(Vec3.atCenterOf(pos), "lost_contact"); return true; }
        var fall = point.fall();
        if (phase == Phase.SNIFF) SurfaceApproach.face(body, point.yaw());
        if (now() < deadline) return true;
        if (bin.tipped()) {
            var facing = bin.getBlockState().getValue(GarbageBinBlock.FACING);
            var outward = Vec3.atLowerCornerOf(facing.getNormal());
            // The can's mouth is at 13/16 in its south-facing frame; the contact is just outside its collider.
            braidContact = Vec3.atBottomCenterOf(pos).add(outward.scale(5 / 16.0 + .001)).add(0, .125, 0);
            if (phase == Phase.SNIFF && edible(bin.getItem(serving(bin))) && braid == null) {
                braid = MealRoute.choose(body, braidContact, SurfaceApproach.yaw(Vec3.ZERO, outward.reverse()), true);
                if (braid != null) {
                    phase = Phase.BRAID_APPROACH;
                    aim = braid.stand();
                    GameplayLog.event(body, "forage", "garbage nose_in point={} holder=braid", pos);
                    return true;
                }
            }
            return noseIn(bin);
        }
        if (!bin.tipped()) {
            var looseTop = topFood(bin);
            if (looseTop != null) {
                var one = looseTop.getItem().copyWithCount(1);
                if (body.life().beginBinMeal(one)) {
                    looseTop.getItem().shrink(1);
                    if (looseTop.getItem().isEmpty()) looseTop.discard();
                    nextTake = now() + 1200;
                    GameplayLog.event(body, "forage", "garbage top_pickup item={} count=1 point={} holder=mouth",
                            one.getItem(), pos);
                    stop();
                    return false;
                }
            }
        }
        double priorImpulse = bin.rockImpulseAt(now());
        double expectedPush = Math.pow(body.getBbWidth() / ADULT_WIDTH, 2)
                * (.5 + body.life().personality().boldness() / 100.) + .15 * rams;
        double effResist = GarbageTipMath.effectiveResist(bin.load(), priorImpulse);
        if (!GarbageTipMath.canKeepRamming(rams, priorImpulse, expectedPush, effResist)) return giveUp("too_heavy");
        phase = Phase.RAM;
        stroke = new Shove(pos, fall.getOpposite(), RamContact.CLIP, "impact", "impact",
                () -> present(bin) && !bin.tipped(),
                travel -> { shove(bin, fall, travel); return true; });
        if (!body.motor().run(this, stroke)) return giveUp("ram_refused");
        return true;
    }

    /**
     * Resolves the ram that just landed. The shove is the body's mass (width squared, an adult is 1) times its effort (boldness),
     * varied ±10% per ram; the bin's effective resistance falls as rocking momentum builds across repeated rams (by one or two
     * strays). So a big bold stray topples a half-empty bin at once, an ordinary stray or pair rocks a heavy bin down, and a tiny
     * or timid one gives up.
     */
    private void shove(GarbageBinBlockEntity bin, Direction fall, double travel) {
        rams++;
        double prior = bin.rockImpulseAt(now());
        double mass = Math.pow(body.getBbWidth() / ADULT_WIDTH, 2);
        double push = mass * (.5 + body.life().personality().boldness() / 100.) * (.9 + .2 * body.getRandom().nextDouble()) + .15 * (rams - 1);
        double resist = GarbageTipMath.effectiveResist(bin.load(), prior);
        boolean falls = push >= resist && GarbageBinBlock.canFall(level(), bin.getBlockPos(), fall);
        boolean strong = push >= .8 * resist;
        if (falls) {
            bin.clearRockImpulse();
            GarbageBinBlock.knockOver(level(), bin.getBlockPos(), fall);
            phase = Phase.RAM_TIPPED;
        } else {
            bin.addRockImpulse(now(), push);
            GarbageBinBlock.rock(level(), bin.getBlockPos(), fall, strong);
        }
        GameplayLog.event(body, "forage", "garbage ram point={} count={} push={} resist={} impulse={} tipped={} rock={} strokeTravel={}",
                bin.getBlockPos(), rams,
                String.format(Locale.ROOT, "%.2f", push), String.format(Locale.ROOT, "%.2f", resist),
                String.format(Locale.ROOT, "%.2f", prior), falls,
                falls ? "none" : strong ? "strong" : "weak", travel);
    }

    private void walkTo(Point next, String why) {
        point = next;
        braid = null;
        aim = next.approach();
        travel.stop();
        phase = Phase.WALK;
        GameplayLog.event(body, "forage", "garbage reroute point={} to={} why={}", next.bin().getBlockPos(), next.stand().toShortString(), why);
    }

    private boolean present(GarbageBinBlockEntity bin) {
        var pos = bin.getBlockPos();
        return level().hasChunkAt(pos) && level().getBlockEntity(pos) == bin;
    }

    private boolean noseIn(GarbageBinBlockEntity bin) {
        var pos = bin.getBlockPos();
        var facing = bin.getBlockState().getValue(GarbageBinBlock.FACING);
        phase = Phase.NOSE_IN;
        // Chen occasionally sweeps the bin with its tail (25%-40% by boldness); otherwise uses the mouth like other species.
        boolean tail = body.getVariant() == YukkuriVariant.CHEN
                && body.getRandom().nextFloat() < 0.25f + 0.15f * (body.life().personality().boldness() / 100f);
        String clip = tail ? YukkuriAction.BIN_NOSE_IN_TAIL.id() : Behaviors.BIN_NOSE_IN;
        stroke = new Shove(pos, facing, clip, "contact", "pull",
                () -> present(bin) && bin.tipped() && bin.getBlockState().getValue(GarbageBinBlock.FACING) == facing,
                travel -> take(bin, travel));
        if (!body.motor().run(this, stroke)) return giveUp("rummage_refused");
        GameplayLog.event(body, "forage", "garbage nose_in point={} tail={}", pos, tail);
        return true;
    }

    private boolean take(GarbageBinBlockEntity bin, double travel) {
        int slot = serving(bin);
        if (slot < 0 || !eligible() || !allowedByFamily(point.stand())) {
            if (slot < 0) Performances.play(body, "fear.bin_emptied", Facts.of(""));
            GameplayLog.event(body, "forage", "garbage pull refused point={} reason={}", bin.getBlockPos(),
                    slot < 0 ? "emptied" : "no_longer_eligible");
            return false;
        }
        var one = bin.getItem(slot).copyWithCount(1);
        boolean food = edible(one), wear = !food && JunkHeadwear.isItem(one);
        // Contact commit: the bin loses the piece in the same tick the mouth or the head takes it.
        boolean taken = food ? body.life().beginBinMeal(one)
                : wear ? JunkHeadwear.fit(body, null, SocialDisposition.contact(body, null), one)
                : body.habitat().receiveMouthLoad(one);
        if (!taken) {
            GameplayLog.event(body, "forage", "garbage pull refused point={} reason={}", bin.getBlockPos(),
                    wear ? "head_busy" : "mouth_refused");
            return false;
        }
        bin.removeItem(slot, 1);
        nextTake = now() + 1200;
        GameplayLog.event(body, "forage", "garbage pickup item={} count=1 source={} holder={} food={} left={} marker=pull strokeTravel={}",
                one.getItem(), bin.getBlockPos(), wear && body.life().custody().junk() != null ? "head" : "mouth", food, bin.load(), travel);
        return true;
    }

    private boolean handBraidFood(GarbageBinBlockEntity bin, Predicate<ItemStack> receiver) {
        var pos = bin.getBlockPos();
        if (!present(bin) || !bin.tipped()) return false;
        int slot = serving(bin);
        if (slot < 0 || !edible(bin.getItem(slot))) return false;
        var one = bin.getItem(slot).copyWithCount(1);
        if (!receiver.test(one)) return false;
        bin.removeItem(slot, 1);
        nextTake = now() + 1200;
        GameplayLog.event(body, "forage", "garbage pickup item={} count=1 source={} holder=braid food=true left={}",
                one.getItem(), pos, bin.load());
        GameplayLog.event(body, "meal", "pickup item={} count=1 source={} holder=braid", one.getItem(), pos);
        return true;
    }

    private void retreat(Vec3 from, String reason) {
        giveUp(reason);
        body.motor().cancel(this, "garbage_retreat");
        if (rummaging()) putDownScrap();
        Performances.play(body, "fear.garbage_retreat", Facts.of(""));
        travel.stop();
        phase = Phase.RETREAT; deadline = now() + 100;
        aim = body.status().reactions().threat().flight().destination(from, 5);
    }
    private boolean giveUp(String reason) {
        failed = true;
        GameplayLog.event(body, "forage", "garbage gave_up point={} reason={} rams={}", point.bin().getBlockPos(), reason, rams);
        return false;
    }
    private SurfaceApproach.Result walk() {
        if (phase == Phase.RETREAT) return SurfaceApproach.retreatResult(body, aim, null, 1);
        var goal = aim;
        return switch (travel.tick("garbage_walk", body, goal, 1, () -> SurfaceApproach.arrived(body, goal))) {
            case DONE -> SurfaceApproach.Result.ARRIVED;
            case RUNNING -> SurfaceApproach.Result.MOVING;
            default -> SurfaceApproach.Result.BLOCKED;
        };
    }
    private void putDownScrap() {
        refusedDrop = body.habitat().putDownMouthLoad() ? null : body.blockPosition();
    }
    public String activity() {
        return switch (phase) {
            case SNIFF -> Behaviors.BIN_SNIFF;
            case NOSE_IN -> Behaviors.BIN_NOSE_IN;
            case CARRY -> Behaviors.SHELTER_CARRY;
            case null, default -> Behaviors.SEEK_FOOD;
        };
    }
    public void stop() {
        if (phase == null) return;
        if (failed) body.drive().refuse(body.drive().held());
        failed = false;
        body.motor().cancel(this, "garbage_ended");
        if (phase == Phase.CARRY || rummaging()) putDownScrap();
        travel.stop();
        point = null; aim = null; phase = null; rams = 0;
        braid = null; braidContact = null; stroke = null;
        SurfaceApproach.stopWalking(body);
    }
}
