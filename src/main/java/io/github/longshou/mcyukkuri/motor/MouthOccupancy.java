package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.body.BodyFood;
import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.life.HungerDrive;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Item and bite payloads share one oral purpose. Live holds and the kit retain their physical owners. */
public final class MouthOccupancy {
    public enum Purpose {
        MEAL, CARE, DUTY, SWADDLE, HOUSE, FIND, KEEPSAKE, KINDNESS, JUNK_FIT, PAPER, STALL_FOOD, NEST, HABITAT, FORAGE, STASH, EARTH, GRAVE, TIDY;

        public boolean isFieldCargo() { return this == HABITAT || this == FORAGE; }

        /** When a loaded body puts its cargo down for a meal: bedding, forage grass and a stash of food are themselves food, and a load
         *  that cannot be delivered (a sleeper in the lane, no way in) must not keep a hungry body from eating, so all yield below the urgent line. */
        public boolean yieldsToMeal(float nutrition) {
            return (isFieldCargo() || this == STASH) && nutrition < HungerDrive.URGENT;
        }
    }

    private record Load(Purpose purpose, List<ItemStack> items, BodyFood.Bite bite) {}

    private final YukkuriEntity owner;
    private final CarrierSlot<Load> held = new CarrierSlot<>();
    private final MouthReach reach = new MouthReach();
    private BlockPos paperDropRefusedAt;

    public MouthOccupancy(YukkuriEntity owner) { this.owner = owner; }

    /** Extra portions a species' cheek pouches add (the one source of the cheek term). */
    public static int cheekExtra(YukkuriEntity entity) { return (entity.species().cheekCapacity() - 1) * 2; }

    /** Young bodies and house bodies do not keep food in the mouth. */
    public static boolean canStash(YukkuriEntity entity) {
        return !entity.profile().houseBody() && !entity.isBaby();
    }

    /** The one mouth capacity in portions: a weak or exhausted body holds one, a house body one, others by species. */
    public static int capacity(YukkuriEntity entity) {
        return MouthGates.capacity(entity.profile().houseBody(), BodyAbility.frail(entity), cheekExtra(entity));
    }

    /** Holds the mouth down at {@code at} for this tick; true once it has come down there and stayed {@code stay} ticks more. A round
     *  body's mouth is there as it arrives, a tall one bows ({@link MouthPlacement#bowTicks}). */
    public boolean goDown(Vec3 at, int stay) {
        return reach.at(at.x, at.y, at.z, owner.level().getGameTime(), stay + MouthPlacement.bowTicks(owner, at.y));
    }

    /** Whether the mouth is down at something it takes. */
    public boolean isDown() { return reach.down(owner.level().getGameTime()); }

    /** The world height of what the mouth is down at, or NaN. */
    public double downAt() { return isDown() ? reach.y() : Double.NaN; }

    public Purpose purpose() { var load = load(); return load == null ? null : load.purpose(); }
    private Load load() { return held.contents().orElse(null); }

    public List<ItemStack> items(Purpose purpose) {
        var load = load();
        return load != null && load.purpose() == purpose ? Collections.unmodifiableList(load.items()) : List.of();
    }

    /** Item payload at the single mouth authority, for inventory observation. */
    public List<ItemStack> items() {
        var load = load();
        return load == null ? List.of() : Collections.unmodifiableList(load.items());
    }

    public ItemStack stack(Purpose purpose) {
        var load = load();
        return load == null || load.purpose() != purpose || load.items().isEmpty() ? ItemStack.EMPTY : load.items().getFirst();
    }

    public ItemStack displayStack() {
        var load = load();
        return load == null || load.items().isEmpty() ? ItemStack.EMPTY : load.items().getFirst();
    }

    public BodyFood.Bite bite() {
        var load = load();
        return load == null ? BodyFood.Bite.EMPTY : load.bite();
    }

    public int stashCount() { return stack(Purpose.STASH).getCount(); }

    /** Two or more portions inside: no lip item, both cheeks puffed, only muffled sounds. One portion is a plain carry. */
    public boolean isStashedFull() { return MouthGates.stashedFull(stashCount()); }

    /** Takes one more portion of the same food into the cheeks; false when the mouth is full or holds something else. */
    public boolean addStash(ItemStack one, int cap) {
        if (!one.is(YukkuriEntity.FOOD) || one.getCount() != 1) return false;
        if (held.isEmpty()) {
            if (cap < 1 || !canHold(Purpose.STASH)) return false;
            set(Purpose.STASH, one);
            return true;
        }
        var first = stack(Purpose.STASH);
        if (first.isEmpty() || first.getCount() >= cap || !ItemStack.isSameItemSameComponents(first, one)) return false;
        first.grow(1);
        return true;
    }

