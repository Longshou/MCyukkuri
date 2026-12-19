package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.human.HumanWorld;
import io.github.longshou.mcyukkuri.pet.PetPrivileges;
import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Date-request UI (the keeper NPC, not shop staff): the player pays for a date and the broker brings a date pet a game day later (see {@link ShopDates}).
 *  Button ids: 0/1 previous/next own animal, 2 pay for the date.
 *  Data slots (shorts): 0 subject count, 1 subject index+1, 2 booking state (0 ok, 1 already booked, 2 not enough emeralds, 3 no animal,
 *  4 no shop behind this keeper, 5 the animal is not an adult, 9 the pet needs a silver badge), 3 fee, 4 emeralds held, 5 subject species+1, 6 subject grade. */
public final class KeeperMenu extends AbstractContainerMenu {
    /** Fixed wire values. */
    public static final class ButtonId {
        public static final int PREVIOUS_SUBJECT = 0;
        public static final int NEXT_SUBJECT = 1;
        public static final int BOOK = 2;
        public static final int COUNT = 3;
        private ButtonId() {}
    }
    /** Fixed wire values. */
    public static final class Data {
        public static final int COUNT = 7;
        public static final int SUBJECT_COUNT = 0;
        public static final int SUBJECT_INDEX = 1;
        public static final int BOOKING_STATE = 2;
        public static final int FEE = 3;
        public static final int EMERALDS = 4;
        public static final int SUBJECT_SPECIES = 5;
        public static final int SUBJECT_GRADE = 6;
        private Data() {}
    }
    private final HumanNpc target;
    private final Player viewer;
    private final List<UUID> mine = new ArrayList<>();
    private final ContainerData data = new SimpleContainerData(Data.COUNT);
    private int selected;

    public KeeperMenu(int id, Inventory inventory, int entityId) {
        super(HumanWorld.KEEPER_MENU.get(), id); viewer = inventory.player;
        target = viewer.level().getEntity(entityId) instanceof HumanNpc n ? n : null;
        addDataSlots(data); rescan(); refresh();
    }
    public static void open(Player p, HumanNpc npc) {
        if (!(p instanceof ServerPlayer server) || !HumanNpc.canServe(p, npc)) return;
        if (!npc.beginTrade(p)) { p.displayClientMessage(Component.translatable("human.mcyukkuri.busy"), true); return; }
        server.openMenu(new SimpleMenuProvider((id, inv, owner) -> new KeeperMenu(id, inv, npc.getId()), npc.getDisplayName()), buf -> buf.writeVarInt(npc.getId()));
    }
    public HumanNpc target() { return target; }
    public int value(int index) { return data.get(index); }
    @Override public boolean stillValid(Player p) { return HumanNpc.canServe(p, target); }
    @Override public ItemStack quickMoveStack(Player p, int slot) { return ItemStack.EMPTY; }
    @Override public void removed(Player player) { super.removed(player); if (target != null) target.endTrade(player); }

    private static int count(Player p) { return p.getInventory().items.stream().filter(s -> s.is(Items.EMERALD)).mapToInt(ItemStack::getCount).sum(); }
    private static void debit(Player p, int amount) {
        for (ItemStack stack : p.getInventory().items) if (stack.is(Items.EMERALD)) { int used = Math.min(amount, stack.getCount()); stack.shrink(used); amount -= used; if (amount == 0) return; }
    }
    private void put(int index, int value) { data.set(index, Math.clamp(value, -32768, 32767)); }

    private void rescan() {
        mine.clear(); if (!(viewer.level() instanceof ServerLevel level)) return;
        level.getEntitiesOfClass(YukkuriEntity.class, viewer.getBoundingBox().inflate(8), y -> y.isAlive() && y.pet().isPet() && y.pet().ownedBy(viewer.getUUID())
                && !y.pet().busy() && !y.isPassenger()).stream().sorted(Comparator.comparing(YukkuriEntity::getUUID)).limit(32).forEach(y -> mine.add(y.getUUID()));
        selected = mine.isEmpty() ? 0 : Math.min(selected, mine.size() - 1);
    }
    private YukkuriEntity subject() {
        if (mine.isEmpty() || !(viewer.level() instanceof ServerLevel level)) return null;
        return level.getEntity(mine.get(Math.min(selected, mine.size() - 1))) instanceof YukkuriEntity y && y.isAlive() && y.pet().ownedBy(viewer.getUUID()) ? y : null;
    }
    private int state(YukkuriEntity pet) {
        if (pet == null) return 3;
        if (!(pet.level() instanceof ServerLevel level)) return 4;
        var shop = ShopRegistry.get(level).of(target);
        if (shop == null) return 4;
        if (ShopDates.booked(shop, pet.getUUID())) return 1;
        if (!PetPrivileges.mayMatchmake(pet)) return 9; // a silver badge (effective grade) is needed to book a date
        if (!pet.family().adult()) return 5;
        return count(viewer) < ShopDates.FEE ? 2 : 0;
    }

    private void refresh() {
        if (viewer.level().isClientSide || target == null || !(viewer.level() instanceof ServerLevel)) return;
        for (int i = 0; i < Data.COUNT; i++) data.set(i, 0);
        var pet = subject();
        put(Data.SUBJECT_COUNT, mine.size()); put(Data.SUBJECT_INDEX, mine.isEmpty() ? 0 : selected + 1);
        put(Data.BOOKING_STATE, state(pet)); put(Data.FEE, ShopDates.FEE); put(Data.EMERALDS, count(viewer));
        if (pet != null) { put(Data.SUBJECT_SPECIES, pet.getVariant().ordinal() + 1); put(Data.SUBJECT_GRADE, pet.pet().effectiveGrade().id()); }
    }
    @Override public void broadcastChanges() { refresh(); super.broadcastChanges(); }

    /** Pay for the date: the fee is taken and the request remembered; the broker acts on it a game day later. */
    private boolean book(Player p) {
        var pet = subject();
        if (state(pet) != 0 || !pet.pet().near(p) || !(p.level() instanceof ServerLevel level)) return false;
        if (!ShopDates.book(target, p.getUUID(), pet, level.getGameTime())) return false;
        debit(p, ShopDates.FEE);
        return true;
    }

    @Override public boolean clickMenuButton(Player p, int id) {
        if (p != viewer || p.level().isClientSide || !stillValid(p) || id < ButtonId.PREVIOUS_SUBJECT || id > ButtonId.BOOK || target == null) return false;
        boolean ok = true;
        if (id <= ButtonId.NEXT_SUBJECT) { rescan(); if (!mine.isEmpty()) selected = (selected + (id == ButtonId.NEXT_SUBJECT ? 1 : mine.size() - 1)) % mine.size(); }
        else {
            ok = book(p);
            // the precise reason the screen already shows, not the generic shop line
            int why = ok ? 0 : state(subject());
            p.displayClientMessage(Component.translatable(ok ? "shop.mcyukkuri.keeper.booked" : why != 0 ? "shop.mcyukkuri.keeper.state." + why : "shop.mcyukkuri.keeper.unable", ShopDates.FEE), true);
        }
        broadcastChanges(); return ok;
    }
}
