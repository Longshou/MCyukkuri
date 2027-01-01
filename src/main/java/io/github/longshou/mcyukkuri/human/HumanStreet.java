package io.github.longshou.mcyukkuri.human;

import io.github.longshou.mcyukkuri.motor.geom.DoorPassage;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.event.HomeClaim;
import io.github.longshou.mcyukkuri.family.FamilyData;
import io.github.longshou.mcyukkuri.family.FamilyNest;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.Expulsion;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.life.PetNestBlock;
import io.github.longshou.mcyukkuri.life.StallTheft;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.geom.OutingPace;
import io.github.longshou.mcyukkuri.shop.ShopRegistry;
import io.github.longshou.mcyukkuri.shop.ShopStaff;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.perception.Cue;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.perception.Sight;
import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.rules.ParkSeats;
import io.github.longshou.mcyukkuri.pet.rules.YardArrival;
import io.github.longshou.mcyukkuri.pet.stage.Staging;
import io.github.longshou.mcyukkuri.play.PlayBlock;
import io.github.longshou.mcyukkuri.play.PlayBlockEntity;
import io.github.longshou.mcyukkuri.play.PlayWant;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.settlement.FoundShelter;
import io.github.longshou.mcyukkuri.settlement.ShelterBlock;
import io.github.longshou.mcyukkuri.social.SocialDisposition;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.Identity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.EnumSet;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * One local encounter, driven by the resident's existing routine goal.
 *
 * <p>MAP (sections in file order; list them with {@code grep -n '// ==== '}):
 * <pre>
 * state                - constants, resident fields, warnings and actions
 * resident queries     - assignVillageAttitude, pick, observable, nearest, available, canCare, counter answers
 * care and theft       - eligibleMeal, care, target rules, crop/bowl/stall witnessing and shooing
 * help and scold       - helpPet/helpStep/comfort, scoldFromPlaza
 * step, kick and save  - step, chase, dry road, kick, tick, save/load
 * witnessing and grain - pickUpGrain, threatTo, witnessed hurt, scold memory, cue and gesture
 * stroll start         - Stroll state, save/load, canUse, start, counter steps, outing start, plaza gate, depart
 * plaza rest           - visitPlaza, seat pick, pause/rest, clearPlaza
 * crate and home return - crate leg, apple, returnHome/routeHome, collect for home
 * seats and picnic     - linger, seats, sit/stand, picnic half offers
 * the walk             - afterLeg/legStep, linger, shelter return, tick step, yard and door
 * pets and pace        - pet calls and gathering, pace legs, glance
 * </pre>
 */
final class HumanStreet {
    // ==== state ====
    static final int DAY = 24000, ROUTE_TICKS = 200;
    /** Vanilla refuses a path outright only while the body is off the ground or mid-step; a grounded body routes within a few ticks, so 20 ticks (1 s) cover a landing. */
    static final int HOME_ROUTE_WAIT = 20;
    static final byte KICK_EVENT = 91;
    static final byte FROWN_EVENT = 92;
    static final int KICK_POSE_TICKS = 10, FROWN_TICKS = 30;
    private static final int FEED_INTERVAL = 2400;
    /**
     * Ticks a resident keeps an animal it drove off out of its care: longer than a street routing beat, far shorter
     * than the driven-off claim's cooldown. A caring resident only scolds when truly pushed, so it holds the distance
     * longest; a cruel one scolds routinely and forgets soonest.
     */
    private static final int SCOLD_MEMORY_CARING = 2400, SCOLD_MEMORY_NEUTRAL = 1800, SCOLD_MEMORY_CRUEL = 1200;
    /** How long a resident keeps answering its own pet's plea for help after the pet reaches it. */
    private static final int HELP_TICKS = 400;
    private static final String FED_AFTER = "ResidentWildFeedAfter";
    private static final String KICK_DAY = "StreetKickDay";
    private static final double CONTACT_SQ = 4, CLOSE_SQ = 1.44, PARTED_SQ = 9;
    /** How near a seen point must lie to a witnessed fixture: a whole cell (a bowl or a crop), or only the rim touched at a crate tug. */
    private static final double CELL = 1, RIM = .2;
    private final HumanNpc npc;
    private final Map<UUID, Warning> warnings = new HashMap<>();
    private final Map<UUID, Long> scolded = new HashMap<>();
    private long actionDay = Long.MIN_VALUE, nextPlayerFrown;
    private int actions;
    private long beatUntil;
    private boolean chasing;
    private Vec3 chaseStand;
    private YukkuriEntity activeTarget;
    private record Help(YukkuriEntity pet, YukkuriEntity stray, BlockPos site, long until, boolean careCall) {}
    private Help help;
    private Path helpPath;
    private record CropShoo(YukkuriEntity thief, BlockPos stand, Vec3 from, long until) {}
    private CropShoo cropShoo;
    private Path cropShooPath;
    private YukkuriEntity lastPetted;
    private long nextDirtLook, nextAskLook;
    int kickPose, frownPose;

    private static final class Warning {
        final long at;
        boolean seen, parted;
        long blockedUntil;
        Warning(long at) { this.at = at; }
    }

    HumanStreet(HumanNpc npc) { this.npc = npc; }

    // ==== resident queries ====
    /** Only one template slot can produce an abuser, and only one roll in six uses it. */
    void assignVillageAttitude() {
        int roll = npc.getRandom().nextInt(6);
        npc.setAttitude(npc.getTags().contains("mcy_street_special")
                ? roll == 0 ? HumanNpc.Attitude.CRUEL : roll <= 3 ? HumanNpc.Attitude.CARING : HumanNpc.Attitude.NEUTRAL
                : HumanNpc.Attitude.NEUTRAL);
    }

    private long now() { return npc.level().getGameTime(); }
    private long day() { return Math.floorDiv(npc.level().getDayTime(), DAY); }

    YukkuriEntity pick() {
        if (!npc.streetActive() || !npc.onGround() || !observable()) return null;
        var window = npc.counterWindow();
        if (window != null && (npc.counterBusy() || counterRequest(window) != null)) return null;
        if (actionDay != day()) { actionDay = day(); actions = 0; }
        warnings.values().removeIf(warning -> now() >= Math.max(warning.at + DAY, warning.blockedUntil));
        return switch (npc.attitude()) {
            case CARING -> {
                var starving = nearest(8, y -> eligibleMeal(y) && canCare(y));
                yield starving != null ? starving : nearest(4, this::canCare);
            }
            case NEUTRAL -> null;
            case CRUEL -> {
                // A keeper at the hatch serves the counter: an abuser would otherwise strike a customer's pet over it.
                if (window != null || npc.level().isRaining()) yield null;
                yield actions >= 2 ? null : nearest(2, this::canStart);
            }
        };
    }

    boolean observable() {
        // An empty dedicated server can still tick explicitly loaded areas.
        return npc.level().players().isEmpty() || npc.level().getNearestPlayer(npc, 24) != null;
    }

    private YukkuriEntity nearest(double reach, Predicate<YukkuriEntity> eligible) {
        return npc.level().getEntitiesOfClass(YukkuriEntity.class, npc.getBoundingBox().inflate(reach, 1, reach), eligible)
                .stream().min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
    }

    private boolean available(YukkuriEntity y) {
        return y.isAlive() && !y.isPassenger() && !y.isVehicle() && !y.isLeashed() && !y.isInWaterOrBubble()
                && !y.isCommandPlaying() && !y.operations().active() && !y.pet().busy() && !y.life().isSleeping()
                && !y.family().birthDuty() && !y.isOnFire() && !y.profile().dangerToYukkuri() && !y.body().dying();
    }

    private boolean availableForCare(YukkuriEntity y, boolean starving) {
        return y.isAlive() && !y.isPassenger() && !y.isVehicle() && !y.isLeashed() && !y.isInWaterOrBubble()
                && (starving || !y.isCommandPlaying()) && !y.operations().active() && !y.pet().busy() && !y.life().isSleeping()
                && !y.family().birthDuty() && !y.isOnFire() && !y.profile().dangerToYukkuri() && !y.body().dying();
    }

    boolean canCare(YukkuriEntity y) {
        boolean starving = eligibleMeal(y);
        if (!npc.streetActive() || !observable() || npc.attitude() != HumanNpc.Attitude.CARING || !availableForCare(y, starving) || !npc.mayTend(y)
                || !npc.hasLineOfSight(y) || !y.hasLineOfSight(npc) || y.isPanicking()
                || npc.level().isRaining() && (npc.level().canSeeSky(BlockPos.containing(npc.getEyePosition()))
                || npc.level().canSeeSky(y.blockPosition()) || !SurfaceApproach.supportedGround(y, y.position()))) return false;
        boolean own = Custody.ownedBy(y, npc.getUUID());
        if (npc.walking() && (!own || y.outing().sound() && !starving)) return false;
        if (!own && (!y.status().identity().free() || Custody.harmRefusal(null, y, y.blockPosition()) != null)) return false;
        if (y.life().mealTicks() > 0 || !y.component(YukkuriComponents.MOUTH).freeForExternalWork()) return false;
        var relation = y.life().personality().relation(npc.getUUID());
        return (starving || SocialDisposition.humanWariness(y, npc, relation) <= .65)
                && (own || starving || y.social().contactWith(npc) || y.status().identity() == Identity.STRAY && npc.distanceToSqr(y) <= CONTACT_SQ)
                && (lastPetted != y || starving)
                && !remembersScold(y);
    }

    boolean counterGuest(YukkuriEntity y, Counter counter) {
        return y.status().identity() == Identity.STRAY && (y.family().adult() || y.family().subadult())
                && y.childhood().canLiveIndependently() && !Custody.protectedAnimal(y)
                && available(y) && y.onGround() && !y.isPanicking()
                && counter.onPublicSide(y.position()) && !y.life().avoidsField(counter.stand());
    }

    private YukkuriEntity counterRequest(Counter counter) {
        return nearest(1.5, y -> counterGuest(y, counter) && y.social().foodRequestTo(npc) && npc.hasLineOfSight(y));
    }

    private void answerCounter(YukkuriEntity stray, Counter counter) {
        if (eligibleMeal(stray) && care(stray)) {
            stray.social().stop();
            return;
        }
        var line = npc.attitude() == HumanNpc.Attitude.CARING ? "counter_gentle" : "warning";
        expulsionCue(stray, counter.stand(), line);
        stray.social().stop();
        GameplayLog.event(npc, "npc-care", "action=counter_shoo target={} stand={} attitude={} nutrition={} health={}",
                stray.getUUID(), counter.stand().toShortString(), npc.attitude(), stray.life().nutrition(), stray.getHealth());
    }

    /** A resident that just scolded an animal keeps it out of its care; the refusal is logged with that real reason. */
    private boolean remembersScold(YukkuriEntity y) {
        long until = scolded.getOrDefault(y.getUUID(), 0L);
        if (now() >= until) return false;
        if (now() >= nextPlayerFrown && npc.distanceToSqr(y) <= CONTACT_SQ && y.social().foodRequestTo(npc)) {
            nextPlayerFrown = now() + ROUTE_TICKS;
            npc.level().broadcastEntityEvent(npc, FROWN_EVENT);
            cue(npc, y, "warning");
        }
        GameplayLog.limited(npc, "npc-care", "street_scold." + y.getUUID(), 200,
                "action=street_care_skip target={} reason=scolded until={}", y.getUUID(), until);
        return true;
    }

    // ==== care and theft ====
    private boolean eligibleMeal(YukkuriEntity y) {
        return npc.careFood() > 0 && y.life().nutrition() <= 35 && y.body().toxin() == 0
                && (y.life().canEat() || y.family().needsMash() && y.life().canReceiveCareFood())
                && now() >= Custody.data(y).getLong(FED_AFTER);
    }

    boolean care(YukkuriEntity y) {
        if (!canCare(y)) return false;
        if (eligibleMeal(y)) {
            if (!y.life().beginCareMeal(new ItemStack(ModItems.GRAIN_REGULAR.get()), npc.getUUID())) return false;
            y.life().endBegFed();
            int before = npc.careFood();
            npc.drawCareFood(1);
            var fed = Custody.data(y).copy();
            fed.putLong(FED_AFTER, now() + FEED_INTERVAL);
            Custody.set(y, fed);
            npc.swing(InteractionHand.OFF_HAND);
            GameplayLog.event(npc, "npc-care", "action=begin_meal target={} food={}->{} nutrition={} result=accepted",
                    y.getUUID(), before, npc.careFood(), y.life().nutrition());
            return true;
        }
        y.life().personality().talk(npc.getUUID(), true);
        Performances.play(y, "joy.street_joy", Facts.of(""));
        npc.swing(InteractionHand.MAIN_HAND);
        lastPetted = y;
        GameplayLog.event(npc, "npc-care", "action=street_pet target={} food={}", y.getUUID(), npc.careFood());
        return true;
    }

    private boolean canTarget(YukkuriEntity y) {
        if (!npc.streetActive() || npc.level().isRaining()
                || !available(y) || y.profile().aquatic() || !y.onGround() || !npc.hasLineOfSight(y)
                || !npc.isWithinRestriction(y.blockPosition())) return false;
        var identity = y.status().identity();
        if (identity != Identity.STRAY && identity != Identity.WILD_FAMILY
                || !y.family().adult() && !y.family().subadult()
                || y.settlement().groupId() != null || y.settlement().society().slave()
                || y.family().brood() != null || y.family().partner() != null || !lone(y)) return false;
        if (y.life().mealTicks() > 0 || !y.component(YukkuriComponents.MOUTH).freeForExternalWork()
                || y.getHealth() < y.getMaxHealth() || y.body().toxin() > 0 || y.body().mold() > 0
                || !y.body().wounds().isEmpty() || y.body().footBurned() || y.status().marks().dirt() > 0
                || FamilyNest.atAssignedNest(y) || FamilyNest.rimNest(y) != null || Facilities.floor(y).getBlock() instanceof PetNestBlock
                || HomeClaim.occupiedNest(y) != null
                || ShelterBlock.shelter(y.level(), BlockPos.containing(y.position().add(0, .125, 0))) != null
                || !SurfaceApproach.supportedGround(y, y.position())) return false;
        return !Custody.protectedAnimal(y) && Custody.harmRefusal(null, y, y.blockPosition()) == null
                && y.pet().humanRank().id() < BadgeGrade.BRONZE.id()
                && (!(y.pet().voidBadge() || y.pet().abandoned()) || y.pet().visibleGrade() == BadgeGrade.NONE);
    }

