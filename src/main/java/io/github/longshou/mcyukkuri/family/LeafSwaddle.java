package io.github.longshou.mcyukkuri.family;
import io.github.longshou.mcyukkuri.social.Temperament.Gate;
import io.github.longshou.mcyukkuri.body.DetachedItems;
import io.github.longshou.mcyukkuri.cognition.Ability;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.SceneHold;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.life.ToiletContact;
import io.github.longshou.mcyukkuri.life.WrapStrain;
import io.github.longshou.mcyukkuri.settlement.PlantBedding;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality.Trait;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import io.github.longshou.mcyukkuri.intent.Desire;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;

/**
 * The leaf swaddle and the swaddled child's bowel care (docs/FEATURES.md, 树叶襁褓与幼体排便照护; project design).
 *
 * <p>One component plays both roles. On the child it owns the wrap: whether it is worn and closed, the real leaves inside and
 * the stool loads it holds. On a parent it owns the folded state and current care task, with harvested leaves held in the
 * mouth. Effects go through the existing accounts only (YukkuriLife hygiene and bladder, MindLife unease,
 * five-axis friendliness experience); nothing here keeps a second ledger. A closed wrap stops the child's own toileting, so
 * only a parent who really comes, opens it, helps, cleans and wraps again empties the urge; without that care the stool
 * goes into the wrap and the wrap turns from a comfort into a burden. Care happens on the ground only: a wrapped child
 * riding in a hat keeps soiling the wrap until it is ashore again.</p>
 */
public final class LeafSwaddle implements CareGoal.Work {
    /** Leaf blocks harvested for one wrap: the swaddle is a single leaf worn like a diaper (user ruling, docs/FEATURES.md). */
    public static final int LEAVES_PER_WRAP = 1;
    /** A new wrap goes on a young under the first bowel load; at the second a young not yet stuck soils the wrap. */
    public static final int CARE_URGE = 40, SOIL_URGE = 90;
    /** Stool loads a wrap holds; a further load overflows onto the ground. */
    public static final int MAX_SOIL = 3;
    /** Effect period of a worn wrap, ticks: a clean wrap restores 1 hygiene and eases 1 unease; each soiled load costs as much. */
    static final int EFFECT_TICKS = 600;
    /** Hygiene the parent's cleaning restores. */
    static final int CLEAN_HYGIENE = 25;
    /** An opened wrap that nobody closes again within this time falls off. */
    static final int OPEN_LIMIT = 1200;
    /** Leaves a parent still carries this long without any wrap task and without a dependent child in range are put down. */
    static final int CARRY_LIMIT = 2400;
    static final int FOLD_TICKS = 60;
    private static final int SEARCH_RADIUS = 12, LEAF_RADIUS = 16, REFUSAL_TICKS = 1200, PHASE_LIMIT = 300, GATHER_LIMIT = 900, SOIL_RETRY = 100;
    /** A young unwrapped where it is warm is left bare this long before this parent thinks of wrapping it again. */
    private static final int AIRED_TICKS = 6000;

    private enum Task { NONE, GATHER, FOLD, WRAP, UNWRAP, ASSIST, ESCORT, CLEAN, REWRAP }

    private final YukkuriEntity entity;
    private final PlantBedding plants;
    // child side: the wrap on this body
    private boolean worn, open;
    private double soil;
    // How stale the stool in the wrap has grown, in ticks shifted by constitution: the leaf's colour and its smell, nothing more.
    private int neglect;
    private static final int NEGLECT_BAND = 30000, RECOVERY_RATE = 12;
    private int wearClock, openClock;
    private Vec3 openAt;
    private long soilRetryAt;
    private final List<ItemStack> material = new ArrayList<>();
    private UUID wrapper;
    // parent side: real harvested leaves, the folded wrap and the current task
    private boolean folded;
    private Task task = Task.NONE;
    private UUID target;
    private static final int POLL_TICKS = 40;
    private final CareScan scan = new CareScan();
    private final GoTo.Travel escortWalk = new GoTo.Travel();
    private int contactTicks, taskTicks, carryIdle;
    private long gatherRetryAt;
    private boolean barrenDeclined;
    private BlockPos refusedCarryDrop;
    private final Map<UUID, Long> refusedUntil = new HashMap<>();

    public LeafSwaddle(YukkuriEntity entity) { this.entity = entity; this.plants = new PlantBedding(entity); }