    /** Real danger: the mouth's item goes onto dry ground before the body calls out. Without support it stays held. */
    public boolean spitForAlarm(String reason) {
        if (items().isEmpty()) return true;
        var purpose = purpose();
        int count = 0;
        for (var stack : items()) count += stack.getCount();
        interruptWork(reason);
        if (purpose != null && purpose.isFieldCargo()) releaseItems(purpose, 20);
        boolean freed = items().isEmpty();
        GameplayLog.event(owner, "body", "mouth spit reason={} purpose={} count={} dropped={}", reason, purpose, count, freed);
        return freed;
    }

    public boolean kitInMouth() {
        if (owner.hatKit().isEmpty()) return false;
        var place = owner.life().custody().kitPlace();
        return place == Held.Place.MOUTH || place == Held.Place.GRIP && !ContactGeometry.braided(owner);
    }

    public boolean canHold(Purpose incoming) {
        return canHoldAfterPuttingDownYoung(incoming) && !ParentCarry.mouthCarrying(owner);
    }

    public boolean canHoldAfterPuttingDownYoung(Purpose incoming) {
        var current = purpose();
        return (current == null || current == incoming) && !kitInMouth();
    }

    /** An existing tool can be cleared by Stow before a grab. The child capacity is checked by ParentCarry. */
    public boolean canCarryYoung() {
        return held.isEmpty();
    }

    public boolean freeForKit() { return canCarryYoung() && !ParentCarry.mouthCarrying(owner); }

    public boolean freeForExternalWork() { return held.isEmpty() && !kitInMouth() && !ParentCarry.mouthCarrying(owner); }

    public boolean canSetDownForMeal(float nutrition) {
        var purpose = purpose();
        return purpose != null && purpose.yieldsToMeal(nutrition);
    }

    /** The actual set-down needs floor under the lips; only it, not the decision to go looking for food, does. */
    public boolean canReleaseHere() {
        return ItemContact.hasReleaseSupport(owner, MouthPlacement.position(owner));
    }

    /** Preview the normal paper set-down before another action asks for this mouth. */
    public boolean canPutDownPaper() {
        return purpose() == Purpose.PAPER && !kitInMouth() && !ParentCarry.mouthCarrying(owner)
                && owner.onGround() && !owner.blockPosition().equals(paperDropRefusedAt)
                && ItemContact.hasReleaseSupport(owner, owner.position().add(0, .02, 0));
    }

    /** Use after the source and part have both been checked, in the same server step as the source debit. */
    public void set(Purpose purpose, ItemStack stack) {
        if (stack.isEmpty()) {
            clear(purpose);
        } else {
            requireCompatible(purpose);
            var next = new Load(purpose, new ArrayList<>(List.of(stack)), BodyFood.Bite.EMPTY);
            if (!held.acquire(next)) held.replace(load(), next);
        }
    }

    public void add(Purpose purpose, ItemStack stack) {
        requireCompatible(purpose);
        if (held.isEmpty()) set(purpose, stack);
        else load().items().add(stack);
    }

    private void requireCompatible(Purpose purpose) {
        if (!canHold(purpose)) throw new IllegalStateException("Occupied mouth cannot acquire " + purpose);
    }

    public ItemStack takeFirst(Purpose purpose) {
        var items = load().items();
        var first = items.removeFirst();
        if (items.isEmpty()) clear(purpose);
        return first;
    }

    /** Split one item from the front stack so any remaining count stays held until its own accepted transfer. */
    public ItemStack takeOne(Purpose purpose) { return take(purpose, 1); }

    /** The same for so many of the front stack at once. */
    public ItemStack take(Purpose purpose, int count) {
        var first = load().items().getFirst();
        var taken = first.split(count);
        if (first.isEmpty()) takeFirst(purpose);
        return taken;
    }

    /**
     * Hands one real item of {@code purpose} to another authority in the same tick:
     * {@code accepted} commits a 1-item copy on the receiver first; only on true is one item debited here.
     */
    public boolean handOne(Purpose purpose, Predicate<ItemStack> accepted) {
        if (purpose() != purpose || items(purpose).isEmpty()) return false;
        ItemStack one = stack(purpose).copyWithCount(1);
        if (!accepted.test(one)) return false;
        takeOne(purpose);
        return true;
    }

