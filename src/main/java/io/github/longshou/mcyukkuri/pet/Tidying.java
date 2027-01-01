package io.github.longshou.mcyukkuri.pet;

import io.github.longshou.mcyukkuri.cognition.Ability;
import io.github.longshou.mcyukkuri.cognition.SkillMath.Attempt;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.intent.GoTo;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.item.AccessoryItem;
import io.github.longshou.mcyukkuri.life.Facilities;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy;
import io.github.longshou.mcyukkuri.motor.MouthOccupancy.Purpose;
import io.github.longshou.mcyukkuri.motor.action.Pick;
import io.github.longshou.mcyukkuri.motor.action.PlaceMouthItem;
import io.github.longshou.mcyukkuri.perception.Senses;
import io.github.longshou.mcyukkuri.pet.rules.HouseRule;
import io.github.longshou.mcyukkuri.pet.rules.RulesMath;
import io.github.longshou.mcyukkuri.registry.ModItems;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

/**
 * Tidying up for the owner: one lying thing goes into the mouth, over to a chest or barrel and in. The owner teaches it with the pointing hand
 * (first the thing, then the box: {@link PointingAct}); a pet that has learnt it does the same by itself with what lies forgotten in its yard
 * ({@link TidyGoal}). Both run the one errand kept here. The pet knows only the boxes it was shown and what it saw inside when it last had
 * the lid open; a bright one goes by that, a dull one uses whatever box is nearest, and a greedy one eats what it carries.
 */
public final class Tidying implements MotorOwner {
    /** How one tick of the errand went: under way, waiting with the thing in its mouth for a box, or over. */
    public enum Step { GOING, HOLDING, PUT, LAID, ATE, FAILED }
    private enum Phase { TO_ITEM, PICKING, HOLD, TO_BOX, PLACING }

    /** An errand nobody has driven for this long is over (its driver took up something else). */
    private static final int LEFT = 100;
    /** One errand is given up after this long, and a box found full is not tried again for this long. */
    private static final int PATIENCE = 1200, FULL_TICKS = 2400;
    /** A scold this soon after the thing went into the box is about that. */
    private static final int BLAMED = 80;
    /** How far a pet carries a thing to a box it knows. */
    private static final double CARRY = 24;
    /** How far from its stand beside a box a body still reaches in. */
    private static final double AT_BOX = .15;

    private static final class Box {
        private final ResourceLocation dimension;
        private final BlockPos pos;
        private Set<Item> seen = Set.of();
        private long fullUntil;

        private Box(ResourceLocation dimension, BlockPos pos) { this.dimension = dimension; this.pos = pos; }
    }

    private final YukkuriEntity pet;
    /** The boxes it was shown, the one shown last at the end. */
    private final List<Box> boxes = new ArrayList<>();
    private Phase phase;
    private boolean ordered, beside, greedy;
    private ItemEntity target;
    /** The thing the last errand was about, and how that went. */
    private UUID lastThing;
    private Step lastStep;
    private BlockPos box, lid, putIn;
    private Vec3 stand;
    private final List<Vec3> blockedStands = new ArrayList<>();
    private PlaceMouthItem placing;
    private int mouthful;
    private long begun, driven, eatAt, nextLook, putAt;
    private final ItemContact.Stand itemStand = new ItemContact.Stand();
    private final GoTo.Travel itemWalk = new GoTo.Travel(), boxWalk = new GoTo.Travel();
    /** Things it laid down beside a box or could not deal with: tidy enough for it, for a while. */
    private final HungerDrive.Rejections settled = new HungerDrive.Rejections();

    Tidying(YukkuriEntity pet) { this.pet = pet; }

    @Override public String ownerId() { return "tidying"; }
    @Override public boolean active() { return phase != null; }
    @Override public boolean dropped() { return now() - driven > 20; }

    private long now() { return pet.level().getGameTime(); }
    private MouthOccupancy mouth() { return pet.component(YukkuriComponents.MOUTH); }
    private ItemStack carried() { return mouth().stack(Purpose.TIDY); }