    // ---- child side -----------------------------------------------------------------------------------------------
    public boolean worn() { return worn; }
    public boolean open() { return worn && open; }
    public double soil() { return soil; }
    private double neglectAge() { return neglect / entity.life().constitution(); }
    public int neglectStage() { return wrapped() && soil > 0 ? Math.min(4, 1 + (int)(neglectAge() / NEGLECT_BAND)) : 0; }
    /** The leaf-wrapped body's rounding out when stuck (YukkuriLife), and as it goes back down; never shown on a bare or cloth-wrapped body. */
    public float swelling() { return worn && !entity.pet().care().swaddled() ? entity.life().wrapSwelling() : 0; }
    public boolean smells() { return neglectStage() >= 2; }
    /** A closed wrap: the child cannot relieve itself and an involuntary release goes into the wrap. */
    public boolean wrapped() { return worn && !open; }
    /**
     * What the client draws: 4 worn, 8 opened and lying flat under the child (only while the child is still on the spot where it was
     * opened; elsewhere the opened wrap is not drawn), bits 4-5 the stool loads inside.
     */
    public int wearBits() {
        int recovery = Math.round(swelling() * 15) << 9;
        if (!worn) return recovery;
        if (open) return recovery | (openAt != null && entity.position().distanceToSqr(openAt) < .25 ? 4 | 8 : 0);
        return 4 | Math.min(3, (int)Math.ceil(soil)) << 4 | neglectStage() << 6 | recovery;
    }
    /** A closed wrap catches an involuntary release (LifeDoses). */
    public boolean catchesRelease() { return wrapped() && entity.isAlive(); }
    /** The swaddled child needs a parent: it asks to be let out (or is stuck), stool is in the wrap, or the wrap was left open. */
    public boolean needsCare() {
        return worn && (open || soil > 0 || entity.life().wrapAsking());
    }

    /** Care that cannot wait: stool in the wrap, a heavy load held in, or already stuck. */
    private boolean pressing() {
        var life = entity.life();
        return soil > 0 || life.wrapStuck() || Math.max(life.bowel(), life.urine()) >= 70;
    }

    public void tick() {
        if (entity.level().isClientSide || !entity.isAlive() || SceneHold.held(entity)) return; // a scene start hold waits, carry and removal included
        scan.tick();
        tickCarry();
        if (!wrapped() || soil == 0) changeNeglect(Math.max(0, neglect - RECOVERY_RATE));
        if (!worn) return;
        String off = !swaddleAge(entity) ? "outgrown"
                : entity.isOnFire() ? "fire" : entity.isInWaterOrBubble() ? "water" : entity.pet().care().swaddled() ? "cloth_swaddle"
                : open && ++openClock > OPEN_LIMIT ? "left_open" : null;
        if (off != null) { remove(off); return; }
        if (open) return;
        if (soil > 0) changeNeglect(neglect + 1);
        var life = entity.life();
        if (life.bowel() >= SOIL_URGE && !life.constipated() && entity.level().getGameTime() >= soilRetryAt) soil("held");
        wearClock++;
        if (wearClock % EFFECT_TICKS == 0) {
            float hygiene = life.hygiene(), unease = entity.mind().unease();
            if (soil == 0) {
                life.changeHygiene(1); entity.mind().soothe(1, "leaf_swaddle");
            } else {
                // The cost follows the soiled stage the wrap shows (wearBits), not the raw volume: a newborn's wrap is as unpleasant as a child's.
                float stage = (float)Math.ceil(soil) + neglectStage() - 1;
                life.changeHygiene(-stage); entity.mind().add(stage, "soiled_swaddle");
                if (!life.isSleeping()) Performances.play(entity, "sad.soiled_wrap", Facts.of("")); // nothing new leaked: discomfort only, the "leaked" line belongs to the soiling
            }
            GameplayLog.limited(entity, "family", "leaf_swaddle.wear", 2400,
                    "leaf swaddle wear soil={} hygiene={} -> {} unease={} -> {} friendliness={}", soil, hygiene, life.hygiene(),
                    unease, entity.mind().unease(), life.personality().friendliness());
        }
        if (soil > 0 && entity.tickCount % 120 == 0 && !life.isSleeping() && !entity.isPanicking()) {
            Performances.play(entity, "sad.need_care", Facts.of("need_swaddle_care"));
            GameplayLog.limited(entity, "family", "leaf_swaddle.waiting", 1200,
                    "leaf swaddle waiting for care soil={} bladder={} hygiene={} vehicle={}", soil, life.bowel(), life.hygiene(),
                    entity.getVehicle() == null ? null : entity.getVehicle().getUUID());
        }
    }

    private void changeNeglect(int value) {
        int before = neglectStage();
        neglect = value;
        logStageChange(before);
    }

    private void logStageChange(int before) {
        if (before != neglectStage()) GameplayLog.event(entity, "care", "swaddle neglect stage={} neglect={} soil={} swelling={}",
                neglectStage(), neglect, soil, swelling());
    }

    /**
     * The stool goes into the closed wrap; once it is full, the load overflows onto the ground (or over a hat's brim). False when
     * nothing was released: a blocked overflow keeps the load and waits a few seconds before trying again.
     */
    public boolean soil(String cause) {
        int previousStage = neglectStage();
        var life = entity.life();
        float bladder = life.bowel(), hygiene = life.hygiene();
        double volume=DetachedItems.wasteAmount(entity), before=soil;
        if (soil+volume <= MAX_SOIL) {
            life.releaseIntoWrap(); soil+=volume;
            logStageChange(previousStage);
            entity.mind().add(6, "soiled_swaddle");
            Performances.play(entity, "sad.wrap_soiled", Facts.of("swaddle_soiled"));
            GameplayLog.event(entity, "family", "leaf swaddle soiled cause={} volume={} -> {} bladder={} -> {} hygiene={} -> {}",
                    cause, before, soil, bladder, life.bowel(), hygiene, life.hygiene());
            return true;
        }
        if (!dropStool(true)) {
            soilRetryAt = entity.level().getGameTime() + SOIL_RETRY;
            GameplayLog.limited(entity, "family", "leaf_swaddle.overflow_blocked", 200,
                    "leaf swaddle overflow blocked cause={} soil={} bladder={} retryIn={}", cause, soil, bladder, SOIL_RETRY);
            return false;
        }
        life.releaseIntoWrap(); life.changeHygiene(-10);
        entity.mind().add(8, "soiled_swaddle");
        Performances.play(entity, "sad.wrap_overflow", Facts.of("swaddle_soiled"));
        GameplayLog.event(entity, "family", "leaf swaddle overflowed cause={} soil={} bladder={} -> {} hygiene={} -> {} dropped=1",
                cause, soil, bladder, life.bowel(), hygiene, life.hygiene());
        return true;
    }

