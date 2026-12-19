package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.GrowthTiming;
import io.github.longshou.mcyukkuri.family.FamilyLife;
import io.github.longshou.mcyukkuri.human.Custody;
import io.github.longshou.mcyukkuri.human.HumanCommerce;
import io.github.longshou.mcyukkuri.human.HumanNpc;
import io.github.longshou.mcyukkuri.item.CarrierContents;
import io.github.longshou.mcyukkuri.life.CareBlock;
import io.github.longshou.mcyukkuri.life.CareBlockEntity;
import io.github.longshou.mcyukkuri.life.YukkuriWorldData;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.random.ModRandom;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.social.YukkuriPersonality;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * At each restock, outgoing captives are released beyond the shop footprint. Staff basket the next outgoing adults
 * and settle arriving young. Floor stock and captive stock share one capacity count.
 */
public final class ShopRestock {
    static final long PERIOD = 3 * ShopStock.DAY;
    /** Both shops keep no grown animal in stock: any adult that comes in is crated away at the next restock. */
    static final int KEEP_ADULTS = 0;
    private static final List<YukkuriVariant> LAND = List.of(YukkuriVariant.REIMU, YukkuriVariant.REIMU, YukkuriVariant.REIMU, YukkuriVariant.MARISA,
            YukkuriVariant.MARISA, YukkuriVariant.MARISA, YukkuriVariant.CHEN, YukkuriVariant.CHEN, YukkuriVariant.ALICE, YukkuriVariant.ALICE,
            YukkuriVariant.PATCHOULI, YukkuriVariant.MYON);
    private static final List<YukkuriVariant> PREDATORS = List.of(YukkuriVariant.REMILIA, YukkuriVariant.FLANDRE);
    private record FamilyDelivery(ShopLitter parents, long age) {}

    /** From any staff member's tick: the first restock is one period after the shop opens, then every period. */
    static void tick(ServerLevel level, ShopRegistry.Entry shop) {
        long now = level.getGameTime();
        tend(level, shop, now);
        reconcileReservations(level, shop);
        ShopDates.tick(level, shop);
        if (shop.dock() == null) return;
        if (shop.nextRestock() == 0) { ShopRegistry.get(level).restocked(shop, now + PERIOD); return; }
        if (now < shop.nextRestock() || !level.isDay()) return;
        restock(level, shop);
    }

    /**
     * The shop's own bookkeeping each staff tick: stock bound to one of its staff members (the template binds it to the counter clerk)
     * becomes the shop site's stock. Stock starts its days on the shelf when the shop first sees it.
     */
    private static void tend(ServerLevel level, ShopRegistry.Entry shop, long now) {
        var registry = ShopRegistry.get(level);
        var box = shop.bounds();
        var candidates = level.getEntitiesOfClass(YukkuriEntity.class, box, YukkuriEntity::isAlive);
        for (var y : candidates) {
            var custody = Custody.view(y);
            if (shop.kind == ShopKind.PET && custody.role() == Custody.Role.STOCK && box.contains(y.position())
                    && HumanCommerce.data(y).contains("Litter")) {
                adoptLitter(y, ShopLitter.template(shop.id, HumanCommerce.data(y).getInt("Litter")));
            }
            // Stock and the pet shop's studs bound to one of its staff are the shop's own: a clerk's death must not orphan them.
            if (custody.role() != Custody.Role.STOCK || custody.ownedBy(shop.id)) continue;
            var owner = custody.owner();
            if (owner == null || !(level.getEntity(owner) instanceof HumanNpc staff) || registry.of(staff) != shop) continue;
            Custody.assignRaw(y, shop.id, Custody.OwnerKind.NPC, custody.role().id());
            GameplayLog.event(y, "shop", "action=adopt shop={} from_staff={} role={}", shop.id, owner, custody.role().id());
        }
        if (!shop.familyNests.isEmpty() && candidates.stream().anyMatch(y -> ShopTrade.stockOf(y, shop.id)
                && HumanCommerce.data(y).getBoolean("FamilyStock")
                && !HumanCommerce.data(y).contains(ShopTrade.FOR_SALE_SINCE)))
            settleFamilies(level, shop, candidates, waitingStock(level, shop), DockBedding.Supply.ON_HAND);
        for (var y : candidates) {
            if (!y.isAlive() || !box.contains(y.position())) continue;
            var custody = Custody.view(y);
            if (custody.role() != Custody.Role.STOCK || !custody.ownedBy(shop.id)) continue;
            var tag = HumanCommerce.data(y);
            if (tag.contains(ShopTrade.FOR_SALE_SINCE)) continue;
            if (!shop.familyNests.isEmpty() && !tag.getBoolean("FamilyStock")) {
                for (var be : ShopStaff.blockEntities(level, shop)) {
                    if (!(be instanceof CareBlockEntity nest) || nest.kind() != CareBlock.Kind.NEST) continue;
                    var room = ShopAccess.petRoom(shop, nest.getBlockPos());
                    if (room != null && room.contains(y.position())) {
                        y.life().assignHome(GlobalPos.of(level.dimension(), nest.getBlockPos()));
                        break;
                    }
                }
            }
            if (shop.kind == ShopKind.ONI) {
                if (y.mind().preventionRemaining() == 0) shop.kind.prepareStock(y);
                GameplayLog.event(y, "shop", "action=oni_stock shop={} form={} nutrition={} hygiene={} prevention={} price={} stage={} age={}",
                        shop.id, y.subspecies().assetId(), y.life().nutrition(), y.life().hygiene(),
                        y.mind().preventionRemaining(), ShopPricing.price(shop.kind, y), y.family().stageId(), y.family().age());
            }
            tag = tag.copy(); tag.putLong(ShopTrade.FOR_SALE_SINCE, now); HumanCommerce.set(y, tag);
        }
    }

