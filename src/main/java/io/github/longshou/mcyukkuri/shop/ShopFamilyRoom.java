package io.github.longshou.mcyukkuri.shop;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.LargeNestBlock;
import io.github.longshou.mcyukkuri.life.NestOccupancy;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.life.NestSupport;
import io.github.longshou.mcyukkuri.life.PetNestBlock;
import io.github.longshou.mcyukkuri.motor.surface.BedContainer;
import io.github.longshou.mcyukkuri.registry.ModBlocks;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.Container;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A read-only preview of the family room. Only the selected bed is installed. */
final class ShopFamilyRoom extends PathNavigationRegion {
    private final ServerLevel server;
    private final ShopRegistry.Entry shop;
    private final Rotation rotation;
    private final BlockPos anchor;
    private final List<BlockPos> cells;
    private final Map<BlockPos,BlockState> planned = new LinkedHashMap<>();
    private final ShopBeddingDock dock;
    private DockBedding.Exchange exchange;
    private int cushionsReturned, wovenReturned;

    private ShopFamilyRoom(ServerLevel level, ShopRegistry.Entry shop, BlockPos anchor, Container barrel) {
        super(level, anchor.offset(-4, -1, -4), anchor.offset(4, 3, 4));
        this.server = level;
        this.shop = shop;
        this.anchor = anchor;
        this.rotation = ShopRegistry.authoredRotation(shop);
        this.cells = List.of(anchor, anchor.offset(new BlockPos(1, 0, 1).rotate(rotation)),
                anchor.relative(rotation.rotate(Direction.SOUTH)), anchor.relative(rotation.rotate(Direction.EAST)));
        this.dock = new ShopBeddingDock(barrel);
    }
    @Override public BlockGetter getChunkForCollisions(int x, int z) { return this; }
    @Override public BlockState getBlockState(BlockPos pos) {
        var state = planned.get(pos);
        return state == null ? super.getBlockState(pos) : state;
    }

    /** Whether the room now has a bed for the whole litter at {@code anchor}. */
    static boolean prepare(ServerLevel level, ShopRegistry.Entry shop, BlockPos anchor, List<YukkuriEntity> litter,
                           int basketPlaces, DockBedding.Supply supply) {
        if (shop.dock() == null || !(level.getBlockEntity(shop.dock()) instanceof Container barrel)) return false;
        var room = new ShopFamilyRoom(level, shop, anchor, barrel);
        var bodies = litter.stream().map(y -> new ShopFamilyBed.Member(NestOccupancy.stage(y),
                NestResting.place(y, y.position()))).toList();
        var choice = ShopFamilyBed.choose(bodies, layout -> room.preview(layout, litter, basketPlaces, supply));
        if (choice == null) {
            GameplayLog.world(level, "shop", "action=family_bed result=refused reason=no_available_layout shop={} nest={} count={}",
                    shop.id, anchor, bodies.size());
            return false;
        }
        room.install(choice, litter.size());
        return true;
    }

    private ShopFamilyBed.Pad preview(ShopFamilyBed layout, List<YukkuriEntity> litter, int basketPlaces, DockBedding.Supply supply) {
        planned.clear();
        for (var pos : cells) {
            var old = server.getBlockState(pos);
            if (old.is(ModBlocks.NEST.get()) || old.is(ModBlocks.LARGE_NEST.get()))
                planned.put(pos, Blocks.AIR.defaultBlockState());
        }
        boolean woven = layout == ShopFamilyBed.WOVEN;
        for (var pos : woven ? cells : List.of(anchor)) {
            if (!getBlockState(pos).isAir() || !server.getWorldBorder().isWithinBounds(pos) || !NestSupport.below(server, pos)) return null;
        }
        if (woven) {
            var state = ModBlocks.LARGE_NEST.get().shopPlacement(server, anchor, rotation);
            if (state == null) return null;
            var nw = LargeNestBlock.northWest(state, anchor);
            for (int i = 0; i < 4; i++)
                planned.put(nw.offset(i & 1, 0, i >> 1), LargeNestBlock.cellState(state, i));
        } else {
            planned.put(anchor, ModBlocks.NEST.get().defaultBlockState());
            var old = server.getBlockState(anchor);
            // The aisle on the west side leads to the food and water dishes.
            var facing = old.is(ModBlocks.NEST.get()) ? old.getValue(PetNestBlock.FACING) : rotation.rotate(Direction.WEST);
            var fitted = PetNestBlock.fitted(getBlockState(anchor), server, this, anchor, facing);
            if (fitted == null) return null;
            planned.put(anchor, fitted);
        }
        cushionsReturned = 0;
        wovenReturned = 0;
        for (var entry : planned.entrySet()) {
            var pos = entry.getKey();
            var old = server.getBlockState(pos);
            cushionsReturned += ShopBeddingDock.cushions(old) - ShopBeddingDock.cushions(entry.getValue());
            wovenReturned += ShopBeddingDock.woven(old) - ShopBeddingDock.woven(entry.getValue());
            if (old.getBlock() != entry.getValue().getBlock()
                    && !server.getEntitiesOfClass(LivingEntity.class, new AABB(pos)).isEmpty()) return null;
        }
        exchange = dock.plan(cushionsReturned, wovenReturned, basketPlaces, supply);
        if (exchange == null) return null;
        var state = getBlockState(anchor);
        var bed = woven ? NestResting.LARGE : PetNestBlock.bed(state);
        var centre = woven ? Vec3.atLowerCornerOf(LargeNestBlock.northWest(state, anchor)).add(1, 0, 1) : Vec3.atBottomCenterOf(anchor);
        var containers = litter.stream().map(body -> BedContainer.planned(body, this, centre, bed)).toList();
        return new ShopFamilyBed.Pad(bed, (i,p) -> containers.get(i).takesPlace(p.x(), p.z()));
    }

    private void install(ShopFamilyBed layout, int count) {
        var changes = planned.entrySet().stream().filter(e -> server.getBlockState(e.getKey()) != e.getValue()).toList();
        if (changes.isEmpty()) return;
        dock.apply(exchange);
        for (var change : changes) server.setBlock(change.getKey(), change.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        GameplayLog.world(server, "shop", "action=family_bed result=installed grade={} shop={} nest={} count={} delivered_cushions={} delivered_woven={} dock_cushion_delta={} dock_woven_delta={}",
                layout.name().toLowerCase(Locale.ROOT), shop.id, anchor, count, exchange.deliveredCushions(), exchange.deliveredWoven(),
                cushionsReturned + exchange.deliveredCushions(), wovenReturned + exchange.deliveredWoven());
    }
}
