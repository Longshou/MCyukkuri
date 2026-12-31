package io.github.longshou.mcyukkuri.pet.exam;

import static io.github.longshou.mcyukkuri.pet.exam.ExamItem.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.longshou.mcyukkuri.pet.BadgeGrade;
import io.github.longshou.mcyukkuri.pet.exam.ExamItem.Pupil;
import io.github.longshou.mcyukkuri.pet.exam.ExamItem.Readiness;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExamItemTest {
    private static Pupil pupil(int obedience, int selfControl, int intelligence, int practised, int counts) {
        return new Pupil(obedience, selfControl, 50, intelligence, 0, .5, .85, practised, practised, practised, counts, practised, practised);
    }

    @Test
    void everyExamOpensWithTheNameAndDiamondIsClosed() {
        assertEquals(List.of(NAME, OWNER, COME, STAY), of(BadgeGrade.BRONZE));
        assertEquals(List.of(NAME, COUNT, POINT, SNACK), of(BadgeGrade.SILVER));
        assertTrue(of(BadgeGrade.PLATINUM).isEmpty());
    }

    @Test
    void aTaughtPetPassesBronzeWhateverItsWitsAndTemper() {
        for (int intelligence : new int[]{0, 50, 100}) for (int selfControl : new int[]{0, 50, 100})
            for (var item : of(BadgeGrade.BRONZE)) assertEquals(Readiness.READY, item.readiness(pupil(50, selfControl, intelligence, 3, 3)), item::name);
        assertNotEquals(Readiness.READY, STAY.readiness(pupil(20, 20, 50, 0, 3)));
    }

    @Test
    void silverGrowsWithWitsWithoutAStep() {
        for (var item : List.of(POINT, SNACK)) {
            assertEquals(0, item.chance(pupil(80, 80, 0, 3, 3)));
            double before = 0;
            for (int intelligence = 10; intelligence <= 45; intelligence += 5) {
                double now = item.chance(pupil(80, 80, intelligence, 3, 5));
                assertTrue(now > before && now - before < .15, item + " at " + intelligence);
                before = now;
            }
            assertEquals(Readiness.READY, item.readiness(pupil(80, 80, 50, 3, 5)));
        }
        assertEquals(0, COUNT.chance(pupil(80, 80, 90, 3, 4)));
        assertEquals(0, POINT.chance(pupil(80, 80, 90, 0, 5)));
    }

    @Test
    void readinessTravelsPacked() {
        var pupil = pupil(50, 50, 25, 1, 4);
        int packed = pack(BadgeGrade.SILVER, pupil);
        var items = of(BadgeGrade.SILVER);
        for (int i = 0; i < items.size(); i++) assertEquals(items.get(i).readiness(pupil), unpack(packed, i));
    }
}