    /** An errand its owner's finger gave it, not yet over. */
    boolean ordered() { return phase != null && ordered; }
    /** It has the thing in its mouth and does not know yet where it goes. */
    public boolean holding() { return phase == Phase.HOLD; }
    /** What has come of this thing on its last errand; null when that was about something else. */
    public Step outcome(UUID thing) { return thing.equals(lastThing) ? lastStep : null; }
    boolean carrying() { return !carried().isEmpty(); }
    /** It is already on its way to this very thing. */
    boolean fetching(ItemEntity thing) { return phase == Phase.TO_ITEM && target == thing; }

    // ==== what can be tidied, and where ====

    /** A chest or barrel whose lid opens. */
    public static boolean isBox(Level level, BlockPos pos) {
        var entity = level.getBlockEntity(pos);
        return entity instanceof BarrelBlockEntity || entity instanceof ChestBlockEntity && !ChestBlock.isChestBlockedAt(level, pos);
    }

    /** A loose thing this pet can take into its mouth now. */
    boolean takes(ItemEntity thing) {
        return thing.isAlive() && !thing.hasPickUpDelay() && !thing.isInWater() && !filthy(thing.getItem())
                && mouth().freeForExternalWork() && EventHooks.canEntityGrief(pet.level(), pet);
    }

    /** Nothing a yukkuri would put in its mouth on its owner's word. */
    private static boolean filthy(ItemStack stack) { return stack.is(ModItems.WASTE.get()) || stack.is(ModItems.REMAINS.get()); }

    /** A forgotten thing: not a toy that lies where it is played with, nor somebody's ornament. */
    private boolean forgotten(ItemEntity thing) {
        return thing.getAge() >= TidyMath.FORGOTTEN && !Facilities.toy(thing.getItem()) && !(thing.getItem().getItem() instanceof AccessoryItem)
                && !settled.rejected(thing.getUUID(), now(), pet.getX(), pet.getZ()) && !itemStand.refused(pet, thing);
    }

    private boolean inYard(Vec3 at) {
        var home = pet.life().homeStand();
        return home != null && flat(at, home) <= TidyMath.YARD || boxes.stream().anyMatch(b -> here(b) && flat(at, b.pos) <= TidyMath.YARD);
    }

    private static double flat(Vec3 at, BlockPos to) { return at.subtract(Vec3.atBottomCenterOf(to)).horizontalDistance(); }
    private boolean here(Box known) { return known.dimension.equals(pet.level().dimension().location()); }

    /** The boxes it could carry a thing to from here. */
    private List<Box> usable() {
        return boxes.stream().filter(b -> here(b) && b.fullUntil <= now() && flat(pet.position(), b.pos) <= CARRY).toList();
    }

    /** What it would tidy up by itself now, or null: it looks round for that only every so often. */
    ItemEntity find() {
        if (now() < nextLook) return null;
        nextLook = now() + 40;
        if (!pet.skills().knows(Ability.TIDYING) || usable().isEmpty() || !mouth().freeForExternalWork()) return null;
        return pet.level().getEntitiesOfClass(ItemEntity.class, pet.getBoundingBox().inflate(12, 2, 12),
                        thing -> takes(thing) && forgotten(thing) && inYard(thing.position()) && Senses.sees(pet, thing)
                                && pet.life().reachable(thing.blockPosition(), false))
                .stream().min(Comparator.comparingDouble(pet::distanceToSqr)).orElse(null);
    }

    // ==== the errand ====

    private void start(ItemEntity thing, boolean byOrder) {
        target = thing;
        lastThing = thing.getUUID();
        lastStep = Step.GOING;
        ordered = byOrder;
        beside = greedy = false;
        box = null;
        stand = null;
        begun = driven = now();
        eatAt = Long.MAX_VALUE;
        itemStand.clear();
        phase = Phase.TO_ITEM;
        GameplayLog.event(pet, "tidy", "begin ordered={} drop={} item={} count={} grade={} boxes={}", byOrder, thing.getUUID(),
                thing.getItem().getItem(), thing.getItem().getCount(), pet.skills().grade(Ability.TIDYING), boxes.size());
    }

    /** The owner's finger rests on this thing. */
    void fetch(ItemEntity thing) { start(thing, true); }