    private static List<CompoundTag> waitingStock(ServerLevel level, ShopRegistry.Entry shop) {
        var custody = YukkuriWorldData.get(level);
        return ShopRegistry.stockBaskets(level, shop).stream().map(custody::captiveSnapshot)
                .filter(snapshot -> !ShopStaff.shipOut(snapshot)).toList();
    }

    private static List<BlockPos> settleFamilies(ServerLevel level, ShopRegistry.Entry shop, List<YukkuriEntity> stock,
                                                 List<CompoundTag> waiting, DockBedding.Supply supply) {
        var displayed = stock.stream().filter(y -> ShopTrade.stockOf(y, shop.id) && HumanCommerce.data(y).getBoolean("FamilyStock")
                && !ShopStaff.shipOut(y)).toList();
        var inTransit = waiting.stream().filter(ShopStaff::familyDelivery)
                .map(tag -> (YukkuriEntity)EntityType.create(tag, level).orElseThrow()).toList();
        var families = ShopLitter.groups(displayed, inTransit, y -> new ShopLitter(y.family().mother(), y.family().father()));
        var free = new ArrayList<>(shop.familyNests);
        var addresses = new HashMap<UUID,BlockPos>();
        for (var anchor : shop.familyNests) {
            var room = ShopAccess.petRoom(shop, anchor);
            for (var y : stock) {
                if (!ShopTrade.stockOf(y, shop.id)) continue;
                if (room != null && room.contains(y.position()) || y.life().home() != null && anchor.equals(shop.familyAnchor(y.life().home().pos()))) {
                    addresses.put(y.getUUID(), anchor);
                    free.remove(anchor);
                }
            }
        }
        for (var litter : families.values()) {
            var atHome = litter.live().stream().map(YukkuriEntity::getUUID).filter(addresses::containsKey).map(addresses::get).findFirst();
            var bodies = litter.all();
            List<BlockPos> beds = List.of();
            for (var anchor : atHome.map(List::of).orElseGet(() -> List.copyOf(free))) {
                beds = ShopFamilyRoom.prepare(level, shop, anchor, bodies, 0, supply);
                if (!beds.isEmpty()) { free.remove(anchor); break; }
            }
            var open = new ArrayList<>(beds);
            for (var y : litter.live()) {
                var held = open.stream().filter(p -> ((CareBlockEntity)level.getBlockEntity(p)).owns(y.getUUID())).findFirst();
                if (held.isPresent()) {
                    if (beds.size() > 1) open.remove(held.get());
                    continue;
                }
                var placed = open.stream().filter(p -> y.life().assignHome(GlobalPos.of(level.dimension(), p))).findFirst();
                if (beds.size() > 1) placed.ifPresent(open::remove);
            }
        }
        return free;
    }

    private static void adoptLitter(YukkuriEntity animal, ShopLitter parents) {
        animal.family().wholesaleLitter(parents.mother(), parents.father());
        var tag = HumanCommerce.data(animal).copy();
        tag.remove("Litter");
        tag.putBoolean("FamilyStock", true);
        HumanCommerce.set(animal, tag);
    }

