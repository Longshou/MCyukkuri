package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.entity.SpeciesProfile;
import io.github.longshou.mcyukkuri.entity.YukkuriComponents;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.family.GrowthTiming;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * At each restock, unsold adults vanish directly and are replaced by fresh arrivals (deferred while a player watches
 * the body at arm's length or is viewing/buying it, then removed on the next clear tick). Staff settle arriving young.
 */
public final class ShopRestock {
    static final long PERIOD = 3 * ShopStock.DAY;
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
        sweepUnsold(level, shop);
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
        return ShopRegistry.stockBaskets(level, shop).stream().map(custody::captiveSnapshot).toList();
    }

    private static List<BlockPos> settleFamilies(ServerLevel level, ShopRegistry.Entry shop, List<YukkuriEntity> stock,
                                                 List<CompoundTag> waiting, DockBedding.Supply supply) {
        var displayed = stock.stream().filter(y -> ShopTrade.stockOf(y, shop.id) && HumanCommerce.data(y).getBoolean("FamilyStock")).toList();
        var inTransit = waiting.stream().filter(ShopStaff::familyDelivery)
                .map(tag -> (YukkuriEntity)EntityType.create(tag, level).orElseThrow()).toList();
        var families = ShopLitter.groups(displayed, inTransit, y -> new ShopLitter(y.family().mother(), y.family().father()));
        var free = new ArrayList<>(shop.familyNests);
        var addresses = new HashMap<UUID,BlockPos>();
        for (var anchor : shop.familyNests) {
            var room = ShopAccess.petRoom(shop, anchor);
            for (var y : stock) {
                if (!ShopTrade.stockOf(y, shop.id)) continue;
                if (room != null && room.contains(y.position()) || y.life().home() != null && anchor.equals(y.life().home().pos())) {
                    addresses.put(y.getUUID(), anchor);
                    free.remove(anchor);
                }
            }
        }
        for (var litter : families.values()) {
            var atHome = litter.live().stream().map(YukkuriEntity::getUUID).filter(addresses::containsKey).map(addresses::get).findFirst();
            var bodies = litter.all();
            var bed = atHome.map(List::of).orElseGet(() -> List.copyOf(free)).stream()
                    .filter(anchor -> ShopFamilyRoom.prepare(level, shop, anchor, bodies, 0, supply)).findFirst();
            if (bed.isEmpty()) continue;
            free.remove(bed.get());
            for (var y : litter.live())
                if (!((CareBlockEntity)level.getBlockEntity(bed.get())).owns(y.getUUID())) y.life().assignHome(GlobalPos.of(level.dimension(), bed.get()));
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
            data.remove(ShopTrade.UNSOLD);
            HumanCommerce.set(animal, data);
            reacted = animal.shopWindow().reservationEnded(deposit.buyer());
        }
        var name = animal == null ? Component.translatable("shop.mcyukkuri.reserve.animal") : animal.getDisplayName();
        registry.tell(level, deposit.buyer(), cancelled ? "reserve.cancelled" : "reserve.expired", name, deposit.paid());
        GameplayLog.world(level, "shop", "action=reserve result={} shop={} target={} buyer={} deposit_kept={} till={} reacted={}",
                cancelled ? "cancelled" : "lapsed", shop.id, id, deposit.buyer(), deposit.paid(), shop.emeraldTill, reacted);
    }

    /** Removes unsold adults whose restock removal was deferred once clear; vacancies refill only at the next restock. */
    private static void sweepUnsold(ServerLevel level, ShopRegistry.Entry shop) {
        if (shop.closed() || !shopLoaded(level, shop)) return;
        long now = level.getGameTime();
        for (var y : ShopRegistry.liveStock(level, shop)) {
            var tag = HumanCommerce.data(y);
            if (!tag.getBoolean(ShopTrade.UNSOLD)) continue;
            boolean reserved = shop.deposit(y.getUUID()) != null;
            boolean inGrace = now < tag.getLong(ShopTrade.SHIP_AFTER);
            if (!ShopUnsold.shouldMarkUnsold(y.family().adult(), reserved, inGrace)) {
                var next = tag.copy();
                next.remove(ShopTrade.UNSOLD);
                HumanCommerce.set(y, next);
                continue;
            }
            if (deferReason(level, shop, y, now) != null) continue;
            removeUnsold(level, shop, y, true);
        }
    }

    /** One restock now (also the operator command). Returns how many arrived. */
    public static int restock(ServerLevel level, ShopRegistry.Entry shop) {
        if (shop.closed() || shop.dock() == null || !shopLoaded(level, shop)) return 0;
        var registry = ShopRegistry.get(level);
        reconcileReservations(level, shop);
        var tray = ShopRegistry.lendingTrayOf(level, shop);
        if (tray != null) ShopTrade.restockRestraint(level, shop, tray);
        long now = level.getGameTime();
        registry.restocked(shop, now + PERIOD);
        var stock = ShopRegistry.liveStock(level, shop);
        var dock = level.getBlockEntity(shop.dock()) instanceof Container c ? c : null;
        int adults = 0, removed = 0, deferred = 0;
        for (var y : stock) {
            if (!y.family().adult()) continue;
            adults++;
            boolean reserved = shop.deposit(y.getUUID()) != null;
            boolean inGrace = now < HumanCommerce.data(y).getLong(ShopTrade.SHIP_AFTER);
            String reason = deferReason(level, shop, y, now);
            if (reason == null) {
                removeUnsold(level, shop, y, false);
                removed++;
            } else if (ShopUnsold.shouldMarkUnsold(true, reserved, inGrace)) {
                var tag = HumanCommerce.data(y).copy();
                tag.putBoolean(ShopTrade.UNSOLD, true);
                HumanCommerce.set(y, tag);
                deferred++;
                GameplayLog.event(y, "shop", "action=restock result=deferred shop={} target={} reason={}",
                        shop.id, y.getUUID(), reason);
            }
        }
        if (removed > 0) stock = ShopRegistry.liveStock(level, shop);
        var waiting = waitingStock(level, shop);
        int[] delivered = dock == null ? new int[]{0, 0, 0} : deliverArrivals(level, shop, stock, waiting, dock);
        GameplayLog.world(level, "shop", "action=restock result=done shop={} stock={} adults={} removed={} deferred={} free_land={} free_predator={} arrived={} next={}",
                shop.id, stock.size(), adults, removed, deferred, delivered[0], delivered[1], delivered[2], shop.nextRestock());
        return delivered[2];
    }

    private static String deferReason(ServerLevel level, ShopRegistry.Entry shop, YukkuriEntity y, long now) {
        boolean reserved = shop.deposit(y.getUUID()) != null;
        boolean ordered = shop.orders.containsKey(y.getUUID());
        boolean inGrace = now < HumanCommerce.data(y).getLong(ShopTrade.SHIP_AFTER);
        boolean busy = y.pet().busy();
        boolean passenger = y.isPassenger();
        boolean vehicle = y.isVehicle();
        boolean operating = y.operations().active();
        boolean leashed = y.isLeashed();
        boolean carryingYoung = y.family().carry().carrying();
        boolean watched = watchedAtArmsLength(level, y);
        boolean viewing = buyerViewing(level, shop, y);
        if (ShopUnsold.mayRemoveNow(y.family().adult(), reserved, ordered, inGrace, busy,
                passenger, vehicle, operating, leashed, carryingYoung, watched, viewing)) return null;
        if (reserved) return "reserved";
        if (inGrace) return "grace";
        if (ordered) return "ordered";
        if (busy) return "busy";
        if (passenger) return "passenger";
        if (vehicle) return "vehicle";
        if (operating) return "operating";
        if (leashed) return "leashed";
        if (carryingYoung) return "carrying_young";
        return watched ? "watched" : "buying";
    }

    private static boolean watchedAtArmsLength(ServerLevel level, YukkuriEntity y) {
        var eye = y.getEyePosition();
        for (var p : level.players()) {
            if (!p.isAlive() || p.isSpectator()) continue;
            double distSq = p.distanceToSqr(y);
            if (distSq > ShopUnsold.WATCH_RANGE * ShopUnsold.WATCH_RANGE) continue;
            var to = eye.subtract(p.getEyePosition());
            double dot = to.lengthSqr() < 1e-6 ? 1.0 : p.getLookAngle().dot(to.normalize());
            boolean visible = dot >= ShopUnsold.WATCH_FACING
                    && level.clip(new ClipContext(p.getEyePosition(), eye, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
            if (ShopUnsold.watchedAtArmsLength(true, distSq, dot, visible)) return true;
        }
        return false;
    }

    private static boolean buyerViewing(ServerLevel level, ShopRegistry.Entry shop, YukkuriEntity y) {
        for (var p : level.players())
            if (p.containerMenu instanceof ShopMenu menu && menu.viewingStock(shop, y.getUUID())) return true;
        return false;
    }

    private static void removeUnsold(ServerLevel level, ShopRegistry.Entry shop, YukkuriEntity y, boolean deferred) {
        int days = CommodityLife.forSaleDays(y);
        String species = y.getVariant().assetId();
        var id = y.getUUID();
        boolean pregnant = y.family().pregnant();
        // Anything held or worn that is not the shop's stays behind in the shop as an item.
        var mouth = y.component(YukkuriComponents.MOUTH);
        mouth.interruptWork("restock_removed");
        mouth.releaseAtDeath();
        y.house().dropCarrying();
        y.settlement().duties().dropCarrying();
        y.habitat().dropCarrying();
        y.treasure().dropAll();
        y.leafSwaddle().dropIfWorn("restock_removed");
        y.life().releasePaperCover("restock_removed");
        y.pet().care().died();
        y.life().releaseHome();
        GameplayLog.event(y, "shop", "action=restock result=removed shop={} target={} species={} days={} deferred={} pregnant={}",
                shop.id, id, species, days, deferred, pregnant);
        y.discard();
    }

    private static int[] deliverArrivals(ServerLevel level, ShopRegistry.Entry shop, List<YukkuriEntity> stock,
                                         List<CompoundTag> waiting, Container dock) {
        int waitingLand = 0;
        for (var snapshot : waiting)
            if (shop.kind == ShopKind.ONI && !ShopStaff.predator(snapshot)) waitingLand++;
        var familyRooms = shop.familyNests.isEmpty() ? List.<BlockPos>of() : settleFamilies(level, shop, stock, waiting, DockBedding.Supply.RESTOCK);
        ShopVacancy vacancies;
        if (shop.kind == ShopKind.PET) vacancies = ShopStaff.vacancies(level, shop, stock, waiting);
        else {
            int staying = (int) stock.stream().filter(y -> !SpeciesProfile.of(y.getVariant()).dangerToYukkuri()).count();
            vacancies = new ShopVacancy(Math.max(0, ShopStaff.oniPlaces(level, shop) - staying - waitingLand), 0, 0);
        }
        int land = vacancies.singles(), predators = vacancies.predators();
        int arrived = 0;
        var random = ModRandom.world(level);
        deliveries:
        for (int i = 0; i < land + predators + vacancies.families(); i++) {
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
                var room = familyRooms.stream().filter(anchor -> ShopFamilyRoom.prepare(level, shop, anchor, arrivals,
                        arrivals.size(), DockBedding.Supply.RESTOCK)).findFirst();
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
        return new int[]{land, predators, arrived};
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