    /** Goes to deal with a thing by itself; false when it does not feel like it after all. */
    boolean setOut(ItemEntity thing) {
        var attempt = pet.skills().attempt(Ability.TIDYING);
        if (attempt == Attempt.DEFIED) {
            rest();
            return false;
        }
        start(thing, false);
        beside = attempt == Attempt.CLUMSY;
        Performances.play(pet, "joy.tidy_seen", Facts.of("tidy_start"));
        return true;
    }

    /** The owner's finger rests on this box. {@code right}: the pet has grasped that the thing goes inside, not just there. */
    void bring(BlockPos to, boolean right) {
        box = to.immutable();
        stand = null;
        blockedStands.clear();
        beside = !right;
        if (phase == Phase.HOLD) phase = Phase.TO_BOX;
    }

    /** One tick of the errand, asked by whoever drives the body. */
    Step step() {
        driven = now();
        if (now() - begun > PATIENCE) return fail("too_long");
        if (greedy && carrying() && phase != Phase.PLACING && now() >= eatAt) {
            greedy = false;
            if (mouth().leaveOne(Purpose.TIDY) && pet.life().beginCarriedMeal(Purpose.TIDY)) {
                boolean breach = pet.pet().conscience().breach(HouseRule.NO_EATING_UNASKED);
                GameplayLog.event(pet, "tidy", "ate ordered={} nutrition={} breach={}", ordered, pet.life().nutrition(), breach);
                return over(Step.ATE);
            }
        }
        return switch (phase) {
            case TO_ITEM -> toItem();
            case PICKING -> picking();
            case HOLD -> carrying() ? Step.HOLDING : fail("mouth_lost");
            case TO_BOX -> toBox();
            case PLACING -> placing();
        };
    }

    private boolean acting() { return pet.motor().owner() == this && pet.motor().current() != null; }

    private Step toItem() {
        if (!takes(target)) return fail("thing_gone");
        pet.getLookControl().setLookAt(target, 30, 30);
        var way = itemStand.come("tidy", pet, target, 1, itemWalk);
        if (way == IntentRunner.Result.RUNNING) return Step.GOING;
        if (way != IntentRunner.Result.DONE) return fail("no_way_to_thing");
        greedy = wouldEat(target.getItem());
        var pick = new Pick(mouthfulOf(target), one -> {
            if (!mouth().canHold(Purpose.TIDY)) return false;
            mouth().set(Purpose.TIDY, one.copyWithCount(mouthful));
            return true;
        }, YukkuriAction.MOUTH_ITEM_PICK.id());
        if (!pet.motor().run(this, pick)) return fail("pick_refused");
        phase = Phase.PICKING;
        return Step.GOING;
    }

    /** The lying thing as the mouth takes it: as many at once as go in. */
    private Pick.Source mouthfulOf(ItemEntity thing) {
        var lying = ItemContact.lying(thing);
        return new Pick.Source() {
            @Override public ItemStack item() {
                var there = lying.item();
                mouthful = Math.min(there.getCount(), TidyMath.mouthful(there.getMaxStackSize()));
                return there;
            }
            @Override public double gap(YukkuriEntity body) { return lying.gap(body); }
            @Override public Vec3 at() { return lying.at(); }
            @Override public void take() {
                for (int taken = 0; taken < mouthful; taken++) ItemContact.debit(thing);
            }
        };
    }

    /** Whether it will eat this instead of tidying it away: the same pull and the same hold as before any food it was not given. */
    private boolean wouldEat(ItemStack food) {
        var life = pet.life();
        if (!life.canEat() || !life.seeksFood(food)) return false;
        double pull = 1 - life.nutrition() / 100;
        var conscience = pet.pet().conscience();
        if (conscience.binds(HouseRule.NO_EATING_UNASKED))
            return conscience.tempted(HouseRule.NO_EATING_UNASKED, pull, RulesMath.starvingGuard(life.nutrition())) == RulesMath.Choice.BREAK;
        return pet.getRandom().nextDouble() >= RulesMath.hold(life.personality().temperament().patient(), pet.pet().obedience(), pull);
    }