    public void clear(Purpose purpose) {
        if (purpose() == purpose) {
            held.consume();
            if (purpose == Purpose.PAPER) paperDropRefusedAt = null;
        }
    }

    public boolean acquireMeal(ItemStack stack) {
        return acquireMeal(new Load(Purpose.MEAL, new ArrayList<>(List.of(stack)), BodyFood.Bite.EMPTY));
    }

    public boolean acquireMeal(BodyFood.Bite bite) {
        return acquireMeal(new Load(Purpose.MEAL, List.of(), bite));
    }

    private boolean acquireMeal(Load meal) {
        return canHold(Purpose.MEAL) && held.acquire(meal);
    }

    /** A whole one-portion load is chewed in place. No world drop or second source is involved. */
    public boolean chewCarried(Purpose source) {
        var before = load();
        if (before == null || before.purpose() != source || kitInMouth() || ParentCarry.mouthCarrying(owner)) return false;
        var stack = stack(source);
        if (items(source).size() != 1 || stack.getCount() != 1) return false;
        return held.replace(before, new Load(Purpose.MEAL, new ArrayList<>(List.of(stack)), BodyFood.Bite.EMPTY));
    }

    /** Transfers a held item load between oral purposes atomically without dropping or duplicating items. */
    public boolean transferPurpose(Purpose from, Purpose to) {
        var before = load();
        if (before == null || before.purpose() != from || before.items().isEmpty() || kitInMouth() || ParentCarry.mouthCarrying(owner))
            return false;
        return held.replace(before, new Load(to, before.items(), BodyFood.Bite.EMPTY));
    }

    public boolean releaseMeal(Predicate<ItemStack> item, Predicate<BodyFood.Bite> bite) {
        return purpose() == Purpose.MEAL
                && held.release(load -> load.bite().isEmpty() ? item.test(load.items().getFirst()) : bite.test(load.bite()));
    }

    public boolean offerKindnessFood(Predicate<ItemStack> accepted) {
        return purpose() == Purpose.KINDNESS && held.release(load -> accepted.test(load.items().getFirst()));
    }

    /** The recipient takes one piece before the original serving is replaced by the piece that stays here. */
    public boolean splitKindnessFood(ItemStack piece, Predicate<ItemStack> accepted) {
        var before = load();
        return before != null && before.purpose() == Purpose.KINDNESS && accepted.test(piece.copy())
                && held.replace(before, new Load(Purpose.KINDNESS, new ArrayList<>(List.of(piece)), BodyFood.Bite.EMPTY));
    }

    public boolean prepareKindnessFood() {
        var before = load();
        return before != null && before.purpose() == Purpose.MEAL && !before.items().isEmpty()
                && held.replace(before, new Load(Purpose.KINDNESS, before.items(), BodyFood.Bite.EMPTY));
    }

    /** Release one real stack at a time so a later refusal cannot repeat an already accepted drop. */
    public boolean releaseItems(Purpose purpose, int delay) {
        while (!items(purpose).isEmpty()) if (releaseFirst(purpose, delay) == null) return false;
        return true;
    }

    /** Puts all but one portion of a load down, so that the one left can be chewed or handed over. */
    public boolean leaveOne(Purpose purpose) {
        while (items(purpose).size() > 1) if (releaseFirst(purpose, 60) == null) return false;
        if (items(purpose).isEmpty()) return false;
        var stack = stack(purpose);
        if (stack.getCount() == 1) return true;
        var surplus = stack.copyWithCount(stack.getCount() - 1);
        var dropped = ItemContact.releaseSupported(owner, surplus, 60);
        if (dropped == null) return false;
        stack.setCount(1);
        GameplayLog.event(owner, "body", "mouth drop item={} count={} purpose={} kept=1 drop={}", surplus.getItem(),
                surplus.getCount(), purpose, dropped.getUUID());
        return true;
    }

    /** The first real held stack put on the ground, or null when there is none or the world refuses it. */
    public ItemEntity releaseFirst(Purpose purpose, int delay) {
        if (items(purpose).isEmpty()) return null;
        var stack = stack(purpose);
        var dropped = purpose == Purpose.PAPER ? releasePaperAtFeet(stack, delay) : ItemContact.releaseSupported(owner, stack, delay);
        if (dropped == null) return null;
        takeFirst(purpose);
        GameplayLog.event(owner, "body", "mouth drop item={} count={} purpose={} drop={}", stack.getItem(),
                stack.getCount(), purpose, dropped.getUUID());
        return dropped;
    }