    static void reconcileReservations(ServerLevel level, ShopRegistry.Entry shop) {
        var registry = ShopRegistry.get(level);
        var custody = YukkuriWorldData.get(level);
        long now = level.getGameTime();
        for (var id : List.copyOf(shop.deposits.keySet())) {
            var deposit = shop.deposit(id);
            var entity = level.getEntity(id);
            boolean onSale = entity instanceof YukkuriEntity y && y.isAlive() && ShopTrade.stockOf(y, shop.id) && shop.contains(y.position());
            boolean captured = custody.isCaptured(id);
            if (!onSale && !captured) {
                if (entity != null || shopLoaded(level, shop)) registry.refund(level, shop, id);
                continue;
            }
            if (now < deposit.since() + PERIOD) continue;
            var order = shop.orders.get(id);
            if (order != null && order.kind().equals(ShopTrade.SALE) && deposit.buyer().equals(order.customer())) continue;
            lapse(level, shop, id, entity instanceof YukkuriEntity y ? y : null, false);
        }
        for (var animal : ShopRegistry.liveStock(level, shop)) {
            var deposit = shop.deposit(animal.getUUID());
            animal.showReservation(deposit == null ? null : deposit.buyer());
        }
    }

    static void lapse(ServerLevel level, ShopRegistry.Entry shop, UUID id, YukkuriEntity animal, boolean cancelled) {
        var registry = ShopRegistry.get(level);
        var deposit = registry.endDeposit(level, shop, id);
        registry.recordSpend(level, shop, deposit.buyer(), deposit.paid());
        boolean reacted = false;
        if (animal != null) {
            var data = HumanCommerce.data(animal).copy();
            data.putLong(ShopTrade.SHIP_AFTER, level.getGameTime() + PERIOD);
            HumanCommerce.set(animal, data);
            reacted = animal.shopWindow().reservationEnded(deposit.buyer());
        }
        var name = animal == null ? Component.translatable("shop.mcyukkuri.reserve.animal") : animal.getDisplayName();
        registry.tell(level, deposit.buyer(), cancelled ? "reserve.cancelled" : "reserve.expired", name, deposit.paid());
        GameplayLog.world(level, "shop", "action=reserve result={} shop={} target={} buyer={} deposit_kept={} till={} reacted={}",
                cancelled ? "cancelled" : "lapsed", shop.id, id, deposit.buyer(), deposit.paid(), shop.emeraldTill, reacted);
    }