    private Step picking() {
        if (acting()) return Step.GOING;
        if (!carrying()) return fail("not_taken");
        eatAt = now() + 20 + pet.getRandom().nextInt(40);
        GameplayLog.event(pet, "tidy", "picked up item={} count={} ordered={} greedy={}", carried().getItem(), carried().getCount(), ordered, greedy);
        target = null;
        if (box != null) phase = Phase.TO_BOX;
        else if (ordered) phase = Phase.HOLD;
        else if (!useKnownBox()) return fail("no_box");
        return Step.GOING;
    }

    /** The thing is in its mouth and nobody shows it a box: it uses one it knows. False when it knows none or was never taught. */
    boolean useKnownBox() {
        if (!pet.skills().knows(Ability.TIDYING)) return false;
        box = choose();
        stand = null;
        blockedStands.clear();
        if (box != null) phase = Phase.TO_BOX;
        return box != null;
    }

    /** By what it saw in the boxes when it is bright enough to go by that; else, and among equals, the nearest. */
    private BlockPos choose() {
        var known = usable();
        if (known.isEmpty()) return null;
        var thing = carried();
        double chance = TidyMath.sorts(pet.life().personality().intelligence(), pet.skills().grade(Ability.TIDYING));
        boolean sorts = pet.getRandom().nextDouble() < chance;
        Comparator<Box> near = Comparator.comparingDouble(b -> flat(pet.position(), b.pos));
        Comparator<Box> fitting = Comparator.comparingInt(b -> -kinship(thing, b));
        var chosen = known.stream().min(sorts ? fitting.thenComparing(near) : near).orElseThrow();
        GameplayLog.event(pet, "tidy", "chose box={} sorts={} chance={} kinship={} of={}", chosen.pos.toShortString(), sorts, chance,
                kinship(thing, chosen), known.size());
        return chosen.pos;
    }

    private static int kinship(ItemStack thing, Box known) {
        var kinds = thing.getTags().collect(Collectors.toSet());
        return known.seen.stream().mapToInt(item -> TidyMath.kinship(thing.is(item),
                (int) new ItemStack(item).getTags().filter(kinds::contains).count())).max().orElse(0);
    }

    private Step toBox() {
        if (!carrying()) return fail("mouth_lost");
        if (stand == null) {
            stand = standAt(box);
            if (stand == null) return fail("no_way_to_box");
        }
        pet.getLookControl().setLookAt(box.getX() + .5, box.getY() + .6, box.getZ() + .5, 30, 30);
        var to = stand;
        // Up against the box is near enough: the body turns to it as it puts the thing in.
        var way = boxWalk.tick("tidy_box", pet, to, 1, () -> pet.onGround() && pet.position().distanceTo(to) <= AT_BOX);
        if (way == IntentRunner.Result.RUNNING) return Step.GOING;
        if (way != IntentRunner.Result.DONE) {
            // What stands next to the box was in the way of that side: another one, while there is any.
            blockedStands.add(stand);
            stand = null;
            return Step.GOING;
        }
        if (!isBox(pet.level(), box)) {
            forget(box, "gone");
            return fail("box_gone");
        }
        if (!beside && room(container(box), carried()) == 0) {
            // Full to the brim: another box it knows, else the thing stays beside this one.
            for (var known : boxes) if (here(known) && known.pos.equals(box)) known.fullUntil = now() + FULL_TICKS;
            GameplayLog.event(pet, "tidy", "box full box={}", box.toShortString());
            var full = box;
            if (!ordered && useKnownBox()) return Step.GOING;
            box = full;
            beside = true;
        }
        placing = new PlaceMouthItem(Purpose.TIDY, beside ? new Beside(box) : new Inside(box));
        if (!pet.motor().run(this, placing)) return fail("place_refused");
        if (!beside) lid(box, true);
        phase = Phase.PLACING;
        return Step.GOING;
    }

    /** Square before one of the box's sides, else at a corner, but not where it has just failed to get to. */
    private Vec3 standAt(BlockPos box) {
        var at = Vec3.atBottomCenterOf(box);
        double off = .5 + pet.getBbWidth() / 2 + .06;
        for (double slant : new double[]{.2, off}) {
            var side = SurfaceApproach.beside(pet, at, off, feet -> Math.abs(feet.y - at.y) <= 1
                    && Math.min(Math.abs(feet.x - at.x), Math.abs(feet.z - at.z)) <= slant
                    && blockedStands.stream().noneMatch(blocked -> blocked.distanceTo(feet) < .3));
            if (side != null) return side;
        }
        return null;
    }