    /** One real stool from this child: from the anus, else just above the feet. */
    private boolean dropStool(boolean overflow) {
        Vec3 outlet = ToiletContact.anus(entity, 0);
        return ToiletContact.drop(entity, outlet) || ToiletContact.drop(entity, entity.position().add(0, .05, 0));
    }

    private void putOn(YukkuriEntity parent, List<ItemStack> wrap) {
        material.clear(); wrap.forEach(stack -> material.add(stack.copy()));
        worn = true; open = false; openAt = null; soil = wearClock = openClock = 0; wrapper = parent.getUUID();
        entity.life().beginWrap();
        entity.mind().add(-2, "leaf_swaddle");
        entity.life().personality().experienced(Trait.FRIENDLINESS, 1, "swaddled");
        Performances.play(entity, "joy.leaf_swaddle", Facts.of("swaddle_on"));
    }

    /** Opens the wrap for care. A soiled wrap is thrown away with its stool: each load lands as real waste and the leaves are spent. */
    public int openForCare() {
        int stage = neglectStage();
        double released = soil;
        int dropped = 0;
        if (soil > 0) {
            var waste=DetachedItems.waste(soil);
            if (!ToiletContact.drop(entity,ToiletContact.anus(entity,0),null,waste)) entity.spawnAtLocation(waste);
            dropped=1;
            worn = false; open = false; openAt = null; soil = 0; material.clear(); wearClock = openClock = 0;
        } else { open = true; openClock = 0; openAt = entity.position(); }
        entity.syncWear();
        GameplayLog.event(entity, "care", "swaddle neglect stage={} neglect={} releasedVolume={} previousStage={} swelling={}",
                neglectStage(), neglect, released, stage, swelling());
        return dropped;
    }

    /** A person's hand takes the wrap off: a clean leaf and the stool of a soiled one come down beside the child. */
    public boolean takenOff(Player player) {
        GameplayLog.event(entity, "interaction", "leaf swaddle off by hand player={} soil={} open={}", player.getUUID(), soil, open);
        remove("hand");
        return true;
    }

    /** Leaves a worn wrap behind in the world when the body leaves stock without dying. */
    public void dropIfWorn(String reason) {
        if (worn) remove(reason);
    }

    private void remove(String reason) {
        int previousStage = neglectStage();
        int leafCount = material.stream().mapToInt(ItemStack::getCount).sum();
        boolean fire = reason.equals("fire"), drop = soil == 0 && !fire;
        int waste = 0;
        if (drop) material.forEach(stack -> entity.spawnAtLocation(stack.copy()));
        else if (!fire) { entity.spawnAtLocation(DetachedItems.waste(soil));waste=1; }
        // Fire burns the leaves together with the stool they held; those loads are gone, not dropped.
        GameplayLog.event(entity, "family", "leaf swaddle off reason={} leaves={} droppedLeaves={} soil={} droppedWaste={} burnedLoads={}",
                reason, leafCount, drop, soil, waste, fire ? soil : 0);
        worn = open = false; openAt = null; soil = wearClock = openClock = 0; material.clear(); wrapper = null;
        entity.syncWear();
        logStageChange(previousStage);
    }