    /** One restock now (also the operator command). Returns how many arrived. */
    public static int restock(ServerLevel level, ShopRegistry.Entry shop) {
        if (shop.closed() || shop.dock() == null || !shopLoaded(level, shop)) return 0;
        var registry = ShopRegistry.get(level);
        reconcileReservations(level, shop);
        var tray = ShopRegistry.lendingTrayOf(level, shop);
        if (tray != null) ShopTrade.restockRestraint(level, shop, tray);
        registry.restocked(shop, level.getGameTime() + PERIOD);
        var custody = YukkuriWorldData.get(level);
        var stock = ShopRegistry.liveStock(level, shop);
        var dock = level.getBlockEntity(shop.dock()) instanceof Container c ? c : null;
        int shipped = 0, waitingLand = 0;
        var departure = ShopRegistry.departure(level, shop);
        if (dock != null && departure != null) for (int slot = 0; slot < dock.getContainerSize(); slot++) {
            var stack = dock.getItem(slot);
            if (!ShopStaff.shopBasket(level, shop, stack)) continue;
            var token = CarrierContents.singleToken(stack);
            if (ShopStaff.shipOut(custody.captiveSnapshot(token))) {
                var species = custody.captiveSnapshot(token).getString("id");
                ShopRegistry.releaseStockBasket(level, token, departure);
                if (custody.hasToken(token)) continue;
                dock.setItem(slot, new ItemStack(stack.getItem()));
                shipped++;
                GameplayLog.world(level, "shop", "action=restock result=shipped shop={} token={} species={}", shop.id, token, species);
            }
        }
        for (var item : level.getEntitiesOfClass(ItemEntity.class, shop.bounds(),
                i -> departure != null && i.isAlive() && ShopStaff.shopBasket(level, shop, i.getItem()))) {
            var token = CarrierContents.singleToken(item.getItem());
            var snapshot = custody.captiveSnapshot(token);
            if (!ShopStaff.shipOut(snapshot)) continue;
            ShopRegistry.releaseStockBasket(level, token, departure);
            if (custody.hasToken(token)) continue;
            item.setItem(new ItemStack(item.getItem().getItem()));
            item.setTarget(shop.id);
            shipped++;
            GameplayLog.world(level, "shop", "action=restock result=shipped shop={} token={} species={}", shop.id, token, snapshot.getString("id"));
        }
        int waitingAdults = 0;
        var waiting = waitingStock(level, shop);
        for (var snapshot : waiting) {
            if (shop.kind == ShopKind.ONI && !ShopStaff.predator(snapshot)) waitingLand++;
            if ("adult".equals(FamilyLife.savedStageId(snapshot.getCompound("YukkuriFamily")))) waitingAdults++;
        }
        // Adults go out longest on the shelf first. Reservations, their grace period and current orders keep stock on sale.
        int adults = waitingAdults + (int) stock.stream().filter(y -> y.family().adult() && !ShopStaff.shipOut(y)).count(), marked = 0;
        var candidates = stock.stream().filter(y -> y.family().adult() && shop.deposit(y.getUUID()) == null
                && level.getGameTime() >= HumanCommerce.data(y).getLong(ShopTrade.SHIP_AFTER)
                && !shop.orders.containsKey(y.getUUID()) && !y.pet().busy() && !ShopStaff.shipOut(y))
                .sorted(Comparator.comparingInt(CommodityLife::forSaleDays).reversed()).toList();
        for (var y : candidates) {
            if (adults - marked <= KEEP_ADULTS) break;
            var tag = HumanCommerce.data(y).copy(); tag.putBoolean(ShopTrade.SHIP_OUT, true); HumanCommerce.set(y, tag);
            marked++;
            GameplayLog.event(y, "shop", "action=restock result=ship_marked shop={} days={}", shop.id, CommodityLife.forSaleDays(y));
        }
        var familyRooms = shop.familyNests.isEmpty() ? List.<BlockPos>of() : settleFamilies(level, shop, stock, waiting, DockBedding.Supply.RESTOCK);
        ShopVacancy vacancies;
        if (shop.kind == ShopKind.PET) vacancies = ShopStaff.vacancies(level, shop, stock, waiting);
        else {
            int staying = (int) stock.stream().filter(y -> !SpeciesProfile.of(y.getVariant()).dangerToYukkuri() && !ShopStaff.shipOut(y)).count();
            vacancies = new ShopVacancy(Math.max(0, ShopStaff.oniPlaces(level, shop) - staying - waitingLand), 0, 0);
        }
        int land = vacancies.singles(), predators = vacancies.predators();
        int arrived = 0;
        var random = ModRandom.world(level);
        deliveries:
        for (int i = 0; dock != null && i < land + predators + vacancies.families(); i++) {
            var slots = ShopStaff.openDockSlots(dock);
            if (slots.isEmpty() && i < land + predators) continue;
            var species = i >= land && i < land + predators ? PREDATORS : LAND;
            FamilyDelivery litter = null;
            int count = 1;
            if (i >= land + predators) {
                long age = youngAge(random, random.nextInt(8));
                count = ShopLitter.size(age, random.nextBoolean());
                litter = new FamilyDelivery(new ShopLitter(ModRandom.identity(random), ModRandom.identity(random)), age);
            }
            var variant = species.get(random.nextInt(species.size()));
            var arrivals = new ArrayList<YukkuriEntity>(count);
            for (int member = 0; member < count; member++) {
                var animal = prepareArrival(level, shop, variant, random, litter);
                if (animal == null) break deliveries;
                arrivals.add(animal);
            }
            if (litter != null) {
                var room = familyRooms.stream().filter(anchor -> !ShopFamilyRoom.prepare(level, shop, anchor, arrivals,
                        arrivals.size(), DockBedding.Supply.RESTOCK).isEmpty()).findFirst();
                if (room.isEmpty()) continue;
                familyRooms.remove(room.get());
                slots = ShopStaff.openDockSlots(dock);
            }
            for (int member = 0; member < arrivals.size(); member++) {
                var animal = arrivals.get(member);
                int slot = slots.get(member);
                var returned = dock.getItem(slot);
                if (!returned.isEmpty()) {
                    if (ShopTrade.drop(level, shop.id, Vec3.atBottomCenterOf(shop.dock().above()), returned.copy()) == null) break deliveries;
                    dock.setItem(slot, ItemStack.EMPTY);
                }
                var basket = arrive(level, shop, animal, litter);
                if (basket == null) break deliveries;
                dock.setItem(slot, basket);
                dock.setChanged();
                arrived++;
            }
        }
        GameplayLog.world(level, "shop", "action=restock result=done shop={} stock={} adults={} ship_marked={} shipped={} free_land={} free_predator={} arrived={} next={}",
                shop.id, stock.size(), adults, marked, shipped, land, predators, arrived, shop.nextRestock());
        return arrived;
    }