    private Step placing() {
        if (acting()) return Step.GOING;
        if (!placing.letGo()) return fail("not_placed");
        learn(box, ordered, !beside);
        var laid = placing.released();
        if (laid != null) settled.reject(laid.getUUID(), now(), pet.getX(), pet.getZ());
        // What no longer fitted in is laid down in front.
        putDown();
        putAt = now();
        putIn = beside || ordered ? null : box;
        GameplayLog.event(pet, "tidy", "{} box={} ordered={} grade={}", beside ? "laid beside" : "put in", box.toShortString(), ordered,
                pet.skills().grade(Ability.TIDYING));
        return over(beside ? Step.LAID : Step.PUT);
    }

    private Step fail(String why) {
        if (target != null) settled.reject(target.getUUID(), now(), pet.getX(), pet.getZ());
        abort(why);
        return Step.FAILED;
    }

    /** The errand is broken off: whatever the mouth holds goes down here. */
    void abort(String why) {
        if (phase == null) return;
        GameplayLog.event(pet, "tidy", "broken off reason={} phase={} ordered={} carrying={}", why, phase, ordered, carrying());
        over(Step.FAILED);
        putDown();
    }

    private Step over(Step how) {
        phase = null;
        lastStep = how;
        if (pet.motor().owner() == this) pet.motor().cancel(this, "tidy_over");
        if (lid != null) lid(lid, false);
        itemWalk.stop();
        boxWalk.stop();
        SurfaceApproach.stopWalking(pet);
        target = null;
        box = null;
        stand = null;
        blockedStands.clear();
        placing = null;
        if (!ordered) rest();
        return how;
    }

    private void rest() {
        nextLook = now() + TidyMath.rest(pet.life().personality().temperament().patient(), pet.skills().grade(Ability.TIDYING),
                pet.getRandom().nextDouble());
    }

    private void putDown() {
        if (carrying() && pet.isAlive() && pet.onGround()) mouth().releaseItems(Purpose.TIDY, 20);
    }

    /** Every tick: nothing stays in the mouth once the errand is over, and an errand nobody drives is over. */
    void tick() {
        if (phase == null) putDown();
        else if (now() - driven > LEFT) abort("left");
    }

    // ==== the boxes it knows ====

    /** Scene setup: as if the owner had shown it this box and it had looked inside. */
    public void shown(BlockPos at) { learn(at, true, true); }

    private void learn(BlockPos at, boolean shown, boolean looked) {
        var known = boxes.stream().filter(b -> here(b) && b.pos.equals(at)).findFirst().orElse(null);
        if (shown) {
            if (known == null) {
                known = new Box(pet.level().dimension().location(), at);
                GameplayLog.event(pet, "tidy", "learned box={}", at.toShortString());
            }
            boxes.remove(known);
            boxes.add(known);
            while (boxes.size() > TidyMath.boxes(pet.life().personality().intelligence())) boxes.removeFirst();
        }
        if (known != null && looked && isBox(pet.level(), at)) known.seen = kinds(container(at));
    }

    private void forget(BlockPos at, String why) {
        if (boxes.removeIf(b -> here(b) && b.pos.equals(at))) GameplayLog.event(pet, "tidy", "forgot box={} reason={}", at.toShortString(), why);
    }

    /** The owner scolds it over what it is tidying, or has just put away, by itself: that box is not used any more until it is shown again. */
    void scolded() {
        if (phase != null && !ordered) {
            if (box != null) forget(box, "scolded");
            abort("scolded");
        } else if (putIn != null && now() - putAt <= BLAMED) {
            forget(putIn, "scolded");
            putIn = null;
        }
    }

    private Container container(BlockPos at) { return HopperBlockEntity.getContainerAt(pet.level(), at); }

    private static Set<Item> kinds(Container in) {
        var out = new HashSet<Item>();
        for (int slot = 0; slot < in.getContainerSize(); slot++) if (!in.getItem(slot).isEmpty()) out.add(in.getItem(slot).getItem());
        return out;
    }

