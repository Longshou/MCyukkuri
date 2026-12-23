package io.github.longshou.mcyukkuri.shop;

import com.google.gson.JsonParser;
import io.github.longshou.mcyukkuri.life.NestLayout;
import io.github.longshou.mcyukkuri.life.NestResting;
import io.github.longshou.mcyukkuri.motor.geom.BedSpace;
import io.github.longshou.mcyukkuri.motor.geom.OccupancyMath;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShopFamilyBedTest {
    private static ShopFamilyBed.Pad pad(String mesh, NestResting.Bed bed) {
        var reader = new InputStreamReader(ShopFamilyBedTest.class.getResourceAsStream(
                "/assets/mcyukkuri/yukkuri_presentation/care_collision.json"));
        var boxes = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject(mesh).getAsJsonArray("boxes");
        var shell = new ArrayList<BedSpace.Box>();
        for (var raw : boxes) {
            var b = raw.getAsJsonArray();
            shell.add(new BedSpace.Box(b.get(0).getAsDouble()/16, 0, b.get(1).getAsDouble()/16,
                    b.get(2).getAsDouble()/16, b.get(4).getAsDouble()/16, b.get(3).getAsDouble()/16));
        }
        double floor = shell.stream().filter(b -> b.x0() <= 0 && b.x1() >= 0 && b.z0() <= 0 && b.z1() >= 0)
                .mapToDouble(BedSpace.Box::y1).max().orElseThrow();
        var space = shell.stream().map(b -> new BedSpace.Box(b.x0(), -floor, b.z0(), b.x1(), b.y1()-floor, b.z1())).toList();
        return new ShopFamilyBed.Pad(bed, (i,p) ->
                OccupancyMath.classify(p.x(), p.z(), 0, p.width()/2 + .04, bed.floor(), 0, 0, true) == OccupancyMath.Result.INSIDE_SUPPORTED
                && BedSpace.fits(space, p.x(), p.z(), p.width(), .45, p.reach(), .4, .65, false));
    }

    private static ShopFamilyBed.Member member(int stage, float width, double reach) {
        return new ShopFamilyBed.Member(stage, new NestLayout.Place(0, 0, width, reach, stage == 2));
    }

    private static ShopFamilyBed choose(List<ShopFamilyBed.Member> members) {
        return ShopFamilyBed.choose(members, layout -> switch (layout) {
            case CUSHION -> pad("pet_nest_0", NestResting.CUSHION);
            case WOVEN -> pad("large_yukkuri_nest", NestResting.LARGE);
        });
    }

    @Test void choosesTheSmallestBedThatHoldsTheWholeLitter() {
        assertEquals(ShopFamilyBed.CUSHION, choose(Collections.nCopies(3, member(0, .16f, .1373))));
        assertEquals(ShopFamilyBed.CUSHION, choose(Collections.nCopies(2, member(1, .46f, .40))));
        assertEquals(ShopFamilyBed.WOVEN, choose(Collections.nCopies(2, member(1, .64f, .549))));
    }

    @Test void aWovenNestTakesBothGrownOnesAndTheirFourYoung() {
        var family = new ArrayList<>(Collections.nCopies(2, member(2, .704f, .605)));
        family.addAll(Collections.nCopies(4, member(0, .12f, .1031)));
        assertEquals(ShopFamilyBed.WOVEN, choose(family));
    }

    @Test void aDelayedJuvenileKeepsItsRoomUntilReleased() {
        var parents = ShopLitter.template(new UUID(0, 1), 1);
        var juvenile = member(1, .64f, .549);
        var siblings = List.of(juvenile, juvenile);
        assertEquals(ShopFamilyBed.CUSHION, choose(List.of(juvenile)));
        for (int live = 0; live <= siblings.size(); live++) {
            var family = ShopLitter.groups(siblings.subList(0, live), siblings.subList(live, siblings.size()), body -> parents).get(parents);
            assertEquals(ShopFamilyBed.WOVEN, choose(family.all()));
        }
    }
}