    // ---- parent side ----------------------------------------------------------------------------------------------
    /** Discover wrapping at a real care opportunity. Cleaning an existing wrap uses the separate care path. */
    private boolean maker() {
        var skills = entity.skills();
        if (!skills.assessed(Ability.LEAF_SWADDLE) && !skills.knows(Ability.LEAF_SWADDLE)) {
            var traits = entity.life().personality().temperament();
            skills.discover(Ability.LEAF_SWADDLE, traits.is(Gate.SWADDLER),
                    "swaddle_need caring=" + traits.caring() + " clever=" + traits.clever());
        }
        return skills.knows(Ability.LEAF_SWADDLE);
    }
    public boolean caring() { return target != null && task.ordinal() >= Task.WRAP.ordinal(); }
    public boolean caringFor(YukkuriEntity child) { return caring() && child.getUUID().equals(target) && entity.careApproach().cooperatingWith(child); }
    /** True while this caregiver is actively unwrapping, assisting, escorting, cleaning, or rewrapping {@code child}. */
    public boolean tending(YukkuriEntity child) { return task.ordinal() >= Task.UNWRAP.ordinal() && child.getUUID().equals(target); }
    /** Read-only: whether an eligible caregiver is currently tending this body's leaf swaddle (so spontaneous letGo waits). */
    public boolean caringParentActive() {
        var parentId = entity.careApproach().observedParent();
        if (parentId != null) {
            var parent = person(parentId);
            if (parent != null && parent.isAlive() && parent.leafSwaddle().tending(entity)) return true;
        }
        return !entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(SEARCH_RADIUS * 2),
                other -> other != entity && other.isAlive() && other.family().caresFor(entity) && other.leafSwaddle().tending(entity)).isEmpty();
    }
    /** Wakes the neighbourhood scan after hearing a wrapped child's call. */
    public void wakeScan() { scan.defer(0); }
    public YukkuriEntity careTarget() { return person(target); }
    /** The first carried leaf, shown in the mouth like other carried material. */
    private MouthOccupancy mouth() { return entity.component(YukkuriComponents.MOUTH); }
    private List<ItemStack> leaves() { return mouth().items(Purpose.SWADDLE); }
    private boolean canHoldLeaves() {
        return mouth().canHold(Purpose.SWADDLE);
    }
    public ItemStack carried() { return mouth().stack(Purpose.SWADDLE); }
    /** Read-only observation of all carried leaves, before display priority selects one. */
    public List<ItemStack> carriedItems() { return leaves().stream().map(ItemStack::copy).toList(); }
    public boolean active() { return task != Task.NONE; }

    /**
     * Leaves nobody needs any more are put down, not kept forever. The idle clock only runs while no dependent child of this parent is in
     * range: a child that is merely asleep, eating or on a refusal cooldown keeps the leaves in the mouth for later.
     */
    private void tickCarry() {
        if (leaves().isEmpty() || task != Task.NONE) { carryIdle = 0; refusedCarryDrop = null; return; }
        if (carryIdle % 200 == 0 && dependentInRange()) { carryIdle = 1; return; }
        if (++carryIdle < CARRY_LIMIT || entity.blockPosition().equals(refusedCarryDrop)) return;
        int count = leafCount();
        boolean wasFolded = folded;
        if (!putDownLeaves()) { refusedCarryDrop = entity.blockPosition(); return; }
        GameplayLog.event(entity, "family", "leaf swaddle carried leaves put down reason=no_dependent_child count={} folded={} idle={}", count, wasFolded, carryIdle);
        carryIdle = 0;
    }

    public boolean putDownLeaves() {
        int count = leaves().size();
        if (!mouth().releaseItems(Purpose.SWADDLE, 10)) {
            if (leaves().size() != count) folded = false;
            return false;
        }
        folded = false;
        if (task == Task.GATHER || task == Task.FOLD || task == Task.WRAP) stop("put_down");
        return true;
    }

    public String activity() {
        return switch (task) {
            case GATHER -> plants.harvesting() ? Behaviors.LEAF_SWADDLE_HARVEST : Behaviors.LEAF_SWADDLE_SEEK;
            case FOLD -> Behaviors.LEAF_SWADDLE_FOLD;
            case WRAP -> contactTicks > 0 ? Behaviors.LEAF_SWADDLE_WRAP : Behaviors.LEAF_SWADDLE_APPROACH;
            case UNWRAP -> contactTicks > 0 ? Behaviors.SWADDLE_UNWRAP : Behaviors.LEAF_SWADDLE_APPROACH;
            case ASSIST -> contactTicks > 0 ? Behaviors.SWADDLE_TOILET_ASSIST : Behaviors.LEAF_SWADDLE_APPROACH;
            case ESCORT -> Behaviors.LEAF_SWADDLE_APPROACH;
            case CLEAN -> contactTicks > 0 ? Behaviors.SWADDLE_CLEAN : Behaviors.LEAF_SWADDLE_APPROACH;
            case REWRAP -> contactTicks > 0 ? Behaviors.SWADDLE_REWRAP : Behaviors.LEAF_SWADDLE_APPROACH;
            default -> Behaviors.IDLE;
        };
    }

    /** The receiving child's response to this parent's current, verified contact. */
    public String receiverActivity(YukkuriEntity child) {
        boolean touching = contactTicks > 0 && ChildhoodLife.toiletContact(entity, child);
        if (task == Task.ASSIST) return !touching ? Behaviors.FIRST_TOILET_WAIT
                : entity.careApproach().actDone() ? Behaviors.GROUND_TOILET : Behaviors.FIRST_TOILET_STIMULATED;
        return touching ? Behaviors.SWADDLE_RECEIVE : Behaviors.CARE_WAIT;
    }

    private static boolean canAssist(YukkuriEntity child) {
        return WrapStrain.canAssist(child.life().bowel(), child.life().urine(), child.life().dryConstipated());
    }
    /** An unwrapped young old enough to go by itself, with a real load, is taken to its place instead of licked where it lies. */
    private static boolean walksThere(YukkuriEntity child) {
        return child.family().stage() != FamilyLife.Stage.BABY && child.childhood().firstToiletDone() && !child.life().constipated()
                && Math.max(child.life().bowel(), child.life().urine()) >= 40;
    }

    @Override public boolean inContact() { return contactTicks > 0; }
    @Override public boolean refusesWhenDeclined() { return barrenDeclined; }
    @Override public double progress() {
        return task == Task.FOLD && taskTicks < FOLD_TICKS ? Math.clamp(taskTicks / (float) FOLD_TICKS, 0, 1) : 0;
    }

    @Override public List<Desire> offers() {
        if (active() || !ChildhoodLife.parentAvailable(entity) || entity.isPassenger()
                || entity.family().birthDuty() || entity.family().active()
                || entity.family().hasUrgentlyHungryChild()
                || entity.habitat().active()) return List.of();
        var children = scan.nearby(entity, SEARCH_RADIUS, POLL_TICKS, entity.family()::caresFor);
        if (children.isEmpty() || children.stream().anyMatch(FamilyLife::urgentHunger)) return List.of();
        var offers = new ArrayList<Desire>();
        var skills = entity.skills();
        boolean canMake = canHoldLeaves() && (!skills.assessed(Ability.LEAF_SWADDLE) || skills.knows(Ability.LEAF_SWADDLE));
        long now = entity.level().getGameTime();
        for (var child : children) {
            if (!ready(child)) continue;
            var wrap = child.leafSwaddle();
            boolean urgent = wrap.pressing();
            if (wrap.needsCare()) {
                offers.add(CareGoal.offer(entity, child, "tend_wrap", Math.max(Math.max(child.life().bowel(), child.life().urine()),
                        100 * entity.life().personality().helpProbability(true, urgent)), urgent));
            } else if (canMake && wrapCandidate(child)
                    && !entity.family().careDecisions().refused(child, CareDecisionLedger.Need.SWADDLE)) {
                String need = folded ? "wrap" : leafCount() < LEAVES_PER_WRAP ? "gather_leaves" : "fold_leaves";
                if (need.equals("gather_leaves") && (plants.barren(LEAF_RADIUS) || now < gatherRetryAt)) continue;
                offers.add(CareGoal.offer(entity, child, need, 100 * entity.life().personality().helpProbability(true, false), false));
            }
        }
        return offers;
    }

    @Override public boolean startCare(String need, YukkuriEntity child) {
        barrenDeclined = false;
        if (entity.family().hasUrgentlyHungryChild()) return false;
        refusedUntil.entrySet().removeIf(entry -> entry.getValue() <= entity.level().getGameTime());
        if (need.equals("tend_wrap")) {
            var wrap = child.leafSwaddle();
            if (!accepts(child, "care", wrap.pressing())) return false;
            begin(child, !wrap.open ? Task.UNWRAP : canAssist(child) ? Task.ASSIST : Task.CLEAN);
            GameplayLog.event(entity, "family", "leaf swaddle care start child={} open={} soil={} bladder={} hygiene={}",
                    target, wrap.open, wrap.soil, child.life().bowel(), child.life().hygiene());
            return true;
        }
        boolean gather = need.equals("gather_leaves");
        if (gather && !plants.find(entity.blockPosition(), LEAF_RADIUS, pos -> entity.level().getBlockState(pos).is(BlockTags.LEAVES))) {
            scan.defer(POLL_TICKS);
            if (plants.refused()) {
                gatherRetryAt = entity.level().getGameTime() + 100;
            } else {
                barrenDeclined = true;
                GameplayLog.limited(entity, "family", "leaf_swaddle.no_leaves." + child.getUUID(), 1200,
                        "leaf swaddle refused child={} reason=no_reachable_leaf_block carried={}", () -> new Object[]{child.getUUID(), leafCount()});
                // No leaf to be had is a fact about the ground round her, whichever child she had in mind.
                plants.noteBarren(REFUSAL_TICKS);
            }
            return false;
        }
        if (!maker() || !entity.family().careDecisions().decide(child, CareDecisionLedger.Need.SWADDLE, false).accepted()) {
            scan.defer(POLL_TICKS);
            if (gather) plants.stop();
            return false;
        }
        begin(child, folded ? Task.WRAP : gather ? Task.GATHER : Task.FOLD);
        GameplayLog.event(entity, "family", "leaf swaddle make start child={} task={} carried={} folded={} source={}",
                target, task, leafCount(), folded, gather ? plants.source() : null);
        return true;
    }

    private void begin(YukkuriEntity child, Task first) { task = first; target = child.getUUID(); contactTicks = taskTicks = 0; }

    private boolean dependentInRange() {
        return !entity.level().getEntitiesOfClass(YukkuriEntity.class, entity.getBoundingBox().inflate(SEARCH_RADIUS),
                child -> entity.family().caresFor(child) && swaddleAge(child) && !child.leafSwaddle().worn
                        && child.childhood().landed() && !child.pet().care().swaddled()
                        && !child.profile().houseBody() && !child.profile().dangerToYukkuri()).isEmpty();
    }

    /** Only a baby (赤油) or a young child (子油) wears the leaf: a subadult or an adult does not, whether or not it lives on its own yet. */
    static boolean swaddleAge(YukkuriEntity child) {
        return !child.family().adult() && !child.family().subadult();
    }

    /** A bare dependent land baby or young child on its own feet, after its first toilet, who does not need to go right now. */
    private static boolean wrapCandidate(YukkuriEntity child) {
        return !child.leafSwaddle().worn && swaddleAge(child)
                && child.childhood().landed() && child.childhood().firstToiletDone() && child.getVehicle() == null
                && !child.pet().care().swaddled() && !child.profile().houseBody()
                && !child.profile().dangerToYukkuri() && child.life().bowel() < CARE_URGE;
    }

    private boolean ready(YukkuriEntity child) {
        if (!ChildhoodLife.childAvailable(child) || child.isPassenger() || child.careApproach().observedParent() != null || refused(child)
                || !entity.careApproach().mayTry(child)) return false;
        boolean wrapping = !child.leafSwaddle().worn;
        return entity.level().getEntitiesOfClass(YukkuriEntity.class, child.getBoundingBox().inflate(SEARCH_RADIUS), other -> {
            if (other == entity || !other.isAlive() || !other.family().caresFor(child)) return false;
            var swaddle = other.leafSwaddle();
            if (swaddle.active() && child.getUUID().equals(swaddle.target)) return true;
            // Cover the idle gap between GATHER/FOLD completing and WRAP beginning so a second caregiver doesn't gather a spare leaf.
            return wrapping && !swaddle.leaves().isEmpty() && !swaddle.refused(child) && ChildhoodLife.parentAvailable(other);
        }).isEmpty();
    }

    private boolean refused(YukkuriEntity child) {
        long now = entity.level().getGameTime();
        return refusedUntil.getOrDefault(child.getUUID(), 0L) > now;
    }

    /** The willingness roll of every other parental care decision; a refusal stands for a while and has its consequences. */
    private boolean accepts(YukkuriEntity child, String kind, boolean urgent) {
        float chance = entity.life().personality().helpProbability(true, urgent), roll = entity.getRandom().nextFloat();
        GameplayLog.limited(entity, "family", "leaf_swaddle.decision." + kind + "." + child.getUUID(), 200,
                "leaf swaddle decision kind={} child={} urgent={} chance={} roll={} accepted={}", kind, child.getUUID(), urgent, chance, roll, roll < chance);
        if (roll < chance) return true;
        refusedUntil.put(child.getUUID(), entity.level().getGameTime() + REFUSAL_TICKS);
        return false;
    }

    /** Why the current task cannot go on, or null. */
    private String blocker() {
        if (task == Task.NONE) return "no_task";
        var child = person(target);
        if (child == null) return "child_gone";
        if (!ChildhoodLife.parentAvailable(entity)) return "parent_unavailable";
        if (entity.isPassenger()) return "parent_passenger";
        if (!entity.family().caresFor(child)) return "care_relationship_lost";
        if (!ChildhoodLife.childAvailable(child)) return "child_unavailable";
        if (child.isPassenger()) return "child_passenger";
        var wrap = child.leafSwaddle();
        if (taskTicks >= (task == Task.GATHER ? GATHER_LIMIT : PHASE_LIMIT)) return "timeout";
        return switch (task) {
            case GATHER, FOLD, WRAP -> !canHoldLeaves() ? "mouth_occupied" : !wrapCandidate(child) ? "wrap_not_needed" : task == Task.FOLD && leafCount() < LEAVES_PER_WRAP ? "leaves_missing"
                    : task == Task.WRAP && !folded ? "not_folded" : null;
            case UNWRAP -> wrap.wrapped() ? null : "wrap_not_closed";
            case ASSIST -> null;
            case REWRAP -> wrap.open() ? null : "wrap_not_open";
            default -> null;
        };
    }

    public boolean canContinue() { return blocker() == null; }

    public void tickGoal() {
        String why = blocker();
        if (why != null) { stop(why); return; }
        taskTicks++;
        var child = person(target);
        if (task == Task.GATHER || task == Task.FOLD || task == Task.WRAP)
            entity.family().careDecisions().touch(child, CareDecisionLedger.Need.SWADDLE);
        switch (task) {
            case GATHER -> tickGather(child);
            case FOLD -> {
                SurfaceApproach.halt(entity);
                SurfaceApproach.face(entity, SurfaceApproach.yaw(entity.position(), child.position()));
                if (!entity.onGround() || taskTicks < FOLD_TICKS) return;
                folded = true;
                GameplayLog.event(entity, "family", "leaf swaddle folded child={} leaves={}", target, describe(leaves()));
                stop("done");
            }
            case ESCORT -> tickEscort(child);
            default -> tickContact(child);
        }
    }

    private void tickGather(YukkuriEntity child) {
        var source = plants.source();
        var portion = plants.tick();
        if (portion.isEmpty()) {
            if (!plants.active()) {
                gatherRetryAt = entity.level().getGameTime() + 100;
                stop("source_lost");
            }
            return;
        }
        mouth().add(Purpose.SWADDLE, portion.copyWithCount(1));
        GameplayLog.event(entity, "family", "leaf swaddle leaf harvested item={} at={} carried={} child={}", portion.getItem(), source, leafCount(), target);
        stop("done");
    }

    /** The parent stays beside the unwrapped young until it has gone; one that does not set out is licked there instead. */
    private void tickEscort(YukkuriEntity child) {
        var life = child.life();
        if (Math.max(life.bowel(), life.urine()) < 40) { escortWalk.stop(); next(Task.CLEAN); return; }
        if (taskTicks >= PHASE_LIMIT - 1 || taskTicks > 100 && !life.goingToToilet()) {
            escortWalk.stop(); next(canAssist(child) ? Task.ASSIST : Task.CLEAN); return;
        }
        if (entity.distanceToSqr(child) <= 1.5 * 1.5) { escortWalk.stop(); SurfaceApproach.halt(entity); return; }
        var result = escortWalk.tick("swaddle_escort", entity, child.position(), 1, () -> entity.distanceToSqr(child) <= 1.5 * 1.5, child);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST) escortWalk.stop();
    }

    private void tickContact(YukkuriEntity child) {
        if (task == Task.ASSIST && !canAssist(child)) { next(Task.CLEAN); return; }
        var approach = entity.careApproach().tick(child, task == Task.ASSIST || task == Task.CLEAN ? CareAct.Work.LICK : CareAct.Work.TUCK);
        if (approach == CareApproach.Result.FAILED) { stop("approach_failed"); return; }
        if (approach != CareApproach.Result.CONTACT) { contactTicks = 0; return; }
        entity.careApproach().hold();
        if (contactTicks == 0) GameplayLog.limited(entity, "family", "leaf_swaddle.contact." + task, 200,
                "leaf swaddle contact child={} task={} elapsed={}", target, task, taskTicks);
        contactTicks++;
        var wrap = child.leafSwaddle();
        var life = child.life();
        switch (task) {
            case WRAP -> {
                if (!entity.careApproach().actOver()) return;
                String used = describe(leaves());
                wrap.putOn(entity, takeLeaves());
                entity.family().careDecisions().complete(child, CareDecisionLedger.Need.SWADDLE);
                folded = false;
                var t = life.personality().temperament();
                GameplayLog.event(entity, "family", "leaf swaddle wrapped child={} leaves={} unease={} friendliness={} caring={}",
                        target, used, child.mind().unease(), t.friendliness(), String.format(Locale.ROOT, "%.2f", t.caring()));
                stop("done");
            }
            case UNWRAP -> {
                if (!entity.careApproach().actOver()) return;
                double soiled = wrap.soil;
                int leafCount = wrap.material.stream().mapToInt(ItemStack::getCount).sum();
                int dropped = wrap.openForCare();
                GameplayLog.event(entity, "family", "leaf swaddle opened child={} soil={} droppedWaste={} discardedLeaves={} bladder={} constipated={}",
                        target, soiled, dropped, soiled > 0 ? leafCount : 0, life.bowel(), life.constipated());
                if (walksThere(child)) {
                    entity.careApproach().cancel();
                    child.life().takeToToilet();
                    GameplayLog.event(entity, "family", "leaf swaddle taking to toilet child={} bladder={} urine={}", target, life.bowel(), life.urine());
                    next(Task.ESCORT);
                } else next(canAssist(child) ? Task.ASSIST : Task.CLEAN);
            }
            case ASSIST -> {
                if (!entity.careApproach().released()) return;
                float before = life.bowel(), beforeUrine = life.urine();
                if (!life.assistedRelease()) {
                    GameplayLog.limited(entity, "family", "leaf_swaddle.assist_blocked." + child.getUUID(), 200,
                            "leaf swaddle assist blocked child={} bladder={} urine={} dryConstipated={}", target, before, beforeUrine, life.dryConstipated());
                    next(Task.CLEAN);
                    return;
                }
                GameplayLog.event(entity, "family", "leaf swaddle assisted toilet child={} bladder={} -> {} urine={} -> {}",
                        target, before, life.bowel(), beforeUrine, life.urine());
                next(Task.CLEAN);
            }
            case CLEAN -> {
                if (!entity.careApproach().actDone()) return;
                float hygiene = life.hygiene(), unease = child.mind().unease();
                life.changeHygiene(CLEAN_HYGIENE); child.mind().add(-2, "swaddle_cleaned");
                life.personality().washed(entity.getUUID());
                life.releaseEmptyWrap();
                GameplayLog.event(entity, "family", "leaf swaddle cleaned child={} hygiene={} -> {} unease={} -> {}",
                        target, hygiene, life.hygiene(), unease, child.mind().unease());
                if (wrap.open() && life.temperature().cold()) next(Task.REWRAP);
                else {
                    if (wrap.open()) {
                        // Warm enough to be left bare: the leaf comes down beside it.
                        wrap.remove("aired");
                        refusedUntil.put(target, entity.level().getGameTime() + AIRED_TICKS);
                    }
                    stop("done");
                }
            }
            case REWRAP -> {
                if (!entity.careApproach().actOver()) return;
                wrap.open = false; wrap.openClock = 0; wrap.openAt = null;
                child.mind().add(-1, "leaf_swaddle");
                life.personality().experienced(Trait.FRIENDLINESS, 1, "rewrapped");
                if (WrapStrain.coolAfterRewrap(wrap.soil, life.wrapAsking()))
                    refusedUntil.put(target, entity.level().getGameTime() + REFUSAL_TICKS);
                GameplayLog.event(entity, "family", "leaf swaddle rewrapped child={} leaves={} hygiene={} bladder={} urine={}",
                        target, describe(wrap.material), life.hygiene(), life.bowel(), life.urine());
                stop("done");
            }
            default -> stop("unknown_phase");
        }
    }

    private void next(Task phase) { task = phase; contactTicks = taskTicks = 0; entity.careApproach().nextAct(); }

    /** Pre-empted before or between contacts. */
    public void stop() { stop("preempted"); }

    public void stop(String reason) {
        if (task != Task.NONE && !reason.equals("done")) GameplayLog.limited(entity, "family", "leaf_swaddle.stop." + reason, 200,
                "leaf swaddle task stopped reason={} child={} task={} contact={} elapsed={} carried={} folded={}", () -> new Object[]{
                    reason, target, task, contactTicks, taskTicks, leafCount(), folded});
        if (task == Task.GATHER && (reason.equals("timeout") || reason.equals("source_lost"))) {
            scan.defer(POLL_TICKS);
            plants.noteBarren(REFUSAL_TICKS);
        }
        if (task.ordinal() >= Task.WRAP.ordinal()) entity.careApproach().cancel();
        escortWalk.stop();
        if (task == Task.GATHER) plants.stop();
        if (task != Task.NONE) entity.getNavigation().stop();
        task = Task.NONE; target = null; contactTicks = taskTicks = 0;
    }

    /** Death drops what really exists: the parent's carried leaves, the child's clean leaves or its stool. */
    public void died() {
        stop("death");
        if (worn) remove("death");
        int dropped = leafCount();
        if (dropped > 0 && putDownLeaves()) {
            GameplayLog.event(entity, "family", "leaf swaddle carried leaves dropped reason=death count={} folded={}", dropped, folded);
        }
    }

    private List<ItemStack> takeLeaves() {
        var wrap = new ArrayList<ItemStack>();
        int need = LEAVES_PER_WRAP;
        while (need > 0 && !leaves().isEmpty()) { var stack = mouth().takeFirst(Purpose.SWADDLE); need -= stack.getCount(); wrap.add(stack); }
        return wrap;
    }
    private int leafCount() { return leaves().stream().mapToInt(ItemStack::getCount).sum(); }
    private static String describe(List<ItemStack> stacks) {
        var out = new StringBuilder();
        for (var stack : stacks) out.append(out.isEmpty() ? "" : ",").append(stack.getCount()).append('x').append(stack.getItem());
        return out.isEmpty() ? "none" : out.toString();
    }
    private YukkuriEntity person(UUID id) {
        return id != null && entity.level() instanceof ServerLevel server && server.getEntity(id) instanceof YukkuriEntity other ? other : null;
    }

    /** One status line for both roles (status key needs.leaf_swaddle). */
    public String statusDetail() {
        String child = (worn ? (open ? "open" : "closed") + " soil=" + soil + " leaves=" + describe(material) : "none")
                + " neglect=" + neglect + " stage=" + neglectStage() + " swelling=" + swelling();
        return "wrap=" + child + " task=" + task.name().toLowerCase() + " carried=" + describe(leaves()) + " folded=" + folded;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Neglect", neglect);
        tag.putBoolean("Worn", worn); tag.putBoolean("Open", open); tag.putDouble("Soil", soil); tag.putInt("WearClock", wearClock); tag.putInt("OpenClock", openClock);
        if (openAt != null) { tag.putDouble("OpenX", openAt.x); tag.putDouble("OpenY", openAt.y); tag.putDouble("OpenZ", openAt.z); }
        tag.put("Material", stacks(material));
        if (wrapper != null) tag.putUUID("Wrapper", wrapper);
        tag.putBoolean("Folded", folded);
        return tag;
    }

    public void load(CompoundTag tag) {
        stop("load");
        worn = tag.getBoolean("Worn"); open = worn && tag.getBoolean("Open"); soil = worn ? Math.max(0, tag.getDouble("Soil")) : 0;
        neglect = Math.max(0, tag.getInt("Neglect"));
        wearClock = Math.max(0, tag.getInt("WearClock")); openClock = Math.clamp(tag.getInt("OpenClock"), 0, OPEN_LIMIT);
        openAt = open && tag.contains("OpenX") ? new Vec3(tag.getDouble("OpenX"), tag.getDouble("OpenY"), tag.getDouble("OpenZ")) : null;
        read(tag.getList("Material", Tag.TAG_COMPOUND), material);
        wrapper = tag.hasUUID("Wrapper") ? tag.getUUID("Wrapper") : null;
        folded = tag.getBoolean("Folded") && leafCount() >= LEAVES_PER_WRAP;
        soilRetryAt = 0;
    }

    private ListTag stacks(List<ItemStack> stacks) {
        var list = new ListTag();
        for (var stack : stacks) if (!stack.isEmpty()) list.add(stack.save(entity.registryAccess()));
        return list;
    }
    private void read(ListTag list, List<ItemStack> into) {
        into.clear();
        for (var raw : list) if (raw instanceof CompoundTag entry) {
            var stack = ItemStack.parseOptional(entity.registryAccess(), entry);
            if (!stack.isEmpty()) into.add(stack);
        }
    }
}