    /** A failed bedding placement gives up at the body's actual support, away from the mouth placement point. */
    private ItemEntity releasePaperAtFeet(ItemStack stack, int delay) {
        if (!owner.onGround() || owner.blockPosition().equals(paperDropRefusedAt)) return null;
        Vec3 at = owner.position().add(0, .02, 0);
        var drop = ItemContact.hasReleaseSupport(owner, at) ? ItemContact.release(owner, stack, at, Vec3.ZERO) : null;
        if (drop == null) paperDropRefusedAt = owner.blockPosition();
        else drop.setPickUpDelay(delay);
        return drop;
    }

    /** Cargo retains its domain's NBT keys. */
    public void restoreItems(Purpose purpose, List<ItemStack> items) {
        if (items.isEmpty() || !held.isEmpty()) return;
        held.acquire(new Load(purpose, new ArrayList<>(items), BodyFood.Bite.EMPTY));
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        var load = load();
        if (load != null && !load.purpose().isFieldCargo()) {
            tag.putString("Purpose", load.purpose().name());
            tag.put("Items", saveItems(load.items()));
            if (!load.bite().isEmpty()) tag.put("Bite", load.bite().save());
        }
        return tag;
    }

    public void load(CompoundTag root) {
        paperDropRefusedAt = null;
        held.restore(null);
        var tag = root.getCompound("YukkuriMouth");
        if (tag.contains("Purpose", Tag.TAG_STRING)) {
            var purpose = Purpose.valueOf(tag.getString("Purpose"));
            var stacks = readItems(tag, "Items");
            var bite = BodyFood.Bite.load(tag.getCompound("Bite"));
            if (!stacks.isEmpty() || !bite.isEmpty()) held.restore(new Load(purpose, stacks, bite));
        }
    }

    private ListTag saveItems(List<ItemStack> stacks) {
        var tag = new ListTag();
        for (var stack : stacks) if (!stack.isEmpty()) tag.add(stack.save(owner.registryAccess()));
        return tag;
    }

    private List<ItemStack> readItems(CompoundTag tag, String key) {
        var stacks = new ArrayList<ItemStack>();
        for (var entry : tag.getList(key, Tag.TAG_COMPOUND)) {
            var stack = ItemStack.parseOptional(owner.registryAccess(), (CompoundTag) entry);
            if (!stack.isEmpty()) stacks.add(stack);
        }
        return stacks;
    }

    public void interruptWork(String reason) {
        var purpose = purpose();
        if (purpose == Purpose.CARE) owner.family().releaseCareFood(reason);
        else if (purpose == Purpose.DUTY) owner.settlement().duties().putDownLoad();
        else if (purpose == Purpose.SWADDLE) owner.leafSwaddle().putDownLeaves();
        else if (purpose == Purpose.HOUSE) owner.house().dropCarrying();
        else if (purpose == Purpose.FIND) owner.treasure().putDown();
        else if (purpose == Purpose.KEEPSAKE) owner.keepsake().releaseKeepsake();
        else if (purpose == Purpose.KINDNESS || purpose == Purpose.PAPER || purpose == Purpose.STALL_FOOD || purpose == Purpose.STASH
                || purpose == Purpose.EARTH || purpose == Purpose.GRAVE || purpose == Purpose.TIDY) releaseItems(purpose, 20);
    }

    public void releaseAtDeath() {
        if (purpose() == Purpose.MEAL) owner.life().releaseMouthForDeath();
        else if (purpose() == Purpose.SWADDLE) owner.leafSwaddle().putDownLeaves();
        else if (purpose() == Purpose.PAPER) releaseItems(Purpose.PAPER, 0);
        else if (purpose() == Purpose.KEEPSAKE) owner.keepsake().releaseKeepsake();
        else if (purpose() == Purpose.STALL_FOOD || purpose() == Purpose.NEST || purpose() == Purpose.STASH || purpose() == Purpose.EARTH
                || purpose() == Purpose.GRAVE || purpose() == Purpose.TIDY)
            releaseItems(purpose(), 0);
    }

    public ListTag itemsForRemains() {
        var load = load();
        return load == null ? new ListTag() : saveItems(load.items());
    }

    public void remainsAcceptedItems() {
        var load = load();
        if (load != null && !load.items().isEmpty()) held.consume();
    }
}