    private boolean lone(YukkuriEntity y) {
        var family = FamilyData.get((ServerLevel) npc.level());
        for (UUID child : family.children(y.getUUID())) {
            var person = family.person(child);
            if (family.acknowledgesChild(y.getUUID(), child) && person != null
                    && (person.status == FamilyData.Status.ALIVE || person.status == FamilyData.Status.UNBORN)) return false;
        }
        return y.level().getEntitiesOfClass(YukkuriEntity.class, y.getBoundingBox().inflate(12, 4, 12),
                peer -> peer != y && peer.isAlive() && family.socialKin(y.getUUID(), peer.getUUID())).isEmpty();
    }

    private boolean canStart(YukkuriEntity y) {
        if (npc.distanceToSqr(y) > CONTACT_SQ || !canTarget(y)) return false;
        var warning = warnings.get(y.getUUID());
        if (warning != null && (!warning.seen || !warning.parted || now() < warning.blockedUntil || !HumanWorld.CRUELTY.get())) return false;
        return npc.attitude() == HumanNpc.Attitude.CRUEL && (crowding(y) || y.social().demandingFoodFrom(npc));
    }

    static void witnessedCropTheft(YukkuriEntity y, BlockPos crop) {
        var witness = y.level().getEntitiesOfClass(HumanNpc.class, y.getBoundingBox().inflate(Sight.HUMAN_RANGE), npc ->
                npc.streetActive() && !npc.level().isRaining() && npc.street.observable() && !npc.walking()
                        && npc.isWithinRestriction(crop) && (Senses.sees(npc, y) && Senses.sees(npc, crop.getCenter(), crop, CELL)
                                || Senses.perceives(npc, y, Cue.CROP_BITE) != null))
                .stream().min(Comparator.comparingDouble(y::distanceToSqr)).orElse(null);
        if (witness == null) return;
        witness.street.warn(y, "crop");
        GameplayLog.event(witness, "npc-care", "action=street_warn target={} health={} site={} attitude={}",
                y.getUUID(), y.getHealth(), crop, witness.attitude());
        y.life().warnedAtCrop(witness.getUUID(), crop);
        witness.street.prepareCropShoo(y);
    }

    private void prepareCropShoo(YukkuriEntity thief) {
        var toward = thief.position().subtract(npc.position()).multiply(1, 0, 1);
        // Take up to two steps into the open space, leaving room for the thief to turn and flee.
        double distance = toward.length();
        if (distance <= 1.5) return;
        var stand = BlockPos.containing(npc.position().add(toward.scale(Math.min(2, distance - 1.5) / distance)));
        cropShoo = new CropShoo(thief, stand, npc.position(), now() + 40);
        cropShooPath = null;
    }

    boolean shooingCrop() { return cropShoo != null; }

    void cropShooStep() {
        var shoo = cropShoo;
        var thief = shoo.thief();
        var nav = npc.getNavigation();
        if (cropShooPath == null) {
            var level = npc.level();
            for (var stand : BlockPos.withinManhattan(shoo.stand(), 1, 0, 1)) {
                if (stand.equals(npc.blockPosition()) || !npc.isWithinRestriction(stand) || !level.getFluidState(stand).isEmpty()
                        || !GarbageBinBlock.sturdyFloor(level, stand.below())) continue;
                var path = nav.createPath(stand, 0);
                if (path != null && path.canReach() && path.getNodeCount() <= 4 && nav.moveTo(path, .85)) {
                    cropShooPath = path;
                    break;
                }
            }
            if (cropShooPath == null) {
                GameplayLog.event(npc, "npc-care", "action=street_shoo_refused target={} reason=unreachable stand={}", thief.getUUID(), shoo.stand());
                stopCropShoo();
                return;
            }
        }
        npc.getLookControl().setLookAt(thief, 15, 15);
        if (!nav.isDone() && now() < shoo.until() && npc.distanceToSqr(thief) > 2.25) return;
        nav.stop();
        if (npc.distanceToSqr(shoo.from()) >= .25) {
            cue(npc, thief, "crop");
            GameplayLog.event(npc, "npc-care", "action=street_shoo target={} moved={}",
                    thief.getUUID(), npc.position().distanceTo(shoo.from()));
        }
        stopCropShoo();
    }

    void stopCropShoo() { cropShoo = null; cropShooPath = null; }

    static HumanNpc witnessedStallTake(YukkuriEntity y, BlockPos crate, Vec3 contact) {
        if (y.level().isRaining() || !StallTheft.maySteal(y)
                || !(y.level().getBlockEntity(crate) instanceof ProduceCrateBlockEntity)) return null;
        var witness = y.level().getEntitiesOfClass(HumanNpc.class, y.getBoundingBox().inflate(Sight.HUMAN_RANGE),
                npc -> npc.streetActive() && !npc.resting() && !npc.walking() && npc.street.observable()
                        && npc.isWithinRestriction(crate) && Senses.sees(npc, contact, crate, RIM))
                .stream().min(Comparator.comparingDouble(y::distanceToSqr)).orElse(null);
        if (witness == null) return null;
        witness.street.expulsionCue(y, crate, "warning");
        GameplayLog.event(witness, "npc-care", "action=stall_scold target={} crate={} attitude={} drove_off=true",
                y.getUUID(), crate.toShortString(), witness.attitude());
        return witness;
    }

    static void witnessedBowlTake(YukkuriEntity eater, BlockPos bowl) {
        var level = (ServerLevel) eater.level();
        var shop = ShopRegistry.get(level).shopAt(level, bowl.getCenter());
        var owner = Custody.view(eater).owner();
        if (shop != null && (shop.id.equals(owner) || shop.staff(owner))) return;
        var witness = level.getEntitiesOfClass(HumanNpc.class, eater.getBoundingBox().inflate(Sight.HUMAN_RANGE), npc ->
                !npc.inert() && npc.isAlive() && !npc.walking()
                        && !npc.getUUID().equals(owner)
                        && (npc.ownsYardBowl(bowl) || shop != null && shop.staff(npc.getUUID()))
                        && Senses.sees(npc, eater) && Senses.sees(npc, bowl.getCenter(), bowl, CELL))
                .stream().min(Comparator.comparingDouble(eater::distanceToSqr)).orElse(null);
        if (witness == null) return;
        witness.street.expulsionCue(eater, bowl, "warning");
        GameplayLog.event(witness, "npc-care", "action=bowl_scold target={} site={} attitude={}",
                eater.getUUID(), bowl, witness.attitude());
    }

    private void expulsionCue(YukkuriEntity thief, BlockPos site, String line) {
        warn(thief, line);
        Expulsion.driveOff(thief, npc, site);
    }

    private void warn(YukkuriEntity thief, String line) {
        rememberScold(thief);
        npc.level().broadcastEntityEvent(npc, FROWN_EVENT);
        cue(npc, thief, npc.attitude() == HumanNpc.Attitude.CRUEL ? "chase" : line);
    }

    private boolean crowding(YukkuriEntity y) {
        double distance = npc.distanceToSqr(y);
        return distance <= .85 * .85 || distance <= CLOSE_SQ && Senses.sees(npc, y);
    }

    void begin(YukkuriEntity y) {
        if (npc.attitude() == HumanNpc.Attitude.CRUEL) activeTarget = y;
    }

    boolean reacting() { return activeTarget != null; }

    // ==== help and scold ====
    /** Its own pet ran to its feet about a beggar: the resident answers in its own manner. */
    void helpPet(YukkuriEntity pet, YukkuriEntity stray) {
        var site = stray.blockPosition();
        if (npc.job() == HumanNpc.Job.RESIDENT && npc.level().isDay() && !npc.isTrading()) {
            help = new Help(pet, stray, site, now() + HELP_TICKS, false);
            helpPath = null;
        }
        gesture(npc, npc.attitude() == HumanNpc.Attitude.CRUEL ? "chase" : "warning");
        Expulsion.driveOff(stray, npc, site);
        GameplayLog.event(npc, "npc-care", "action=pet_help pet={} target={} attitude={} distance={}",
                pet.getUUID(), stray.getUUID(), npc.attitude(), Math.round(npc.distanceTo(stray)));
    }

    /** A caring resident heard a hungry trapped yukkuri calling for help and walks over only when it has food to feed it. */
    public void answerHelpCall(YukkuriEntity caller) {
        if (!npc.streetActive() || npc.attitude() != HumanNpc.Attitude.CARING || npc.job() != HumanNpc.Job.RESIDENT
                || !npc.level().isDay() || npc.isTrading() || help != null || !caller.isAlive()
                || !eligibleMeal(caller)) return;
        help = new Help(caller, caller, caller.blockPosition(), now() + HELP_TICKS, true);
        helpPath = null;
        GameplayLog.event(npc, "npc-care", "action=help_call_heard target={} distance={} food={}",
                caller.getUUID(), Math.round(npc.distanceTo(caller)), npc.careFood());
    }

    boolean helping() { return help != null; }

    /** The routine drives this while the answer lasts: the resident steps up to where the beggar stood or caller cried. */
    void helpStep() {
        var nav = npc.getNavigation();
        double reach = help.careCall() ? 3.0 : switch (npc.attitude()) { case CARING -> 3.5; case NEUTRAL -> 2.5; case CRUEL -> 1.5; };
        var site = help.careCall() && help.pet().isAlive() ? help.pet().blockPosition() : help.site();
        if (npc.distanceToSqr(Vec3.atBottomCenterOf(site)) > reach * reach && now() < help.until()) {
            if (helpPath == null) {
                npc.getLookControl().setLookAt(help.careCall() ? help.pet() : help.stray(), 30, 30);
                helpPath = nav.createPath(site, 0);
                if (helpPath != null && helpPath.canReach() && nav.moveTo(helpPath, .85)) return;
            } else if (!nav.isDone()) return;
        }
        nav.stop();
        if (help.careCall() && npc.distanceToSqr(help.pet()) <= 9.0) care(help.pet());
        else if (!help.careCall()) comfort(help.pet());
        stopHelp();
    }

    private void comfort(YukkuriEntity pet) {
        if (pet.isAlive() && pet.level() == npc.level() && npc.distanceToSqr(pet) <= 144) {
            npc.getLookControl().setLookAt(pet, 30, 30);
            npc.swing(InteractionHand.MAIN_HAND);
            Performances.play(pet, "joy.street_joy", Facts.of(""));
            pet.life().personality().talk(npc.getUUID(), true);
            // The kindly words to the pet hang above the head; a cruel owner only touches it.
            if (npc.attitude() != HumanNpc.Attitude.CRUEL)
                Staging.card((ServerLevel) npc.level(), npc.position().add(0, npc.getBbHeight() + .8, 0),
                        Component.translatable("human.mcyukkuri.street.plaza_comfort"), 40, 1);
            GameplayLog.event(npc, "npc-care", "action=pet_comfort pet={} distance={}", pet.getUUID(), npc.distanceTo(pet));
        }
    }

    /** The owner resting on a plaza bench scolds the insulter from where it sits, then comforts its pet; the stray avoids the spot. */
    void scoldFromPlaza(YukkuriEntity pet, YukkuriEntity stray) {
        npc.getLookControl().setLookAt(stray, 30, 30);
        gesture(npc, "plaza_scold");
        Expulsion.driveOff(stray, npc, stray.blockPosition());
        GameplayLog.event(npc, "npc-care", "action=pet_help pet={} target={} attitude={} distance={} where=plaza",
                pet.getUUID(), stray.getUUID(), npc.attitude(), Math.round(npc.distanceTo(stray)));
        comfort(pet);
    }

    void stopHelp() { help = null; helpPath = null; }

    // ==== step, kick and save ====
    boolean step(YukkuriEntity y) {
        var warning = warnings.get(y.getUUID());
        if (activeTarget != y || !observable() || !canTarget(y)) return false;
        npc.getLookControl().setLookAt(y, 30, 30);
        if (beatUntil != 0) {
            if (chasing) return chaseContinues(y);
            if (!warning.seen && now() < beatUntil && npc.distanceToSqr(y) <= CONTACT_SQ
                    && Senses.sees(y, npc)) {
                warning.seen = true;
                var contact = SocialDisposition.contact(y, npc);
                double confidence = SocialDisposition.confidence(contact.esteem());
                boolean wary = contact.wariness() > confidence;
                var facts = Facts.of("").band(wary ? "wary" : "confident");
                if (Performances.play(y, "sad.street_warning", facts)) {
                    GameplayLog.event(y, "npc-care", "action=street_warning_seen resident={} face={} wariness={} confidence={}",
                            npc.getUUID(), Performances.face("sad.street_warning", facts), contact.wariness(), confidence);
                }
            }
            return now() < beatUntil;
        }
        if (!canStart(y)) return false;
        npc.getNavigation().stop();
        if (warning == null) {
            warning = new Warning(now());
            warnings.put(y.getUUID(), warning);
            if (interrupted(y, warning)) return false;
            beatUntil = now() + 30;
            actions++;
            cue(npc, y, "warning");
            y.getLookControl().setLookAt(npc, 30, 30);
            GameplayLog.event(npc, "npc-care", "action=street_warn target={} health={} actions={} site=null", y.getUUID(), y.getHealth(), actions);
            return true;
        }
        if (!crowding(y)) return false;
        warning.parted = false;
        if (interrupted(y, warning)) return false;
        var away = away(y);
        if (!dryStreet(y, y.position(), away)) return false;
        var data = y.getPersistentData();
        if (npc.attitude() == HumanNpc.Attitude.CRUEL && npc.distanceToSqr(y) <= .85 * .85
                && (!data.contains(KICK_DAY) || data.getLong(KICK_DAY) != day())
                && dryStreet(y, y.position().add(away.scale(.5)), away)
                && npc.level().noCollision(y, y.getBoundingBox().move(away.scale(.5)).deflate(.01))) {
            kick(y, away);
            return false;
        }
        Vec3 destination = npc.position().add(away);
        var nav = npc.getNavigation();
        var stand = BlockPos.containing(destination);
        if (stand.equals(npc.blockPosition()) || !dryStreet(y, Vec3.atBottomCenterOf(stand), away)) return false;
        var path = nav.createPath(stand, 0);
        if (path == null || !path.canReach() || path.getNodeCount() > 2) return false;
        if (!nav.moveTo(path, .85)) return false;
        beatUntil = now() + ROUTE_TICKS;
        chasing = true;
        chaseStand = Vec3.atBottomCenterOf(stand);
        actions++;
        cue(npc, y, "chase");
        GameplayLog.event(npc, "npc-care", "action=street_chase target={} health={} actions={}", y.getUUID(), y.getHealth(), actions);
        return true;
    }