    /** How many of this stack still go in. */
    private static int room(Container in, ItemStack stack) {
        int room = 0, most = in.getMaxStackSize(stack);
        for (int slot = 0; slot < in.getContainerSize() && room < stack.getCount(); slot++) {
            if (!in.canPlaceItem(slot, stack)) continue;
            var there = in.getItem(slot);
            if (there.isEmpty()) room += most;
            else if (ItemStack.isSameItemSameComponents(there, stack)) room += Math.max(0, most - there.getCount());
        }
        return Math.min(room, stack.getCount());
    }

    /** The lid goes up for the mouth and down again, unless a player holds the box open. */
    private void lid(BlockPos at, boolean open) {
        lid = open ? at : null;
        var level = pet.level();
        var state = level.getBlockState(at);
        if (state.getBlock() instanceof ChestBlock) {
            int players = ChestBlockEntity.getOpenCount(level, at), shown = players + (open ? 1 : 0);
            level.blockEvent(at, state.getBlock(), 1, shown);
            if (state.getValue(ChestBlock.TYPE) != ChestType.SINGLE)
                level.blockEvent(at.relative(ChestBlock.getConnectedDirection(state)), state.getBlock(), 1, shown);
            if (players == 0) sound(at, open ? SoundEvents.CHEST_OPEN : SoundEvents.CHEST_CLOSE);
        } else if (state.getBlock() instanceof BarrelBlock && state.getValue(BarrelBlock.OPEN) != open) {
            level.setBlock(at, state.setValue(BarrelBlock.OPEN, open), 3);
            sound(at, open ? SoundEvents.BARREL_OPEN : SoundEvents.BARREL_CLOSE);
        }
    }

    private void sound(BlockPos at, SoundEvent sound) {
        pet.level().playSound(null, at, sound, SoundSource.BLOCKS, .5f, pet.getRandom().nextFloat() * .1f + .9f);
    }

    /** On the floor in front of the box, all of it at once. */
    private static class Beside implements PlaceMouthItem.Site {
        final BlockPos box;
        Beside(BlockPos box) { this.box = box; }
        @Override public Vec3 at() { return Vec3.atBottomCenterOf(box); }
        @Override public Feasibility mouthAt(YukkuriEntity body, Vec3 mouth) { return Feasibility.pass(); }
        @Override public ItemStack portion(ItemStack held) { return held.copy(); }
        @Override public String detail() { return "beside=" + box.toShortString(); }
    }

    private final class Inside extends Beside {
        Inside(BlockPos box) { super(box); }
        @Override public ItemStack portion(ItemStack held) { return held.copyWithCount(isBox(pet.level(), box) ? room(container(box), held) : 0); }
        @Override public boolean keeps(YukkuriEntity body, ItemStack portion) {
            return !portion.isEmpty() && HopperBlockEntity.addItem(null, container(box), portion.copy(), null).isEmpty();
        }
        @Override public Entity release(YukkuriEntity body, ItemStack portion) { return null; }
        @Override public String detail() { return "inside=" + box.toShortString(); }
    }

    // ==== saved: the boxes and what it saw in them ====

    ListTag save() {
        var out = new ListTag();
        for (var known : boxes) {
            var tag = new CompoundTag();
            tag.putString("Dimension", known.dimension.toString());
            tag.putLong("Pos", known.pos.asLong());
            var seen = new ListTag();
            for (var item : known.seen) seen.add(StringTag.valueOf(BuiltInRegistries.ITEM.getKey(item).toString()));
            tag.put("Seen", seen);
            out.add(tag);
        }
        return out;
    }

    void load(ListTag saved) {
        boxes.clear();
        for (var raw : saved) {
            var tag = (CompoundTag) raw;
            var known = new Box(ResourceLocation.parse(tag.getString("Dimension")), BlockPos.of(tag.getLong("Pos")));
            known.seen = tag.getList("Seen", Tag.TAG_STRING).stream().map(id -> BuiltInRegistries.ITEM.get(ResourceLocation.parse(id.getAsString())))
                    .collect(Collectors.toSet());
            boxes.add(known);
        }
    }
}