    /** All chunks of the footprint hold their entities: only then is an absent reserved animal really gone. */
    static boolean shopLoaded(ServerLevel level, ShopRegistry.Entry shop) {
        var box = shop.bounds();
        int lastChunkX = ((int) Math.ceil(box.maxX) - 1) >> 4;
        int lastChunkZ = ((int) Math.ceil(box.maxZ) - 1) >> 4;
        for (int cx = (int) Math.floor(box.minX) >> 4; cx <= lastChunkX; cx++)
            for (int cz = (int) Math.floor(box.minZ) >> 4; cz <= lastChunkZ; cz++)
                if (!level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(cx, cz))) return false;
        return true;
    }

    /** Prepare the wholesaler's actual bodies before choosing a bed or admitting any part of the litter. */
    private static YukkuriEntity prepareArrival(ServerLevel level, ShopRegistry.Entry shop, YukkuriVariant variant, RandomSource random, FamilyDelivery litter) {
        var y = ModEntities.forVariant(variant).create(level);
        if (y == null) return null;
        var beside = shop.dock();
        for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL)
            if (level.getBlockState(shop.dock().relative(d)).isAir()) { beside = shop.dock().relative(d); break; }
        var at = Vec3.atBottomCenterOf(beside);
        Motor.relocate(y, at, 0, "shop_arrival");
        y.finalizeSpawn(level, level.getCurrentDifficultyAt(shop.dock()), MobSpawnType.COMMAND, null);
        y.setPersistenceRequired();
        y.family().initializeGrowthAge(litter == null ? youngAge(random, random.nextInt(10)) : litter.age());
        if (shop.kind == ShopKind.ONI) {
            if (variant == YukkuriVariant.REIMU && random.nextInt(3) == 0)
                y.subspecies().set(SubspeciesLife.Kind.WASA_REIMU, SubspeciesLife.Congenital.NORMAL);
            else if ((variant == YukkuriVariant.REIMU || variant == YukkuriVariant.MARISA) && random.nextInt(4) == 0)
                y.subspecies().set(SubspeciesLife.Kind.NORMAL, SubspeciesLife.Congenital.values()[1 + random.nextInt(3)]);
            y.life().personality().applyBirthProfile(new YukkuriPersonality.BirthProfile(between(random, 10, 40), between(random, 10, 45),
                    between(random, 15, 90), between(random, 25, 75), between(random, 5, 35)));
            y.life().setNeed("nutrition", between(random, 28, 42));
            y.life().setNeed("hygiene", between(random, 30, 44));
            shop.kind.prepareStock(y);
        } else y.life().personality().applyBirthProfile(petProfile(random));
        // Shop-raised stock is used to fine food and turns its nose up sooner (舌肥, FG-03).
        y.life().setPickiness(y.life().pickiness() + 18);
        Custody.assignRaw(y, shop.id, Custody.OwnerKind.NPC, Custody.Role.STOCK.id());
        return y;
    }

    /** Join at the dock for the tick of packing. */
    private static ItemStack arrive(ServerLevel level, ShopRegistry.Entry shop, YukkuriEntity y, FamilyDelivery litter) {
        if (!level.addFreshEntity(y)) return null;
        if (litter != null) adoptLitter(y, litter.parents());
        var token = YukkuriWorldData.get(level).capture(y);
        if (token == null) return null; // it stays in the back room as stock, where staff and the roster see it
        GameplayLog.event(y, "shop", "action=restock result=arrival shop={} stage={} token={}", shop.id, y.family().stageId(), token);
        return CarrierContents.plain(YukkuriWorldData.get(level), token);
    }

    /** Half the arrivals are babies and three in ten children: stock is frozen on the shelf, so the young do not grow out of it and
     *  the shop stays mostly 赤油 and 子油 with a few subadults. */
    private static long youngAge(RandomSource random, int roll) {
        if (roll < 5) return 48_000 + random.nextInt((int) GrowthTiming.BABY_END - 48_000);
        if (roll < 8) return GrowthTiming.BABY_END + random.nextInt((int) (GrowthTiming.SUBADULT_START - GrowthTiming.BABY_END));
        return GrowthTiming.SUBADULT_START + random.nextInt((int) (GrowthTiming.ADULT_START - GrowthTiming.SUBADULT_START));
    }
    /** The temperament of an ordinary shop-raised pet (also the broker's date pet). */
    static YukkuriPersonality.BirthProfile petProfile(RandomSource random) {
        return new YukkuriPersonality.BirthProfile(between(random, 45, 85), between(random, 55, 90),
                between(random, 25, 80), between(random, 45, 85), between(random, 55, 90));
    }
    private static int between(RandomSource random, int low, int high) { return low + random.nextInt(high - low + 1); }

    private ShopRestock() {}
}