    private boolean chaseContinues(YukkuriEntity y) {
        return HumanWorld.CRUELTY.get() && now() < beatUntil && !npc.getNavigation().isDone() && !npc.horizontalCollision
                && npc.distanceToSqr(y) <= CONTACT_SQ && Senses.sees(npc, y) && dryStreet(y, y.position(), away(y))
                && dryStreet(y, chaseStand, away(y))
                && !interrupted(y, warnings.get(y.getUUID()));
    }

    private boolean interrupted(YukkuriEntity y, Warning warning) {
        var by = npc.level().getEntitiesOfClass(HumanNpc.class, npc.getBoundingBox().inflate(6, 2, 6),
                resident -> resident != npc && resident.streetActive() && resident.attitude() == HumanNpc.Attitude.CARING
                        && resident.distanceToSqr(npc) <= 36 && Senses.sees(resident, npc)
                        && Senses.sees(resident, y) && Senses.perceives(npc, resident, Cue.REBUKE) != null).stream().findFirst().orElse(null);
        if (by == null) return false;
        warning.blockedUntil = now() + DAY;
        if (!chasing) actions++;
        by.level().broadcastEntityEvent(by, FROWN_EVENT);
        cue(by, npc, "stop");
        GameplayLog.event(by, "npc-care", "action=street_stop target={} abuser={} until={}",
                y.getUUID(), npc.getUUID(), warning.blockedUntil);
        return true;
    }

    private Vec3 away(YukkuriEntity y) { return y.position().subtract(npc.position()).multiply(1, 0, 1).normalize(); }

    /** Preserve two full cells of road beyond the checked stand in the direction of motion. */
    private boolean dryStreet(YukkuriEntity y, Vec3 stand, Vec3 away) {
        if (away.lengthSqr() == 0 || !npc.onGround()) return false;
        for (double distance = 0; distance <= 2; distance += .5) {
            var feet = stand.add(away.scale(distance));
            var at = BlockPos.containing(feet);
            if (!npc.level().hasChunkAt(at) || !road(npc.level().getBlockState(at.below()))
                    || !SurfaceApproach.supportedGround(y, feet) || Custody.harmRefusal(null, y, at) != null) return false;
        }
        return true;
    }

    private static boolean road(BlockState floor) {
        return floor.is(Blocks.DIRT_PATH) || floor.is(Blocks.GRAVEL) || floor.is(Blocks.POLISHED_ANDESITE)
                || floor.is(Blocks.ANDESITE) || floor.is(Blocks.COBBLESTONE);
    }

    private void kick(YukkuriEntity y, Vec3 away) {
        float health = y.getHealth();
        y.nudge(away.x * .12, away.z * .12);
        Performances.play(y, "fear.street_kicked", Facts.of("street_kicked").to(npc).tone(SocialDisposition.tone(y, npc)));
        var personality = y.life().personality();
        int closeness = personality.relation(npc.getUUID()).closeness();
        personality.relationshipChanged(npc.getUUID(), Math.min(-8, -1 - closeness), 18);
        y.getPersistentData().putLong(KICK_DAY, day());
        npc.level().broadcastEntityEvent(npc, KICK_EVENT);
        actions++;
        GameplayLog.event(npc, "npc-care", "action=street_kick target={} health={}->{} actions={}",
                y.getUUID(), health, y.getHealth(), actions);
    }

    void tick() {
        if (help != null && helpPath == null && now() >= help.until()) stopHelp();
        if (now() >= nextDirtLook && npc.streetActive() && observable()) {
            nextDirtLook = now() + 60;
            var dirty = nearest(4, y -> y.status().identity() == Identity.STRAY && y.status().marks().dirt() >= 2
                    && y.isAlive() && Senses.sees(npc, y)
                    && SocialDisposition.dirtAversion(y, y.life().personality().relation(npc.getUUID()))
                    >= (npc.attitude() == HumanNpc.Attitude.CARING ? 1 : .5));
            if (dirty != null) {
                nextDirtLook = now() + 600;
                npc.getLookControl().setLookAt(dirty, 30, 30);
                npc.level().broadcastEntityEvent(npc, FROWN_EVENT);
                GameplayLog.event(npc, "npc-care", "action=street_dirt_frown target={} dirt={}", dirty.getUUID(), dirty.status().marks().dirt());
            }
        }
        if (now() >= nextAskLook && npc.streetActive() && observable() && !npc.isTrading()) {
            nextAskLook = now() + 20;
            answerForageAsk();
        }
        if (lastPetted != null && (!lastPetted.isAlive() || lastPetted.level() != npc.level()
                || npc.distanceToSqr(lastPetted) > PARTED_SQ)) lastPetted = null;
        scolded.values().removeIf(until -> now() >= until);
        if (warnings.isEmpty()) return;
        var level = (ServerLevel) npc.level();
        for (var entry : warnings.entrySet()) {
            var warning = entry.getValue();
            if (warning.seen && !warning.parted && level.getEntity(entry.getKey()) instanceof YukkuriEntity y
                    && npc.distanceToSqr(y) > PARTED_SQ) warning.parted = true;
        }
    }

    void save(CompoundTag tag) {
        if (actions > 0) {
            tag.putLong("StreetActionDay", actionDay);
            tag.putInt("StreetActions", actions);
        }
        var interventions = new ListTag();
        warnings.forEach((target, warning) -> {
            if (warning.blockedUntil <= now()) return;
            var saved = new CompoundTag();
            saved.putUUID("Target", target);
            saved.putLong("Until", warning.blockedUntil);
            interventions.add(saved);
        });
        if (!interventions.isEmpty()) tag.put("StreetInterventions", interventions);
    }

    void load(CompoundTag tag) {
        actionDay = tag.getLong("StreetActionDay");
        actions = tag.getInt("StreetActions");
        warnings.clear();
        for (var item : tag.getList("StreetInterventions", Tag.TAG_COMPOUND)) {
            var saved = (CompoundTag) item;
            if (!saved.hasUUID("Target") || saved.getLong("Until") <= now()) continue;
            var warning = new Warning(saved.getLong("Until") - DAY);
            warning.blockedUntil = saved.getLong("Until");
            warnings.put(saved.getUUID("Target"), warning);
        }
    }

    void cancel() { activeTarget = null; beatUntil = 0; chasing = false; chaseStand = null; }

    private void answerForageAsk() {
        var asker = nearest(10, y -> (y.forageTrip() != null && y.forageTrip().pilfer().asking(npc) || y.life().beggingAt(npc))
                && npc.hasLineOfSight(y));
        if (asker == null) return;
        boolean plainBeg = asker.life().beggingAt(npc);
        if (asker.forageTrip() != null && asker.forageTrip().pilfer().asking(npc)) asker.forageTrip().pilfer().answered(npc);
        if (eligibleMeal(asker)) {
            if (npc.distanceToSqr(asker) <= 9.0 && care(asker)) {
                GameplayLog.event(npc, "npc-care", "action=ask_answer target={} result=give attitude={} plainBeg={}",
                        asker.getUUID(), npc.attitude(), plainBeg);
                return;
            }
            if (npc.distanceToSqr(asker) > 9.0 && npc.attitude() == HumanNpc.Attitude.CARING && canCare(asker)) {
                answerHelpCall(asker);
                return;
            }
        }
        if (plainBeg) asker.life().endBegRefused();
        var line = npc.attitude() == HumanNpc.Attitude.CARING ? "counter_gentle" : "warning";
        expulsionCue(asker, npc.blockPosition(), line);
        GameplayLog.event(npc, "npc-care", "action=ask_answer target={} result=refuse attitude={} plainBeg={}",
                asker.getUUID(), npc.attitude(), plainBeg);
    }

    // ==== witnessing and grain ====
    /** Pick up an available real portion within reach. The same stock pays for feeding and bin transfers. */
    void pickUpGrain() {
        if (!npc.streetActive() || !observable() || npc.attitude() != HumanNpc.Attitude.CARING || npc.careFood() != 0
                || npc.walking() || npc.level().isRaining() || npc.tickCount % 40 != 13) return;
        var grain = npc.level().getEntitiesOfClass(ItemEntity.class, npc.getBoundingBox().inflate(1.25, .25, 1.25),
                item -> item.isAlive() && !item.hasPickUpDelay() && item.onGround()
                        && item.getItem().is(ModItems.GRAIN_REGULAR.get()) && npc.hasLineOfSight(item))
                .stream().min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
        if (grain == null) return;
        npc.takeStreetGrain();
        grain.getItem().shrink(1);
        if (grain.getItem().isEmpty()) grain.discard();
        npc.swing(InteractionHand.OFF_HAND);
        GameplayLog.event(npc, "npc-care", "action=street_pickup item={} count=1 food=0->1", grain.getUUID());
    }

    boolean threatTo(YukkuriEntity witness) {
        return activeTarget != null && beatUntil > now() && witness.distanceToSqr(npc) <= 64 && !witness.isLeashed()
                && Senses.sees(witness, npc) && (witness == activeTarget
                ? chasing || beatUntil - now() <= 10 && warnings.get(activeTarget.getUUID()).seen
                : !witness.status().identity().companion() && Senses.sees(witness, activeTarget))
                && canTarget(activeTarget);
    }

    static void witnessedHurt(YukkuriEntity y, Player player) {
        long now = y.level().getGameTime();
        var witness = y.level().getEntitiesOfClass(HumanNpc.class, y.getBoundingBox().inflate(8, 3, 8),
                resident -> resident.streetActive() && resident.attitude() == HumanNpc.Attitude.CARING
                        && Senses.sees(resident, y) && Senses.sees(resident, player))
                .stream().min(Comparator.comparingDouble(y::distanceToSqr)).orElse(null);
        if (witness == null || now < witness.streetFrownAfter()) return;
        witness.streetFrown(now + ROUTE_TICKS);
        witness.level().broadcastEntityEvent(witness, FROWN_EVENT);
        cue(witness, player, "player_frown");
        GameplayLog.event(witness, "npc-care", "action=street_player_frown player={} target={}", player.getUUID(), y.getUUID());
    }

    long frownAfter() { return nextPlayerFrown; }
    void frown(long until) { nextPlayerFrown = until; }

    void scoldSquatter(YukkuriEntity squatter) {
        rememberScold(squatter);
        npc.level().broadcastEntityEvent(npc, FROWN_EVENT);
        cue(npc, squatter, "warning");
        GameplayLog.event(npc, "npc-care", "action=yard_scold target={} distance={}",
                squatter.getUUID(), npc.distanceTo(squatter));
    }

    private void rememberScold(YukkuriEntity target) {
        int memory = switch (npc.attitude()) {
            case CARING -> SCOLD_MEMORY_CARING;
            case NEUTRAL -> SCOLD_MEMORY_NEUTRAL;
            case CRUEL -> SCOLD_MEMORY_CRUEL;
        };
        scolded.put(target.getUUID(), now() + memory);
    }

    private static void cue(HumanNpc actor, Entity recipient, String line) {
        actor.getLookControl().setLookAt(recipient, 30, 30);
        gesture(actor, line);
    }

    private static void gesture(HumanNpc actor, String line) {
        actor.swing(InteractionHand.MAIN_HAND);
        var level = (ServerLevel) actor.level();
        level.playSound(null, actor.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, .85f, 1);
        Staging.card(level, actor.position().add(0, actor.getBbHeight() + .35, 0),
                Component.translatable("human.mcyukkuri.street." + line), 40, 1);
    }

    // ==== stroll start ====
    /** Selects ordinary reachable street stands; a blocked leg tries the other side, then heads home. */
    static final class Stroll extends Goal {
        private static final int OUTING_INTERVAL = 3000;
        /** A wearer seen on the paving this recently still counts as the plaza's visible company at the gate. */
        private static final int COMPANY_MEMORY = 200;
        private enum Leg { NONE, GATE, TAKE, COLLECT, STOW }
        /** A bench cell, the board top the sitter's entity rests on, the long side it faces, and the ground spot in front of the seat it sits down from. */
        private record Seat(BlockPos cell, Vec3 top, Direction facing, Vec3 front) {}
        /** Within this of the spot in front of the seat (the cell beside the board) the owner turns round and sits down. */
        private static final double FRONT_REACH = .5;
        /** The walk ended this close to the spot but short of it: the owner shuffles the last bit (never onto the board). */
        private static final double FRONT_CREEP = 1.5;
        // Beyond the park's twelve-block calling distance the owner goes to the pet herself.
        private static final double CALL_RANGE = 16;

        private final HumanNpc npc;
        private Vec3 destination;
        private TownMarkers.ShelterSupply strollSite;
        private boolean finished;
        private Vec3 last;
        private int stalled;
        private int nextAt;
        private int detours;
        private Counter counter;
        private boolean counterArrived;
        private long counterBusyUntil;
        private List<YukkuriEntity> companions = List.of();
        private YukkuriEntity called;
        private int callUntil;
        private BlockPos fetchAt;
        private final Predicate<YukkuriEntity> obstacle = y -> y.isAlive() && !companions.contains(y);
        private boolean homeward;
        private boolean sheltering;
        private List<AABB> homeYards = List.of();
        private final Set<BlockPos> missedHomeStands = new HashSet<>();
        private Path homePath;
        /** Ticks the keeper has waited for a null route home to open (see {@link #HOME_ROUTE_WAIT}). */
        private int homeRouteWait;
        private int lagTicks;
        private HumanNpc.DoorExit doorWait;
        private int doorUntil;
        private double pace;
        private OutingPace.Mode paceMode = OutingPace.Mode.CRUISE;
        private boolean turnaroundWaiting;
        private boolean gatherHomeWait;
        private String legPhase;
        private Vec3 paceLastPos;
        private int legTicks, legSlowTicks, legWaitTicks;
        private double legDist, legReqSum, legSlowestMin, legMaxGap;
        private String legLastCap = "cruise";
        private YukkuriEntity glance;
        private int glanceAt;
        private long nextOuting;
        private Vec3 resume;
        private TownMarkers.BadgePlaza plaza;
        private long plazaUntil;
        /** Last tick a wearer was seen on a plaza paving (the choice may use the seconds before the gate, not one sample). */
        private long plazaCompanyAt = Long.MIN_VALUE;
        private double plazaWariness;
        /** Bound for a bench at the plaza: the owner walks to it, then sits with the leads off while the pets stay about. */
        private boolean plazaRest, plazaSat;
        /** Scenario hook: the next outing takes the plaza without the roll. */
        private boolean plazaForced;
        /** Scenario hook: the next stroll goes straight into the plaza rest, without the gate walk or the roll. */
        private boolean plazaRestWanted;
        private Vec3 parkDestination;
        private PlayBlockEntity facility;
        private Seat seat;
        private int seatCandidates;
        private long parkOpened;
        private int tiredTicks;
        private Leg leg = Leg.NONE;
        private Vec3 legThen, watch;
        private UUID picnicHalf;
        private boolean offered;
        private int halfTicks;
        private long picnicTryAt;
        private BlockPos picnicRefusedAt;
        private final EnumSet<Leg> tried = EnumSet.noneOf(Leg.class);

        Stroll(HumanNpc npc) {
            this.npc = npc;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        boolean outing() { return homeward || !companions.isEmpty(); }
        void restBeforeNextStroll() { nextAt = npc.tickCount + 40 + npc.getRandom().nextInt(80); }
        boolean calling(YukkuriEntity pet) { return called == pet; }
        boolean escorts(YukkuriEntity pet) { return companions.contains(pet) && pet.pet().ownedBy(npc.getUUID()); }
        HumanNpc.DoorExit doorWait() { return doorWait; }
        boolean waitingForCompanion() {
            return outing() && !parkLingering() && !plazaRest && called == null && doorWait == null
                    && (paceMode == OutingPace.Mode.WAIT || turnaroundWaiting || gatherHomeWait);
        }
        boolean gatheringForReturn() { return gatherHomeWait; }
        Vec3 doorFollowerStand(YukkuriEntity pet) {
            return doorWait != null && doorWait.keeperInPlace(npc) && trailing(doorWait, pet)
                    ? doorWait.stand(false) : null;
        }

        private boolean trailing(HumanNpc.DoorExit crossing, YukkuriEntity pet) {
            return pet.getLeashHolder() == npc && !crossing.cleared(pet);
        }
        boolean parkLingering() { return parkOpened != 0; }
        boolean picnicActive() { return parkLingering() && seat != null && (picnicHalf != null || npc.holdsPicnicFood() || npc.isUsingItem()); }
        boolean restingAtPlaza() { return plazaSat; }
        /** The paving the owner watches from its bench, or null when it is not resting at a plaza. */
        AABB plazaPaving() { return plazaSat && plaza != null ? plaza.paving() : null; }
        void forcePlaza() { plazaForced = true; }
        void forcePlazaRest() { plazaRestWanted = true; }
        PlayBlockEntity parkFacility() { return parkLingering() && facility != null && !facility.isRemoved() ? facility : null; }
        List<PlayBlockEntity> parkFacilities() {
            if (!parkLingering() || parkFacilities.isEmpty()) return List.of();
            return parkFacilities.stream().filter(f -> !f.isRemoved()).toList();
        }

        void save(CompoundTag tag) {
            if (outing() || picnicHalf != null) tag.putBoolean("OutingReturn", true);
            if (nextOuting > 0) tag.putLong("NextOuting", nextOuting);
            if (picnicHalf != null) tag.putUUID("PicnicHalf", picnicHalf);
        }
        void load(CompoundTag tag) {
            companions = List.of();
            called = null;
            homeward = tag.getBoolean("OutingReturn");
            nextOuting = tag.getLong("NextOuting");
            picnicHalf = tag.hasUUID("PicnicHalf") ? tag.getUUID("PicnicHalf") : null;
        }

        @Override public boolean canUse() {
            if (npc.tickCount % 10 == 0) noticePlazaCompany();
            // Ground navigation cannot create a path during the first airborne tick after a spawn.
            return npc.onGround() && npc.tickCount >= nextAt && !npc.leadingWalk() && !npc.isUsingItem()
                    && (plazaRestWanted || (homeward || npc.streetResident() && npc.holdsPicnicFood() ? !npc.isTrading() : npc.streetActive()));
        }

        /** Reads the plaza's company before the outing: a wearer seen on the paving stays in the keeper's mind for a few seconds. */
        private void noticePlazaCompany() {
            if (!(npc.level() instanceof ServerLevel level) || !TownMarkers.plazaLeisure(level)) return;
            var site = TownMarkers.badgePlaza(level, npc, 18);
            if (site != null && !site.company(npc).isEmpty()) plazaCompanyAt = level.getGameTime();
        }

        @Override public void start() {
            detours = 0;
            finished = false;
            resume = null;
            if (homeward) {
                if (companions.isEmpty()) {
                    companions = new ArrayList<>(npc.animals(Custody.Role.COMPANION).stream()
                            .filter(pet -> pet.outing().onOuting()).toList());
                    for (var pet : companions) pet.outing().leave(npc, npc.yardBowl());
                }
                returnHome("resume");
                return;
            }
            if (npc.holdsPicnicFood()) { returnHome("stow"); return; }
            if (npc.level().isRaining()) {
                if (npc.level().canSeeSky(npc.blockPosition()) && shelter()) return;
                route(Vec3.atBottomCenterOf(npc.home()));
                return;
            }
            if (plazaRestWanted) {
                plazaRestWanted = false;
                if (startPlazaRest()) return;
            }
            if (startOuting()) return;
            if (npc.getTags().contains(ShelterCartons.VOLUNTEER)) {
                strollSite = TownMarkers.shelterSupply((ServerLevel) npc.level(), npc.home());
            } else {
                var counter = Counter.atHome(npc.level(), npc.home());
                if (counter != null) {
                    boolean standable = standable(counter.stand());
                    // The way from a shop's home out to its hatch can be longer than the ordinary follow range: search the long range.
                    if (standable && route(Vec3.atBottomCenterOf(counter.stand()), npc.shopPath(counter.stand()))) {
                        this.counter = counter;
                        return;
                    }
                    GameplayLog.limited(npc, "npc-care", "counter_route", 200, "action=counter_route result={} stand={} home={}",
                            standable ? "unreachable" : "not_standable", counter.stand().toShortString(), npc.home().toShortString());
                }
            }
            Vec3 stand = DefaultRandomPos.getPos(npc, 8, 2);
            route(stand == null || strollSite != null && !strollSite.grounds().contains(stand)
                    ? Vec3.atBottomCenterOf(npc.home()) : stand);
        }

        Counter counterWindow() { return counterArrived && counterUnavailable() == null ? counter : null; }

        /** Why the keeper cannot serve right now, or null when the hatch is open. */
        private String counterUnavailable() {
            if (!npc.streetActive()) return "street_inactive";
            if (npc.walking() || npc.resting() || npc.isUsingItem()) return "busy";
            if (!npc.onGround()) return "airborne";
            if (npc.isOnFire() || npc.hurtTime != 0) return "hurt";
            if (npc.level().isRaining()) return "rain";
            if (!nearDestination() || npc.finishingDoorway()) return "off_stand";
            if (!dryFooting(counter.stand())) return "wet_footing";
            if (npc.level().getBlockCollisions(npc, npc.getBoundingBox()).iterator().hasNext()) return "obstructed";
            return counter.crate(npc.level()) == null ? "no_crate" : null;
        }

        boolean counterBusy() { return npc.level().getGameTime() < counterBusyUntil; }

        private void counterStep() {
            if (!counterArrived && npc.streetActive() && !npc.level().isRaining()) {
                if (atDestination()) {
                    npc.getNavigation().stop();
                    counterArrived = true;
                    if (counterWindow() != null) {
                        GameplayLog.event(npc, "npc-care", "action=counter_staffed stand={} home={}",
                                counter.stand().toShortString(), npc.home().toShortString());
                    }
                } else {
                    if (npc.finishingDoorway()) return;
                    if (npc.position().distanceToSqr(last) > .25) { last = npc.position(); stalled = 0; }
                    if (!npc.getNavigation().isDone() && ++stalled < ROUTE_TICKS) return;
                }
            }
            if (counterWindow() == null) {
                GameplayLog.event(npc, "npc-care", "action=counter_closed stand={} reason={}",
                        counter.stand().toShortString(), counterArrived ? counterUnavailable() : "route_ended");
                finished = true;
                return;
            }
            if (counterBusy()) return;
            var stray = npc.street.counterRequest(counter);
            if (stray != null) {
                // Hold service through the existing frown gesture.
                counterBusyUntil = npc.level().getGameTime() + FROWN_TICKS;
                npc.street.answerCounter(stray, counter);
                return;
            }
            if (!npc.swinging) {
                var outward = Vec3.atLowerCornerOf(counter.front().getNormal());
                npc.getLookControl().setLookAt(npc.getX() + outward.x, npc.getEyeY(), npc.getZ() + outward.z, 30, 30);
            }
        }

        List<YukkuriEntity> readyPets() {
            var yard = npc.yardBowl();
            // The hall's pet stays in the hall: the clerk is on duty there.
            if (yard == null || npc.badgeCounter() || npc.attitude() != HumanNpc.Attitude.CARING || npc.level().getGameTime() < nextOuting
                    || npc.level().isRaining() || npc.blockPosition().distSqr(npc.home()) > 100) return List.of();
            return npc.animals(Custody.Role.COMPANION).stream()
                    .filter(pet -> pet.blockPosition().distSqr(yard) <= 100 && pet.outing().wants(npc))
                    .limit(2).toList();
        }

        private boolean startOuting() {
            var ready = readyPets();
            if (ready.isEmpty()) return false;
            nextOuting = npc.level().getGameTime() + OUTING_INTERVAL;
            var yard = npc.yardBowl();
            if (!routeGate(yard)) {
                GameplayLog.event(npc, "npc-care", "action=outing_gate result=unreachable yard={}", yard);
                finished = true;
                return true;
            }
            companions = new ArrayList<>(ready);
            leg = Leg.GATE;
            return true;
        }

        /** Scenario hook: enters the plaza rest through the same pause, seat and sit steps the gate walk ends in. */
        private boolean startPlazaRest() {
            var site = TownMarkers.badgePlaza((ServerLevel) npc.level(), npc, 18);
            if (site == null) return false;
            companions = new ArrayList<>(npc.animals(Custody.Role.COMPANION).stream()
                    .filter(pet -> pet.distanceToSqr(npc) <= 144).limit(2).toList());
            if (companions.isEmpty()) return false;
            for (var pet : companions) pet.outing().leave(npc, npc.yardBowl());
            plaza = site;
            destination = npc.position();
            pauseAtPlaza();
            return true;
        }

        private boolean routeGate(BlockPos bowl) {
            // Use the open crossing of the actual rotated yard boundary, including yards with a wide gap in the fence.
            var yard = TownMarkers.yards((ServerLevel) npc.level(), bowl).findFirst().orElse(null);
            if (yard == null) return false;
            var gates = new ArrayList<BlockPos>();
            for (var inside : BlockPos.betweenClosed((int) yard.minX, bowl.getY(), (int) yard.minZ,
                    (int) yard.maxX - 1, bowl.getY(), (int) yard.maxZ - 1)) {
                for (var side : Direction.Plane.HORIZONTAL) {
                    var outside = inside.relative(side);
                    if (!yard.contains(outside.getCenter()) && standable(inside) && standable(outside)) gates.add(outside);
                }
            }
            gates.sort(Comparator.comparingDouble(pos -> npc.distanceToSqr(Vec3.atBottomCenterOf(pos))));
            return gates.stream().anyMatch(this::routeLeg);
        }

        private void depart() {
            var landmarks = npc.level().getEntitiesOfClass(Marker.class, new AABB(npc.home()).inflate(18),
                    m -> npc.isWithinRestriction(m.blockPosition()) && (m.getTags().contains("mcy_park_walk")
                            || m.getTags().contains("mcy_yard_street")));
            landmarks.sort(Comparator.comparing((Marker m) -> !m.getTags().contains("mcy_park_walk"))
                    .thenComparingDouble(npc::distanceToSqr));
            // As with the companion cover search, bound route probes when several lots overlap.
            turnaroundWaiting = false;
            pace = 0;
            int plazaProbes = visitPlaza();
            boolean routed = plaza != null;
            for (var marker : landmarks.stream().limit(8 - plazaProbes).toList()) {
                if (routed) break;
                if (marker.getTags().contains("mcy_park_walk")) {
                    if (!routePark(marker.position())) continue;
                    parkDestination = marker.position();
                } else if (!route(marker.position())) continue;
                routed = true;
                break;
            }
            if (!routed && landmarks.isEmpty()) {
                var stand = DefaultRandomPos.getPos(npc, 12, 2);
                routed = stand != null && npc.level().canSeeSky(BlockPos.containing(stand)) && route(stand);
            }
            if (!routed) { returnHome("destination_unreachable"); return; }
            lagTicks = 0;
            glanceAt = npc.tickCount;
            GameplayLog.event(npc, "npc-care", "action=outing_depart pets={} destination={}", companions.size(), GameplayLog.at(destination));
            beginPaceLeg("depart");
            var crate = crate();
            if (parkDestination != null && npc.getMainHandItem().isEmpty() && crate != null && PicnicFood.apple(crate.frontItem())
                    && companions.stream().anyMatch(pet -> pet.life().nutrition() <= pet.outing().picnicBand() + 15)) {
                if (!crateLeg(Leg.TAKE, parkDestination))
                    GameplayLog.event(npc, "npc-care", "action=picnic_take result=unreachable crate={}", npc.yardCrate());
            }
        }

        // ==== plaza rest ====
        private int visitPlaza() {
            var level = (ServerLevel) npc.level();
            if (!TownMarkers.plazaLeisure(level) || !companions.stream().allMatch(pet -> pet.outing().readyForPlaza())) return 0;
            var site = TownMarkers.badgePlaza(level, npc, 18);
            if (site == null || !npc.isWithinRestriction(site.marker().blockPosition()) || site.paving().contains(npc.position())) return 0;
            boolean company = !site.company(npc).isEmpty()
                    || plazaCompanyAt != Long.MIN_VALUE && level.getGameTime() - plazaCompanyAt <= COMPANY_MEMORY;
            boolean wearer = companions.stream().anyMatch(pet -> pet.pet().humanRank() != BadgeGrade.NONE);
            // A single choice from the gate leaves room for the existing park outing, even with company in sight.
            double chance = company ? .75 : wearer ? .45 : 0;
            boolean chosen = plazaForced || npc.getRandom().nextDouble() < chance;
            plazaForced = false;
            GameplayLog.event(npc, "npc-care", "action=outing_plaza_choice company={} wearer={} chance={} chosen={}",
                    company, wearer, chance, chosen);
            if (!chosen) return 0;
            var stands = plazaStands(site);
            if (routePlaza(stands)) plaza = site;
            return stands.size();
        }

        private List<BlockPos> plazaStands(TownMarkers.BadgePlaza site) {
            return site.stands((ServerLevel) npc.level(), npc, companions.size() + 1).filter(npc::isWithinRestriction).limit(2).toList();
        }

        private boolean routePlaza(List<BlockPos> stands) {
            return stands.stream().anyMatch(stand -> route(Vec3.atBottomCenterOf(stand), npc.standPath(stand)));
        }

        /** Somebody has walked onto the chosen plaza stand since: another free one there serves as well. */
        private boolean otherPlazaStand() {
            if (plaza == null || homeward || leg != Leg.NONE || resume != null) return false;
            var taken = npc.getBoundingBox().move(destination.subtract(npc.position()));
            return !npc.level().getEntitiesOfClass(YukkuriEntity.class, taken, obstacle).isEmpty() && routePlaza(plazaStands(plaza));
        }

        private Seat pickPlazaSeat(BlockPos skip) {
            var paving = plaza.paving().getCenter();
            var seats = seats(BlockPos.containing(paving.x, plaza.paving().minY, paving.z), new Vec3(paving.x, plaza.paving().minY + .5, paving.z));
            seatCandidates = seats.size();
            for (var candidate : ParkSeats.order(seats, npc.getUUID().hashCode())) {
                if (skip != null && candidate.cell().equals(skip)) continue;
                if (routeSeat(candidate)) return candidate;
            }
            return null;
        }

        private void pauseAtPlaza() {
            endPaceLeg();
            endGlance();
            npc.getNavigation().stop();
            double wariness = companions.stream().mapToDouble(pet ->
                    SocialDisposition.wariness(pet, pet.life().personality().relation(null))).max().orElseThrow();
            GameplayLog.event(npc, "npc-care", "action=outing_plaza_arrive stand={} pets={}",
                    GameplayLog.at(destination), companions.stream().map(YukkuriEntity::getUUID).toList());
            // A bench on the plaza lets the owner sit and watch, which keeps the pets about long enough for strays to see them.
            seat = pickPlazaSeat(null);
            plazaRest = seat != null;
            if (!plazaRest) GameplayLog.event(npc, "npc-care", "action=outing_sit result=no_seat candidates={}", seatCandidates);
            plazaWariness = wariness;
            plazaUntil = npc.level().getGameTime() + (plazaRest ? TownMarkers.plazaRest(wariness) : TownMarkers.plazaPause(wariness));
        }

        /** Walks to the bench, sits with the leads off and watches the pets; the pets' own needs, rain and dusk end it. */
        private void restAtPlaza() {
            var level = (ServerLevel) npc.level();
            if (level.getGameTime() >= plazaUntil) { returnHome("plaza_done"); return; }
            if (!TownMarkers.plazaLeisure(level)) { returnHome("plaza_dusk"); return; }
            if (!plazaSat) {
                if (npc.tickCount % 10 == 0 && !seatFree(seat)) {
                    GameplayLog.event(npc, "npc-care", "action=outing_sit result=taken seat={}", seat.cell().toShortString());
                    var other = pickPlazaSeat(seat.cell());
                    if (other != null) { seat = other; return; }
                    if (++stalled >= 4) returnHome("plaza_seat");
                    return;
                }
                if (!atStand()) {
                    if (!npc.getNavigation().isDone()) return;
                    if (frontGap() > FRONT_CREEP) {
                        if (!routeSeat(seat)) returnHome("plaza_seat");
                    } else if (++stalled >= ROUTE_TICKS) {
                        GameplayLog.event(npc, "npc-care", "action=outing_sit result=no_step seat={}", seat.cell().toShortString());
                        returnHome("plaza_seat");
                    } else npc.getMoveControl().setWantedPosition(seat.front().x, seat.front().y, seat.front().z, .45);
                    return;
                }
                plazaSat = true;
                plazaUntil = level.getGameTime() + TownMarkers.plazaRest(plazaWariness);
                endGlance();
                detachLeads("plaza");
                GameplayLog.event(npc, "npc-care", "action=outing_plaza_rest seat={}", seat.cell().toShortString());
            }
            npc.getNavigation().stop();
            stalled = detours = 0;
            npc.getLookControl().setLookAt(watched());
            sitDown();
        }

        private void clearPlaza() {
            plaza = null;
            plazaUntil = 0;
            plazaRest = plazaSat = false;
        }

        // ==== crate and home return ====
        private ProduceCrateBlockEntity crate() {
            var pos = npc.yardCrate();
            return pos != null && npc.level().hasChunkAt(pos)
                    && npc.level().getBlockEntity(pos) instanceof ProduceCrateBlockEntity crate && !crate.stall() ? crate : null;
        }

        private boolean crateLeg(Leg task, Vec3 then) {
            var crate = npc.yardCrate();
            if (ShopStaff.reaches(npc, crate.getCenter(), crate)) {
                beginLeg(task, then);
                return true;
            }
            for (var side : Direction.Plane.HORIZONTAL) {
                var stand = crate.relative(side);
                if (routeLeg(stand)) {
                    beginLeg(task, then);
                    return true;
                }
            }
            return false;
        }

        private void beginLeg(Leg task, Vec3 then) {
            leg = task;
            legThen = then;
            resume = null;
            detours = stalled = 0;
        }

        private boolean atCrate() {
            var pos = npc.yardCrate();
            return ShopStaff.reaches(npc, pos.getCenter(), pos);
        }

        private void takeApple() {
            var crate = crate();
            if (crate == null || !PicnicFood.apple(crate.frontItem()) || !npc.getMainHandItem().isEmpty()) return;
            var apple = PicnicFood.mark(crate.takeOne());
            npc.setItemSlot(EquipmentSlot.MAINHAND, apple);
            npc.swing(InteractionHand.MAIN_HAND);
            GameplayLog.event(npc, "npc-care", "action=picnic_take item={} crate={} count=1", apple.getItem(), crate.getBlockPos());
        }

        private void returnHome(String reason) {
            turnaroundWaiting = false;
            gatherHomeWait = false;
            endPaceLeg();
            if (!homeward) GameplayLog.event(npc, "npc-care", "action=outing_turn reason={}", reason);
            endGlance();
            doorWait = null;
            homeward = true;
            lagTicks = 0;
            clearPlaza();
            clearPark();
            clearLeg();
            if (npc.isUsingItem() && npc.holdsPicnicFood()) npc.stopUsingItem();
            sheltering = false;
            resume = null;
            detours = 0;
            nextPet(0);
        }

        private void continueHome() {
            if (collectForHome()) return;
            if (npc.holdsPicnicFood() && tried.add(Leg.STOW) && crate() != null) {
                if (crateLeg(Leg.STOW, null)) return;
                GameplayLog.event(npc, "npc-care", "action=picnic_stow result=unreachable crate={}", npc.yardCrate());
            }
            var home = Vec3.atBottomCenterOf(npc.home());
            var bowl = npc.yardBowl();
            homeYards = bowl == null ? List.of() : TownMarkers.yards((ServerLevel) npc.level(), bowl).toList();
            missedHomeStands.clear();
            if (!companions.isEmpty()) beginPaceLeg("return");
            if (returningToYard()) {
                homePath = null;
                last = npc.position();
                if (!arriveInYard(home)) routeHome(home, null);
            } else if (npc.distanceToSqr(home) < .5) {
                if (npc.clearBeforeStopping(home)) finishReturn("home");
                else { destination = home; last = npc.position(); }
            } else if (!route(home)) findReturnShelter();
        }

        private boolean returningToYard() { return homeward && leg == Leg.NONE && !sheltering && !homeYards.isEmpty(); }

        private boolean homeStand(Vec3 home, Vec3 stand) {
            return YardArrival.withinReach(home.distanceToSqr(stand), Leashable.LEASH_TOO_FAR_DIST)
                    && homeYards.stream().anyMatch(yard -> yard.contains(stand));
        }

        private boolean arriveInYard(Vec3 home) {
            var feet = npc.position();
            if (!npc.onGround() || !homeStand(home, feet)) return false;
            var stand = npc.freeFloor(feet);
            if (stand == null || Math.abs(stand.y - feet.y) > .125) return false;
            if (npc.clearBeforeStopping(home)) finishReturn("home");
            return true;
        }

        private void routeHome(Vec3 home, AABB blocker) {
            var cells = homeYards.stream().flatMap(yard -> BlockPos.betweenClosedStream(yard)
                    .filter(cell -> !missedHomeStands.contains(cell) && homeStand(home, Vec3.atBottomCenterOf(cell)))
                    .map(BlockPos::immutable)).toList();
            var stands = YardArrival.stands(cells, cell -> npc.freeFloor(Vec3.atBottomCenterOf(cell)),
                    stand -> homeStand(home, stand));
            var nav = npc.getNavigation();
            nav.stop();
            var path = stands.isEmpty() ? null : npc.yardPath(stands, blocker);
            if (path != null && path.canReach() && homePath != null && path.sameAs(homePath)) {
                missedHomeStands.add(homePath.getTarget());
                stands.remove(homePath.getTarget());
                path = stands.isEmpty() ? null : npc.yardPath(stands, blocker);
            }
            if (path != null && path.canReach() && nav.moveTo(path, moveSpeed())) {
                homePath = path;
                last = npc.position();
                stalled = 0;
                homeRouteWait = 0;
            } else if (path == null && homeRouteWait++ < HOME_ROUTE_WAIT) {
                last = npc.position();
            } else {
                GameplayLog.event(npc, "npc-care", "action=outing_home_route result=refused stands={} path={} onGround={} waited={}",
                        stands.size(), path == null ? "none" : path.canReach() ? "not_started" : "partial", npc.onGround(), homeRouteWait);
                homeRouteWait = 0;
                findReturnShelter();
            }
        }

        private boolean collectForHome() {
            if (picnicHalf == null || tried.contains(Leg.COLLECT)) return false;
            var hand = npc.getMainHandItem();
            if (!hand.isEmpty() && !PicnicFood.apple(hand)) return false;
            var half = looseHalf();
            return half != null && beginCollect(half, null);
        }

        private static final int PARK_BASE_TICKS = 2400;
        private static final int PARK_MAX_TICKS = 6000;
        private List<PlayBlockEntity> parkFacilities = List.of();

        // ==== seats and picnic ====
        private boolean beginLinger() {
            var center = BlockPos.containing(parkDestination);
            parkDestination = null;
            var level = npc.level();
            var scanned = BlockPos.betweenClosedStream(center.offset(-24, -2, -24), center.offset(24, 2, 24))
                    .filter(level::hasChunkAt).map(level::getBlockEntity)
                    .filter(PlayBlockEntity.class::isInstance).map(PlayBlockEntity.class::cast)
                    .sorted(Comparator.comparingDouble(play -> play.getBlockPos().distSqr(center)))
                    .toList();
            if (scanned.isEmpty()) return false;
            var found = scanned.getFirst();
            parkFacilities = scanned;
            seat = null;
            var seats = seats(found);
            seatCandidates = seats.size();
            for (var candidate : ParkSeats.order(seats, npc.getUUID().hashCode())) {
                if (!routeSeat(candidate)) continue;
                seat = candidate;
                parkStand(found);
                return true;
            }
            if (standAside(found)) return true;
            parkFacilities = List.of();
            return false;
        }

        /** No bench in reach: stand to the side of the facility, or in front of it. */
        private boolean standAside(PlayBlockEntity found) {
            var facing = found.facing();
            for (var side : List.of(facing.getClockWise(), facing.getCounterClockWise(), facing)) {
                var pos = found.getBlockPos().relative(side, found.kind().depth + (side == facing ? 3 : 2));
                if (!routeLeg(pos)) continue;
                parkStand(found);
                return true;
            }
            return false;
        }

        /** Benches watching the facility, nearest to it first. */
        private List<Seat> seats(PlayBlockEntity found) { return seats(found.getBlockPos(), found.getBlockPos().getCenter()); }

        /** Benches within sight of {@code core}, nearest first. */
        private List<Seat> seats(BlockPos origin, Vec3 core) {
            var level = npc.level();
            var seats = new ArrayList<Seat>();
            for (var cell : BlockPos.betweenClosed(origin.offset(-9, -1, -9), origin.offset(9, 1, 9))) {
                if (!level.hasChunkAt(cell)) continue;
                var front = WoodenBenchBlock.seatFront(level, cell);
                if (front == null || !npc.isWithinRestriction(cell)
                        || !ParkSeats.watchable(Math.hypot(cell.getX() + .5 - core.x, cell.getZ() + .5 - core.z))) continue;
                var seat = seatAt(cell.immutable(), front, core);
                if (seat != null) seats.add(seat);
            }
            seats.sort(Comparator.comparingDouble(candidate -> candidate.top().distanceToSqr(core)));
            return seats;
        }

        /**
         * The sitter's entity rests on the board top (never walked onto: it sits down from the cell in front of the board). The board must
         * be the height the sit pose is drawn for, the cell in front must be a place to stand, and the seat free of bodies with a view of
         * the facility.
         */
        private Seat seatAt(BlockPos cell, Direction front, Vec3 core) {
            var level = npc.level();
            double height = level.getBlockState(cell).getCollisionShape(level, cell).max(Direction.Axis.Y);
            if (Math.abs(height - SeatPose.BOARD) > 1e-3 || !level.getFluidState(cell).isEmpty()
                    || !GarbageBinBlock.sturdyFloor(level, cell.below())) return null;
            var top = new Vec3(cell.getX() + .5, cell.getY() + height, cell.getZ() + .5);
            double along = (core.x - top.x) * front.getStepX() + (core.z - top.z) * front.getStepZ();
            var facing = ParkSeats.facesFirstNormal(along) ? front : front.getOpposite();
            // Open ground on the watching side first; with a wall or hedge there, the other long side (the head still follows the pets).
            if (!standable(cell.relative(facing))) facing = facing.getOpposite();
            if (!standable(cell.relative(facing))) return null;
            var seat = new Seat(cell, top, facing, Vec3.atBottomCenterOf(cell.relative(facing)));
            if (!seatFree(seat)) return null;
            var sight = level.clip(new ClipContext(top.add(0, 1.2, 0), core, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc));
            return sight.getType() == HitResult.Type.MISS || level.getBlockState(sight.getBlockPos()).getBlock() instanceof PlayBlock
                    ? seat : null;
        }

        /** Room for a body on the board, and nobody (a player, a resident, a stray on or claiming the cell) already there. */
        private boolean seatFree(Seat seat) {
            var level = npc.level();
            var box = npc.getBoundingBox().move(seat.top().subtract(npc.position()));
            return level.noCollision(npc, box)
                    && level.getEntitiesOfClass(LivingEntity.class, box, other -> other != npc && other.isAlive()
                            && !other.isSpectator() && !companions.contains(other)).isEmpty()
                    && !FoundShelter.streetClaimed(level, seat.cell(), null);
        }

        /**
         * A bench cell is no path node (the board blocks the node box), so walk to the cell in front of the seat, the side the sitter will
         * face; the sit starts from there and the board is never walked onto.
         */
        private boolean routeSeat(Seat target) {
            var nav = npc.getNavigation();
            last = npc.position(); stalled = 0; destination = target.front();
            if (atFront(target)) {
                nav.stop();
                return true;
            }
            var path = nav.createPath(target.cell().relative(target.facing()), 0);
            return path != null && path.canReach() && nav.moveTo(path, moveSpeed());
        }

        /** The route to the standing cell, or the way back to the seat. */
        private boolean routeStand(Vec3 to) { return seat != null ? routeSeat(seat) : route(to); }

        private double frontGap() { return Math.hypot(npc.getX() - seat.front().x, npc.getZ() - seat.front().z); }

        /** Standing on the ground at the spot in front of the seat. */
        private boolean atFront(Seat target) {
            return npc.onGround() && Math.abs(npc.getY() - target.front().y) <= .1
                    && Math.hypot(npc.getX() - target.front().x, npc.getZ() - target.front().z) <= FRONT_REACH;
        }

        /** On the way, near the cell and the walk over, or at the stand (in front of the seat, or sitting on it). */
        private boolean atStand() {
            return atDestination() || seat != null && (npc.sitting() || npc.getNavigation().isDone() && atFront(seat));
        }

        /**
         * At the spot in front of the seat the owner turns its back to the seat and sits down (one eased settle, see {@link HumanNpc#sit});
         * a little off it, the owner shuffles back to it first. The log carries the drawn pose's real geometry against the board.
         */
        private void sitDown() {
            if (npc.seated()) return;
            if (!atFront(seat)) {
                if (frontGap() <= FRONT_CREEP) npc.getMoveControl().setWantedPosition(seat.front().x, seat.front().y, seat.front().z, .3);
                return;
            }
            var level = npc.level();
            var shape = level.getBlockState(seat.cell()).getCollisionShape(level, seat.cell());
            var axis = seat.facing().getAxis();
            // The board's front edge, measured from the seated body's centre (the cell centre).
            double edge = seat.facing().getAxisDirection() == Direction.AxisDirection.POSITIVE ? shape.max(axis) - .5 : .5 - shape.min(axis);
            double top = seat.top().y - seat.cell().getY();
            npc.sit(seat.facing(), seat.top());
            GameplayLog.event(npc, "npc-care",
                    "action=outing_sit seat={} facing={} candidates={} board_top={} hip_y={} thigh_gap={} foot_past_edge={} front_gap={}",
                    seat.cell().toShortString(), seat.facing(), seatCandidates, fmt2(top),
                    fmt2(SeatPose.hipY(top)), fmt3(SeatPose.thighGap(top)), fmt2(SeatPose.footPastEdge(edge)), fmt2(frontGap()));
        }

        /** The one place that ends a sit early: the board under the owner is gone, a walk or leg began, or the owner no longer rests here. */
        private void syncSeat() {
            if (!npc.sitting()) return;
            if (npc.onSeat() && Math.abs(npc.getY() - seat.top().y) > .05) {
                // The bench was broken or replaced, or the owner was knocked off it: never sit on what is no longer there.
                standUp("seat_lost");
                if (plazaSat) returnHome("plaza_seat");
                else seat = null;
                return;
            }
            if (!(seat != null && (parkLingering() || plazaSat) && leg == Leg.NONE && resume == null && npc.getNavigation().isDone()))
                standUp("move");
        }

        private void standUp(String reason) {
            if (!npc.sitting()) return;
            npc.standUp();
            GameplayLog.event(npc, "npc-care", "action=outing_stand reason={}", reason);
        }

        private void parkStand(PlayBlockEntity found) {
            facility = found;
            watch = destination;
            detours = 0;
            GameplayLog.event(npc, "npc-care", "action=outing_park facility={} kind={} stand={}",
                    facility.getBlockPos(), facility.kind(), GameplayLog.at(watch));
        }

        private boolean standable(BlockPos pos) {
            var level = npc.level();
            var stand = Vec3.atBottomCenterOf(pos);
            return npc.isWithinRestriction(pos) && level.hasChunkAt(pos) && dryFooting(pos)
                    && level.noCollision(npc, npc.getBoundingBox().move(stand.subtract(npc.position())));
        }

        private boolean dryFooting(BlockPos pos) {
            var level = npc.level();
            return level.getFluidState(pos).isEmpty() && GarbageBinBlock.sturdyFloor(level, pos.below());
        }

        private boolean readyForHalf(YukkuriEntity pet) {
            return pet.isAlive() && pet.onGround() && !pet.life().isSleeping() && !pet.playLife().active()
                    && pet.life().mealTicks() == 0 && pet.life().canEat() && pet.life().nutrition() <= pet.outing().picnicBand();
        }

        private boolean offerReach(YukkuriEntity pet) {
            return npc.onGround() && npc.distanceToSqr(pet) <= 6.25 && npc.hasLineOfSight(pet);
        }

        private boolean beginOffer() {
            if (!npc.holdsPicnicFood() || offered || npc.level().getGameTime() < picnicTryAt) return false;
            var pet = companions.stream().filter(this::readyForHalf).filter(this::offerReach)
                    .filter(p -> !p.blockPosition().equals(picnicRefusedAt))
                    .min(Comparator.comparingDouble(p -> p.life().nutrition())).orElse(null);
            if (pet == null) return false;
            offerHalf(pet);
            return true;
        }

        private void refuseOffer(YukkuriEntity pet, String reason) {
            GameplayLog.event(npc, "npc-care", "action=picnic_refused reason={} pet={}", reason, pet.getUUID());
            picnicTryAt = npc.level().getGameTime() + ROUTE_TICKS;
            picnicRefusedAt = pet.blockPosition();
        }

        /** Where the half goes down: in front of the pet's mouth, else round it, on ground level with its feet; a raised seat's board is no place for a pet to reach. */
        private Vec3 servingPlace(YukkuriEntity pet) {
            for (int quarter = 0; quarter < 4; quarter++) {
                var inFront = pet.position().add(0, .3, 0)
                        .add(MouthPlacement.outward(pet).yRot(quarter * Mth.HALF_PI).scale(pet.getBbWidth() / 2 + .3));
                var at = ItemContact.releaseSurface(pet, inFront);
                if (at != null && Math.abs(at.y - pet.getY()) <= .1) return at;
            }
            return null;
        }

        private void offerHalf(YukkuriEntity pet) {
            var at = servingPlace(pet);
            if (at == null) { refuseOffer(pet, "no_dry_ground"); return; }
            var hand = npc.getMainHandItem();
            var input = hand.getItem();
            var id = UUID.randomUUID();
            var kept = hand.is(Items.APPLE) ? PicnicFood.split(hand) : ItemStack.EMPTY;
            var serving = hand.is(Items.APPLE) ? kept.copy() : hand.copyWithCount(1);
            var drop = ItemContact.release(npc, PicnicFood.serving(serving, id), at.add(0, .05, 0), Vec3.ZERO);
            if (drop == null) { refuseOffer(pet, "spawn_refused"); return; }
            if (hand.is(Items.APPLE)) npc.setItemSlot(EquipmentSlot.MAINHAND, kept);
            else hand.shrink(1);
            npc.getLookControl().setLookAt(pet, 30, 30);
            npc.swing(InteractionHand.MAIN_HAND);
            if (!kept.isEmpty()) npc.startUsingItem(InteractionHand.MAIN_HAND);
            picnicHalf = id;
            halfTicks = 0;
            offered = true;
            GameplayLog.event(npc, "npc-care", "action=picnic_offer pet={} input={} kept={} placed item={} count=1 drop={} age={} serving={} at={}",
                    pet.getUUID(), input, kept, serving.getItem(), drop.getUUID(), drop.getAge(), id, GameplayLog.at(at));
        }

        private ItemEntity looseHalf() {
            return npc.level().getEntitiesOfClass(ItemEntity.class, npc.getBoundingBox().inflate(16),
                    item -> item.isAlive() && PicnicFood.matches(item.getItem(), picnicHalf)).stream()
                    .min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
        }

        private boolean mouthHoldsHalf() {
            return !npc.level().getEntitiesOfClass(YukkuriEntity.class, npc.getBoundingBox().inflate(16), pet -> pet.isAlive()
                    && (PicnicFood.matches(pet.life().mouth(), picnicHalf) || PicnicFood.matches(
                            pet.component(YukkuriComponents.MOUTH).stack(MouthOccupancy.Purpose.KINDNESS), picnicHalf))).isEmpty();
        }

        private boolean beginCollect(ItemEntity half, Vec3 then) {
            if (!half.onGround()) return false;
            tried.add(Leg.COLLECT);
            var stand = half.blockPosition();
            // Stand first: a path made from the seat starts on a node above the board and the owner would climb onto the bench.
            standUp("collect");
            if (npc.reachesPickup(half) || routeLeg(stand)) {
                beginLeg(Leg.COLLECT, then);
                return true;
            }
            GameplayLog.event(npc, "npc-care", "action=picnic_collect result=unreachable half={}", half.getUUID());
            return false;
        }

        private void halfGone() {
            GameplayLog.event(npc, "npc-care", "action=picnic_half_gone serving={}", picnicHalf);
            picnicHalf = null;
        }

        private void stowApple() {
            var crate = crate();
            if (crate == null || !npc.holdsPicnicFood()) return;
            var hand = npc.getMainHandItem();
            var item = hand.getItem();
            int count = 0;
            while (!hand.isEmpty() && crate.put(hand)) { hand.shrink(1); count++; }
            if (count > 0) {
                npc.swing(InteractionHand.MAIN_HAND);
                GameplayLog.event(npc, "npc-care", "action=picnic_stow result=crate item={} count={}", item, count);
            }
            if (hand.isEmpty()) npc.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }

        private void clearLeg() { leg = Leg.NONE; legThen = null; }

        // ==== the walk ====
        private void afterLeg() {
            var then = legThen;
            clearLeg();
            detours = 0;
            resume = null;
            if (homeward) continueHome();
            else if (!(parkDestination != null ? routePark(then) : routeStand(then))) blockedOutingLeg();
        }

        private boolean legStep() {
            if (resume != null) return false;
            switch (leg) {
                case NONE -> { return false; }
                case GATE -> throw new IllegalStateException("Gate handled before picnic tasks");
                case TAKE -> { if (!atCrate()) return false; takeApple(); }
                case COLLECT -> {
                    var half = looseHalf();
                    if (half == null) {
                        if (!mouthHoldsHalf()) halfGone();
                    } else {
                        if (half.hasPickUpDelay() && npc.reachesPickup(half) && ++stalled < ROUTE_TICKS) {
                            npc.getNavigation().stop();
                            return true;
                        }
                        if (!npc.pickUpFood(half)) return false;
                        npc.swing(InteractionHand.MAIN_HAND);
                        GameplayLog.event(npc, "npc-care", "action=picnic_collect result=picked pickup item={} count=1 source={} serving={}",
                                half.getItem(), half.getUUID(), picnicHalf);
                        picnicHalf = null;
                    }
                }
                case STOW -> { if (!atCrate()) return false; stowApple(); }
            }
            afterLeg();
            return true;
        }

        private void legBlocked() {
            switch (leg) {
                case COLLECT -> GameplayLog.event(npc, "npc-care", "action=picnic_collect result=unreachable serving={}", picnicHalf);
                case TAKE, STOW -> GameplayLog.event(npc, "npc-care", "action=picnic_{} result=unreachable crate={}",
                        leg == Leg.TAKE ? "take" : "stow", npc.yardCrate());
                case NONE, GATE -> throw new IllegalStateException("No picnic leg");
            }
            afterLeg();
        }

        private void linger() {
            npc.getNavigation().stop();
            stalled = detours = 0;
            if (!npc.isUsingItem()) npc.getLookControl().setLookAt(watched());
            if (seat != null && leg == Leg.NONE && resume == null) sitDown();
            if (picnicHalf != null) {
                var half = looseHalf();
                if (half == null) {
                    if (!mouthHoldsHalf()) halfGone();
                } else if (!tried.contains(Leg.COLLECT) && !npc.isUsingItem() && ++halfTicks >= 300) {
                    if (beginCollect(half, watch)) return;
                }
            } else if (beginOffer()) return;
            boolean playing = false, anyoneWants = false, waitingForRest = false, done = true;
            for (var pet : companions) {
                boolean atPlay = pet.playLife().active() || pet.playLife().waiting();
                boolean petDone = pet.outing().doneAtPark();
                playing |= atPlay;
                anyoneWants |= atPlay || !petDone && PlayWant.wants(pet);
                waitingForRest |= pet.outing().tired() && !pet.life().isSleeping() && !atPlay;
                done &= petDone;
            }
            tiredTicks = waitingForRest ? tiredTicks + 1 : 0;
            long lingerTicks = npc.level().getGameTime() - parkOpened;
            boolean waitingToShare = npc.holdsPicnicFood() && !offered
                    && companions.stream().anyMatch(pet -> pet.life().nutrition() <= pet.outing().picnicBand());
            if (done && !waitingToShare && !npc.isUsingItem() && (picnicHalf == null || tried.contains(Leg.COLLECT))) returnHome("park_done");
            else if (tiredTicks > 300) returnHome("tired");
            else if (lingerTicks >= PARK_MAX_TICKS || lingerTicks >= PARK_BASE_TICKS && !anyoneWants && !playing) returnHome("park_time");
        }

        /** The owner watches the pet at play, else the nearest pet, else the facility. */
        private Vec3 watched() {
            var pet = companions.stream().filter(Entity::isAlive)
                    .min(Comparator.comparingInt((YukkuriEntity p) -> p.playLife().active() ? 0 : 1)
                            .thenComparingDouble(npc::distanceToSqr)).orElse(null);
            return pet != null ? pet.getEyePosition() : facility != null ? facility.getBlockPos().getCenter() : plaza.paving().getCenter();
        }

        private void clearPark() {
            // Back on the ground at the stand first: the log's gap and every route that follows start from there.
            standUp("leave");
            if (parkLingering()) GameplayLog.event(npc, "npc-care", "action=outing_park_leave stand={} gap={}",
                    GameplayLog.at(watch), npc.distanceToSqr(watch));
            parkDestination = null;
            facility = null;
            parkFacilities = List.of();
            watch = null;
            parkOpened = 0;
            seat = null;
            tiredTicks = 0;
            offered = false;
            picnicTryAt = 0;
            picnicRefusedAt = null;
        }

        private void finishReturn(String result) {
            turnaroundWaiting = false;
            gatherHomeWait = false;
            endPaceLeg();
            GameplayLog.event(npc, "npc-care", "action=outing_{}", result);
            if (npc.holdsPicnicFood()) {
                npc.startUsingItem(InteractionHand.MAIN_HAND);
                GameplayLog.event(npc, "npc-care", "action=picnic_stow result=eating item={}", npc.getMainHandItem().getItem());
            }
            picnicHalf = null;
            tried.clear();
            homeward = false;
            detachLeads(result);
            companions = List.of();
            finished = true;
        }

        private void findReturnShelter() {
            if (npc.onGround() && !npc.isInWaterOrBubble() && !npc.level().canSeeSky(npc.blockPosition())) finishReturn("shelter");
            else if (shelter()) sheltering = true;
            else finishReturn("return_blocked");
        }

        private boolean shelter() {
            int probes = 0;
            for (var pos : BlockPos.withinManhattan(npc.blockPosition(), 5, 1, 5)) {
                if (!npc.isWithinRestriction(pos) || !npc.level().hasChunkAt(pos) || npc.level().canSeeSky(pos)
                        || !npc.level().getFluidState(pos).isEmpty()
                        || !GarbageBinBlock.sturdyFloor(npc.level(), pos.below())) continue;
                var stand = Vec3.atBottomCenterOf(pos);
                if (!npc.level().noCollision(npc, npc.getBoundingBox().move(stand.subtract(npc.position())))) continue;
                if (route(stand)) return true;
                if (++probes == 8) break;
            }
            return false;
        }

        @Override public boolean canContinueToUse() {
            return !finished && !npc.isTrading() && !npc.leadingWalk() && (outing() || npc.streetActive());
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void tick() {
            step();
            syncSeat();
        }

        private void step() {
            // Vanilla still ticks running goals before its next continuation check.
            if (finished) return;
            if (counter != null) { counterStep(); return; }
            if (leg == Leg.GATE) {
                if (!npc.level().isDay() || npc.level().isRaining() || npc.avoidingStreet()
                        || !atDestination() && (npc.getNavigation().isDone() || ++stalled >= ROUTE_TICKS)) {
                    GameplayLog.event(npc, "npc-care", "action=outing_gate result=cancelled at={}", GameplayLog.at(destination));
                    companions = List.of();
                    finished = true;
                } else if (atDestination()) {
                    clearLeg();
                    for (var pet : companions) pet.outing().leave(npc, npc.yardBowl());
                    nextPet(0);
                }
                return;
            }
            if (called != null) {
                if (!homeward && (!npc.level().isDay() || npc.level().isRaining() || npc.avoidingStreet())) {
                    companions.removeIf(pet -> pet.getLeashHolder() != npc);
                    returnHome("conditions");
                    return;
                }
                gatherPet();
                return;
            }
            if (gatherHomeWait) {
                nextPet(companions.size());
                return;
            }
            if (homeward && doorStep()) return;
            if (homeward && !companions.isEmpty() && !sheltering && leg == Leg.NONE) {
                if (returningToYard() && arriveInYard(Vec3.atBottomCenterOf(npc.home()))) return;
                if (followPace()) { separateLaggingOnReturn(); return; }
                if (paceMode == OutingPace.Mode.WAIT) return;
            }
            if (!homeward && !companions.isEmpty()) {
                if (!npc.level().isDay()) { returnHome("night"); return; }
                if (npc.level().isRaining()) { returnHome("rain"); return; }
                if (npc.avoidingStreet()) { returnHome("danger"); return; }
                YukkuriEntity lagging = null;
                double lag = 0;
                // Give physiology a half-second sample interval. Death, unload and custody end the escort at once.
                boolean checkNeeds = npc.tickCount % 10 == 0;
                for (int i = 0; i < companions.size(); i++) {
                    var pet = companions.get(i);
                    if (!pet.isAlive() || !pet.outing().escorted()
                            || checkNeeds && !(plazaSat ? pet.outing().restsAtPlaza()
                                    : facility == null ? pet.outing().fit() : pet.outing().sound())
                            || checkNeeds && plaza != null && !plazaSat && !pet.outing().readyForPlaza()) {
                        returnHome("companion");
                        return;
                    }
                    if (parkLingering() || plazaRest) continue;
                    double behind = npc.distanceTo(pet) - OutingPace.followComfort(pet.outing().outerDistance(), pet.getLeashHolder() == npc);
                    if (behind > lag) {
                        lagging = pet;
                        lag = behind;
                    }
                }
                if (doorStep()) return;
                if (plaza != null && checkNeeds && !plaza.present((ServerLevel) npc.level())) {
                    returnHome("plaza_gone");
                    return;
                }
                if (plazaRest) { restAtPlaza(); return; }
                if (plazaUntil != 0) {
                    if (!atDestination() || lagging != null) returnHome("plaza_separated");
                    else if (npc.level().getGameTime() >= plazaUntil) returnHome("plaza_done");
                    return;
                }
                if (facility != null) {
                    if (facility.isRemoved()) { returnHome("park_done"); return; }
                    if (seat != null && !parkLingering() && npc.tickCount % 10 == 0 && !seatFree(seat)) {
                        GameplayLog.event(npc, "npc-care", "action=outing_sit result=taken seat={}", seat.cell().toShortString());
                        seat = null;
                        npc.getNavigation().stop();
                        if (!standAside(facility)) { returnHome("blocked"); return; }
                    }
                    if (seat != null && leg == Leg.NONE && resume == null && !atStand()
                            && npc.getNavigation().isDone() && frontGap() <= FRONT_CREEP) {
                        if (++stalled >= ROUTE_TICKS) {
                            GameplayLog.event(npc, "npc-care", "action=outing_sit result=no_step seat={}", seat.cell().toShortString());
                            seat = null;
                            if (!standAside(facility)) returnHome("blocked");
                            return;
                        }
                        npc.getMoveControl().setWantedPosition(seat.front().x, seat.front().y, seat.front().z, .45);
                        return;
                    }
                    if (leg == Leg.NONE && resume == null) {
                        if (atStand()) {
                            if (!parkLingering()) {
                                endPaceLeg();
                                endGlance();
                                parkOpened = npc.level().getGameTime();
                                detachLeads("park");
                                GameplayLog.event(npc, "npc-care", "action=outing_park_wait stand={}", GameplayLog.at(watch));
                            }
                            linger();
                            return;
                        }
                        if (!npc.finishingDoorway() && parkLingering() && npc.getNavigation().isDone() && stalled == 0) {
                            GameplayLog.event(npc, "npc-care", "action=outing_park_recover stand={}", GameplayLog.at(watch));
                            if (!routeStand(watch)) { returnHome("blocked"); return; }
                            stalled = 1;
                        }
                    }
                }
                if (gatherHomeWait) {
                    var furthest = companions.stream().filter(p -> p.isAlive() && p.getLeashHolder() == npc)
                            .max(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
                    npc.getNavigation().stop();
                    tickGlance(furthest, true);
                    boolean ready = companions.stream().filter(p -> p.isAlive() && p.getLeashHolder() == npc)
                            .allMatch(p -> npc.distanceToSqr(p) <= 12.25 && npc.hasLineOfSight(p));
                    if (ready || ++stalled >= ROUTE_TICKS) {
                        gatherHomeWait = false;
                        stalled = 0;
                        continueHome();
                    }
                    return;
                }
                if (turnaroundWaiting) {
                    tickGlance(lagging, true);
                    if (lagging == null || ++stalled >= ROUTE_TICKS) {
                        turnaroundWaiting = false;
                        returnHome("destination");
                    }
                    return;
                }
                if (!parkLingering()) {
                    if (followPace()) { returnHome("lagging"); return; }
                    if (paceMode == OutingPace.Mode.WAIT) return;
                }
            }
            if (homeward && leg == Leg.NONE && !sheltering && collectForHome()) return;
            if (legStep()) return;
            if (returningToYard()) {
                var home = Vec3.atBottomCenterOf(npc.home());
                if (arriveInYard(home) || npc.finishingDoorway()) return;
                if (npc.position().distanceToSqr(last) > .25) {
                    last = npc.position();
                    missedHomeStands.clear();
                    stalled = 0;
                }
                var nav = npc.getNavigation();
                if (!nav.isDone() && ++stalled < ROUTE_TICKS) return;
                var blocker = homePath == null ? null : yardBlocker(homePath);
                if (homePath != null && blocker == null) missedHomeStands.add(homePath.getTarget());
                routeHome(home, blocker);
                return;
            }
            if (atDestination()) {
                if (resume != null) {
                    var next = resume;
                    resume = null;
                    if (route(next)) return;
                    if (leg != Leg.NONE) { legBlocked(); return; }
                    // A side stand that did not open the way keeps the outing: the detour allowance tries again from here.
                    return;
                } else if (leg != Leg.NONE) {
                    legBlocked();
                } else if (!homeward && !companions.isEmpty()) {
                    if (plaza != null) pauseAtPlaza();
                    else if (parkDestination == null) {
                        endPaceLeg();
                        if (companions.stream().anyMatch(pet -> npc.distanceTo(pet) > OutingPace.followComfort(pet.outing().outerDistance(), pet.getLeashHolder() == npc))) {
                            turnaroundWaiting = true;
                            stalled = 0;
                            pace = 0;
                            paceMode = OutingPace.Mode.WAIT;
                            npc.getNavigation().stop();
                            var sample = OutingPace.evaluate(ownerBasePace(), paceCompanions(), true);
                            GameplayLog.event(npc, "npc-care",
                                    "action=outing_pace mode=wait cause=turnaround_wait req=0.00 target=0.00 cruise={} floor={} gap={} slowest={} speed=0.00",
                                    fmt2(sample.cruise()), fmt2(sample.floor()), fmt2(sample.maxLeashedGap()),
                                    fmt2(sample.slowestWalk() * 20));
                            return;
                        }
                        returnHome("destination");
                    }
                    else if (BlockPos.containing(destination).equals(BlockPos.containing(parkDestination))) {
                        if (!beginLinger()) returnHome("destination");
                    } else if (!routePark(parkDestination)) blockedOutingLeg();
                } else if (homeward) {
                    finishReturn(sheltering ? "shelter" : "home");
                } else {
                    finished = true;
                }
                return;
            }
            if (npc.finishingDoorway()) return;
            if (npc.position().distanceToSqr(last) > .25) { last = npc.position(); stalled = 0; }
            if (!npc.getNavigation().isDone() && ++stalled < ROUTE_TICKS) {
                if (resume != null) return;
                var toward = destination.subtract(npc.position()).multiply(1, 0, 1).normalize();
                AABB ahead = npc.getBoundingBox().move(toward.scale(.65)).deflate(.04);
                if (npc.level().getEntitiesOfClass(YukkuriEntity.class, ahead, obstacle).isEmpty()
                        && npc.level().getEntitiesOfClass(Player.class, ahead, player -> !player.isSpectator()).isEmpty()) return;
            }
            if (++detours <= 3 && !npc.level().isRaining()) {
                if (otherPlazaStand()) return;
                Vec3 side = destination.subtract(npc.position()).multiply(1, 0, 1).normalize().yRot((float) (Math.PI / 2));
                var next = destination;
                if (trySide(side) || trySide(side.scale(-1))) {
                    if (outing()) resume = next;
                    return;
                }
            }
            if (leg != Leg.NONE) legBlocked();
            else if (outing()) blockedOutingLeg();
            else if (detours <= 2) route(Vec3.atBottomCenterOf(npc.home()));
            else finished = true;
        }

        private boolean nearDestination() { return npc.distanceToSqr(destination) < .5; }
        private boolean atDestination() { return nearDestination() && (leg == Leg.GATE || npc.clearBeforeStopping(destination)); }

        // ==== pets and pace ====
        private AABB yardBlocker(Path path) {
            var node = path.getNodePos(Math.min(path.getNextNodeIndex(), path.getNodeCount() - 1));
            var toward = Vec3.atBottomCenterOf(node).subtract(npc.position()).multiply(1, 0, 1).normalize();
            var ahead = npc.getBoundingBox().expandTowards(toward.scale(.65));
            return npc.level().getEntitiesOfClass(LivingEntity.class, ahead,
                    other -> other != npc && other.isAlive() && !other.isSpectator()).stream()
                    .min(Comparator.comparingDouble(npc::distanceToSqr)).map(Entity::getBoundingBox).orElse(null);
        }

        private boolean doorStep() {
            if (doorWait == null) {
                var crossing = npc.crossedDoorway();
                if (crossing == null || companions.stream().noneMatch(pet -> trailing(crossing, pet))
                        || !npc.doorWaitingStand(crossing)) return false;
                doorWait = crossing;
                doorUntil = npc.tickCount + ROUTE_TICKS;
                GameplayLog.event(npc, "npc-care", "action=outing_door_wait door={} stand={}",
                        crossing.door().toShortString(), GameplayLog.at(crossing.stand(true)));
            }
            return switch (DoorPassage.escort(companions.stream().anyMatch(pet -> trailing(doorWait, pet)), npc.tickCount, doorUntil)) {
                case WAIT -> true;
                case CLEARED -> {
                    doorWait = null;
                    stalled = lagTicks = 0;
                    yield false;
                }
                case LAGGING -> {
                    doorWait = null;
                    if (homeward) finishReturn("return_lagging");
                    else returnHome("lagging");
                    yield true;
                }
            };
        }

        private void nextPet(int first) {
            npc.getNavigation().stop();
            called = companions.stream().skip(first).filter(pet -> pet.getLeashHolder() != npc).findFirst().orElse(null);
            if (called != null) {
                callUntil = npc.tickCount + ROUTE_TICKS;
                fetchAt = null;
                callPet();
                GameplayLog.event(npc, "npc-care", "action=outing_call phase={} pet={} gap={} wait={}",
                        homeward ? "return" : "depart", called.getUUID(), npc.distanceTo(called), ROUTE_TICKS);
                return;
            }
            // A lead can snap while the owner fetches the other pet. Each pet gets one call per assembly.
            for (var pets = companions.iterator(); pets.hasNext();) {
                var pet = pets.next();
                if (pet.getLeashHolder() == npc) continue;
                GameplayLog.event(npc, "npc-care", "action=outing_lead phase={} result=separated pet={} reason=lead_lost",
                        homeward ? "return" : "depart", pet.getUUID());
                pets.remove();
            }
            if (homeward) {
                boolean slack = companions.stream().filter(p -> p.isAlive() && p.getLeashHolder() == npc)
                        .allMatch(p -> npc.distanceToSqr(p) <= 9.0 && npc.hasLineOfSight(p));
                if (!slack) {
                    gatherHomeWait = true;
                    stalled = 0;
                    lagTicks = 0;
                    npc.getNavigation().stop();
                    return;
                }
                gatherHomeWait = false;
                continueHome();
            } else if (companions.isEmpty()) {
                finished = true;
            } else {
                depart();
            }
        }

        private void callPet() {
            npc.getLookControl().setLookAt(called, 30, 30);
            npc.swing(InteractionHand.MAIN_HAND);
            npc.level().playSound(null, npc.blockPosition(), SoundEvents.VILLAGER_AMBIENT, SoundSource.NEUTRAL, .85f, 1.2f);
        }

        private void gatherPet() {
            var pet = called;
            String phase = homeward ? "return" : "depart";
            double gap = npc.distanceToSqr(pet);
            boolean present = pet.isAlive() && !pet.isRemoved() && escorts(pet);
            String blocked = !present ? "unavailable" : !pet.canBeLeashed() ? "not_leashable" : pet.isLeashed() ? "leashed_elsewhere"
                    : pet.isPassenger() ? "riding" : pet.pet().busy() ? "busy" : !homeward && !pet.outing().fit() ? "unfit"
                    : gap > 6.25 ? "far" : !npc.hasLineOfSight(pet) ? "no_sight" : null;
            if (blocked == null) {
                pet.setLeashedTo(npc, true);
                npc.swing(InteractionHand.MAIN_HAND);
                GameplayLog.event(npc, "npc-care", "action=outing_lead phase={} result=attach pet={} gap={}",
                        phase, pet.getUUID(), Math.sqrt(gap));
                nextPet(companions.indexOf(pet) + 1);
            } else if (!present || npc.tickCount >= callUntil) {
                callPet();
                GameplayLog.event(npc, "npc-care", "action=outing_lead phase={} result={} pet={} reason={} gap={}",
                        phase, homeward ? "separated" : "left_home", pet.getUUID(), blocked, Math.sqrt(gap));
                int index = companions.indexOf(pet);
                companions.remove(index);
                nextPet(index);
            } else if (homeward && (gap > CALL_RANGE * CALL_RANGE || npc.tickCount >= callUntil - ROUTE_TICKS / 2)
                    && !pet.blockPosition().equals(fetchAt)) {
                fetchAt = pet.blockPosition();
                var path = npc.getNavigation().createPath(fetchAt, 1);
                boolean walking = path != null && npc.getNavigation().moveTo(path, .85);
                GameplayLog.event(npc, "npc-care", "action=outing_fetch pet={} at={} walking={}", pet.getUUID(), fetchAt, walking);
            }
        }

        private void detachLeads(String phase) {
            for (var pet : companions) {
                if (pet.getLeashHolder() != npc) continue;
                pet.dropLeash(true, false);
                GameplayLog.event(npc, "npc-care", "action=outing_lead phase={} result=detach pet={}", phase, pet.getUUID());
            }
        }

        private double ownerBasePace() {
            double unit = ((npc.getUUID().getLeastSignificantBits() & 0xFFFFL) / 32767.5) - 1.0;
            return OutingPace.baseRequest(npc.attitude().ordinal(), unit);
        }

        private List<OutingPace.Companion> paceCompanions() {
            var list = new ArrayList<OutingPace.Companion>(companions.size());
            for (var pet : companions) {
                if (!pet.isAlive()) continue;
                list.add(new OutingPace.Companion(npc.distanceTo(pet), pet.outing().outerDistance(),
                        BodyAbility.of(pet).walkSpeed(), pet.getLeashHolder() == npc));
            }
            return list;
        }

        private double initialPace() {
            return OutingPace.evaluate(ownerBasePace(), paceCompanions(), false).cruise();
        }

        private double moveSpeed() { return outing() ? (pace > 0 ? pace : initialPace()) : .65; }

        private void beginPaceLeg(String phase) {
            endPaceLeg();
            legPhase = phase;
            legTicks = legSlowTicks = legWaitTicks = 0;
            legDist = legReqSum = legMaxGap = 0;
            legSlowestMin = Double.POSITIVE_INFINITY;
            paceLastPos = npc.position();
            var sample = OutingPace.evaluate(ownerBasePace(), paceCompanions(), false);
            pace = sample.mode() == OutingPace.Mode.WAIT ? 0 : sample.target();
            paceMode = sample.mode();
            legLastCap = sample.cause();
            if (sample.mode() != OutingPace.Mode.WAIT) npc.getNavigation().setSpeedModifier(pace);
            logPaceChange(phase + "_" + sample.cause(), sample, 0);
        }

        private void endPaceLeg() {
            if (legPhase == null) return;
            if (legTicks == 0) {
                legPhase = null;
                paceMode = OutingPace.Mode.CRUISE;
                return;
            }
            double meanSpeed = legDist / (legTicks / 20.0);
            double meanReq = legReqSum / legTicks;
            double slowestBps = Double.isFinite(legSlowestMin) ? legSlowestMin * 20 : OutingPace.REF_WALK * 20;
            String cap = legWaitTicks > legTicks / 3 ? "taut_wait" : legSlowTicks > legTicks / 3 ? "lag" : legLastCap;
            GameplayLog.event(npc, "npc-care",
                    "action=outing_leg_pace phase={} ticks={} dist={} speed={} mean_req={} slowest={} max_gap={} slow_ticks={} wait_ticks={} cap={}",
                    legPhase, legTicks, fmt2(legDist), fmt2(meanSpeed), fmt2(meanReq), fmt2(slowestBps), fmt2(legMaxGap),
                    legSlowTicks, legWaitTicks, cap);
            legPhase = null;
            paceMode = OutingPace.Mode.CRUISE;
        }

        private void logPaceChange(String cause, OutingPace.Sample sample, double speed) {
            GameplayLog.event(npc, "npc-care",
                    "action=outing_pace mode={} cause={} req={} target={} cruise={} floor={} gap={} slowest={} speed={}",
                    sample.mode().name().toLowerCase(Locale.ROOT), cause, fmt2(pace), fmt2(sample.target()),
                    fmt2(sample.cruise()), fmt2(sample.floor()), fmt2(sample.maxLeashedGap()),
                    fmt2(sample.slowestWalk() * 20), fmt2(speed));
        }

        private static String fmt2(double value) { return String.format(Locale.ROOT, "%.2f", value); }
        private static String fmt3(double value) { return String.format(Locale.ROOT, "%.3f", value); }

        private boolean followPace() {
            var list = new ArrayList<OutingPace.Companion>(companions.size());
            var alive = new ArrayList<YukkuriEntity>(companions.size());
            for (var pet : companions) {
                if (!pet.isAlive()) continue;
                alive.add(pet);
                list.add(new OutingPace.Companion(npc.distanceTo(pet), pet.outing().outerDistance(),
                        BodyAbility.of(pet).walkSpeed(), pet.getLeashHolder() == npc));
            }
            var sample = OutingPace.evaluate(ownerBasePace(), list, paceMode == OutingPace.Mode.WAIT);
            pace = OutingPace.step(pace, sample);
            if (sample.mode() != OutingPace.Mode.WAIT) npc.getNavigation().setSpeedModifier(pace);
            if (sample.mode() == OutingPace.Mode.WAIT) lagTicks++;
            else lagTicks = 0;

            double stepSpeed = 0;
            if (legPhase != null) {
                var nowPos = npc.position();
                if (paceLastPos != null) {
                    double step = Math.hypot(nowPos.x - paceLastPos.x, nowPos.z - paceLastPos.z);
                    if (step <= 1.0) { legDist += step; stepSpeed = step * 20; }
                }
                paceLastPos = nowPos;
                legTicks++;
                legReqSum += pace;
                if (sample.slowestWalk() < legSlowestMin) legSlowestMin = sample.slowestWalk();
                if (sample.maxLeashedGap() > legMaxGap) legMaxGap = sample.maxLeashedGap();
                if (sample.mode() == OutingPace.Mode.SLOW) legSlowTicks++;
                else if (sample.mode() == OutingPace.Mode.WAIT) legWaitTicks++;
                else legLastCap = sample.cause();
            }
            if (sample.mode() != paceMode) {
                paceMode = sample.mode();
                logPaceChange(sample.cause(), sample, stepSpeed);
            }

            YukkuriEntity lagging = sample.laggingIndex() >= 0 && sample.laggingIndex() < alive.size()
                    ? alive.get(sample.laggingIndex()) : null;
            tickGlance(lagging, sample.mode() == OutingPace.Mode.WAIT);
            return lagTicks >= ROUTE_TICKS;
        }

        private void tickGlance(YukkuriEntity lagging, boolean waiting) {
            if (glance != null && npc.tickCount >= glanceAt + 24) endGlance();
            if (glance == null && lagging != null && npc.tickCount >= glanceAt) {
                glance = lagging;
                glanceAt = npc.tickCount;
                GameplayLog.event(npc, "npc-care", "action=outing_glance result=start pet={}", glance.getUUID());
            }
            if (glance != null) npc.getLookControl().setLookAt(glance, 12, 12);
            else if (waiting && lagging != null) npc.getLookControl().setLookAt(lagging, 12, 12);
        }

        /** On the way home, release only the pet(s) stuck past the wait band and keep walking home instead of stopping mid-street. */
        private void separateLaggingOnReturn() {
            var separated = new ArrayList<YukkuriEntity>();
            for (var pet : companions) {
                boolean onLead = pet.getLeashHolder() == npc;
                double comfort = OutingPace.followComfort(pet.outing().outerDistance(), onLead);
                double release = Math.max(comfort, OutingPace.waitDistance(comfort, onLead) - OutingPace.WAIT_RELEASE_MARGIN);
                if (!pet.isAlive() || npc.distanceTo(pet) > release) separated.add(pet);
            }
            if (separated.isEmpty()) separated.addAll(companions);
            for (var pet : separated) {
                if (pet.getLeashHolder() == npc) pet.dropLeash(true, false);
                GameplayLog.event(npc, "npc-care", "action=outing_lead phase=return result=separated pet={} reason=lagging", pet.getUUID());
                companions.remove(pet);
            }
            lagTicks = 0;
            paceMode = OutingPace.Mode.CRUISE;
            pace = companions.isEmpty() ? .65 : initialPace();
            npc.getNavigation().setSpeedModifier(pace);
        }

        private void endGlance() {
            if (glance == null) return;
            GameplayLog.event(npc, "npc-care", "action=outing_glance result=end pet={} held={}",
                    glance.getUUID(), npc.tickCount - glanceAt);
            glance = null;
            glanceAt = npc.tickCount + 24;
        }

        private void blockedOutingLeg() {
            if (!homeward) returnHome("blocked");
            else if (!sheltering) findReturnShelter();
            else finishReturn("return_blocked");
        }

        private boolean trySide(Vec3 side) {
            var stand = BlockPos.containing(npc.position().add(side.scale(1.5)));
            if (!npc.isWithinRestriction(stand) || !GarbageBinBlock.sturdyFloor(npc.level(), stand.below())) return false;
            return route(Vec3.atBottomCenterOf(stand));
        }

        private boolean route(Vec3 to) {
            return route(to, npc.getNavigation().createPath(BlockPos.containing(to), 0));
        }

        private boolean route(Vec3 to, Path path) {
            var nav = npc.getNavigation();
            last = npc.position(); stalled = 0; destination = to;
            if (path == null || !path.canReach() || strollSite != null && !strollSite.allowsWalk(npc, path)
                    || !nav.moveTo(path, moveSpeed())) {
                nav.stop();
                return false;
            }
            return true;
        }

        private boolean routePark(Vec3 to) {
            var nav = npc.getNavigation();
            var path = nav.createPath(BlockPos.containing(to), 0);
            if (path != null) {
                var end = Vec3.atBottomCenterOf(path.getEndNode().asBlockPos());
                // A partial path may spend another search budget only after walking closer by at least a block.
                if ((path.canReach() || end.distanceTo(to) + 1 <= npc.position().distanceTo(to))
                        && nav.moveTo(path, moveSpeed())) {
                    last = npc.position();
                    stalled = 0;
                    destination = path.canReach() ? to : end;
                    if (!path.canReach()) GameplayLog.event(npc, "npc-care", "action=park_route result=partial target={} via={}",
                            GameplayLog.at(to), GameplayLog.at(end));
                    return true;
                }
            }
            GameplayLog.event(npc, "npc-care", "action=park_route result=refused reason=unreachable target={} path={}", GameplayLog.at(to),
                    path == null ? "none" : "ends_at=" + GameplayLog.at(Vec3.atBottomCenterOf(path.getEndNode().asBlockPos())));
            return false;
        }

        private boolean routeLeg(BlockPos stand) {
            if (!standable(stand)) return false;
            var nav = npc.getNavigation();
            var path = nav.createPath(stand, 0);
            if (path == null || !path.canReach() || !nav.moveTo(path, moveSpeed())) return false;
            last = npc.position(); stalled = 0; destination = Vec3.atBottomCenterOf(stand);
            return true;
        }

        @Override public void stop() {
            turnaroundWaiting = false;
            gatherHomeWait = false;
            endPaceLeg();
            paceMode = OutingPace.Mode.CRUISE;
            endGlance();
            counter = null;
            counterArrived = false;
            counterBusyUntil = 0;
            doorWait = null;
            standUp("interrupt");
            clearPlaza();
            clearPark();
            if (leg == Leg.GATE) companions = List.of();
            clearLeg();
            called = null;
            if (!finished && npc.isUsingItem() && npc.holdsPicnicFood()) npc.stopUsingItem();
            if (!companions.isEmpty()) {
                if (!homeward) GameplayLog.event(npc, "npc-care", "action=outing_turn reason=interrupted");
                // Leashed pets are not dragged through a panic sprint.
                if (npc.getLastDamageSource() != null || npc.isOnFire()) detachLeads("panic");
                homeward = true;
            }
            npc.getNavigation().stop();
            restBeforeNextStroll();
            destination = null;
            strollSite = null;
        }
    }
}
