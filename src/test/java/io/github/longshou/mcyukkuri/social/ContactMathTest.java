package io.github.longshou.mcyukkuri.social;

import io.github.longshou.mcyukkuri.entity.SpeciesTraits;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.subspecies.SubspeciesLife;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static io.github.longshou.mcyukkuri.social.ContactMath.*;
import static org.junit.jupiter.api.Assertions.*;

class ContactMathTest {
    @Test void crowdReducesStrayAskDesireAndTimidYieldsSooner() {
        double aloneBold = strayAskWant(.75, .25, .85, 0);
        double oneBold = strayAskWant(.75, .25, .85, 1);
        double twoBold = strayAskWant(.75, .25, .85, 2);
        assertTrue(aloneBold > oneBold && oneBold > twoBold);
        assertTrue(oneBold > 0, "bold stray can still step up beside one asker");
        assertTrue(twoBold <= 0, "even bold stray holds back when two are visibly asking");

        double aloneTimid = strayAskWant(.75, .40, .20, 0);
        double oneTimid = strayAskWant(.75, .40, .20, 1);
        assertTrue(aloneTimid > 0);
        assertTrue(oneTimid <= 0, "timid stray holds back when it already sees one asking");
    }

    @Test void strayStylesSplitByCharacter() {
        var bold = new Temperament(55, 65, 85, 60, 50);
        var insolent = new Temperament(45, 20, 88, 25, 20);
        var timidAsk = new Temperament(50, 75, 42, 70, 60);
        var kindTimid = new Temperament(50, 88, 18, 78, 60);

        assertEquals(StrayStyle.PESTER, strayStyle(bold, .85, .20, 0));
        assertEquals(StrayStyle.PESTER, strayStyle(insolent, .45, .30, .80));
        assertEquals(StrayStyle.TIMID, strayStyle(timidAsk, .80, .30, 0));
        assertEquals(StrayStyle.HESITATE, strayStyle(kindTimid, .82, .62, 0));

        assertTrue(pesterStand(.9) < timidStand(.4, .7));
        assertTrue(timidStand(.4, .7) < hesitateStop(.7, .6, .2));
        assertTrue(askPatience(StrayStyle.PESTER, bold) > askPatience(StrayStyle.HESITATE, kindTimid));
    }

    @Test void refusalReactionAndCooldownScaleByCharacterAndSeverity() {
        var cocky = new Temperament(45, 18, 88, 22, 18);
        var timid = new Temperament(55, 65, 18, 70, 55);
        var gentle = new Temperament(50, 85, 50, 80, 75);

        assertEquals(RefusalReaction.CURSE, refusalReaction(Refusal.PUSHED_AWAY, cocky, .85));
        assertEquals(RefusalReaction.CURSE, refusalReaction(Refusal.WALKED_AWAY, cocky, .85));
        assertEquals(RefusalReaction.SLINK, refusalReaction(Refusal.PUSHED_AWAY, timid, 0));
        assertEquals(RefusalReaction.DROOP, refusalReaction(Refusal.WALKED_AWAY, gentle, 0));
        assertNotEquals(RefusalReaction.CURSE, refusalReaction(Refusal.STRUCK, cocky, .85));

        int walked = refusalCooldown(Refusal.WALKED_AWAY, gentle);
        int pushed = refusalCooldown(Refusal.PUSHED_AWAY, gentle);
        int struck = refusalCooldown(Refusal.STRUCK, gentle);
        assertTrue(walked < pushed && pushed < struck);
        assertTrue(walked >= 16000 && struck <= 42000);
        assertTrue(refusalCooldown(Refusal.WALKED_AWAY, timid) > refusalCooldown(Refusal.WALKED_AWAY, cocky));
    }

    @Test void comfortIsRareInnocentKindAndRespectsHarmAndOwnerDread() {
        var innocentKind = new Temperament(30, 88, 65, 75, 65);
        var cold = new Temperament(30, 20, 65, 30, 30);
        var cocky = new Temperament(30, 50, 85, 40, 20);
        var cleverKind = new Temperament(88, 82, 55, 70, 75);

        assertTrue(comfortEligible(innocentKind, Disposition.Group.STRAY, .25, false, false, 0));
        assertTrue(comfortEligible(innocentKind, Disposition.Group.OWNED, .10, false, true, .05));
        assertFalse(comfortEligible(innocentKind, Disposition.Group.STRAY, .25, true, false, 0), "harmed never comforts");
        assertFalse(comfortEligible(innocentKind, Disposition.Group.OWNED, .10, false, true, .50), "dreaded owner never comforted");
        assertFalse(comfortEligible(cold, Disposition.Group.STRAY, .20, false, false, 0));
        assertFalse(comfortEligible(cocky, Disposition.Group.STRAY, .20, false, false, 0));
        assertTrue(comfortTendency(innocentKind, Disposition.Group.STRAY, .25, false, false, 0)
                > comfortTendency(cleverKind, Disposition.Group.STRAY, .25, false, false, 0));
        assertTrue(playerTired(.55f, 20));
        assertTrue(playerTired(1.0f, 8));
        assertFalse(playerTired(.85f, 18));
        // Blow/squeeze/scold of yukkuri blocks comfort; falling/fire lowers health (tired, never angry); non-yukkuri combat gives angry.
        assertNull(comfortReason(true, true, .30f, 4), "saw mistreatment of yukkuri never comforts");
        assertNull(comfortReason(true, false, .30f, 20));
        assertEquals("player_angry", comfortReason(false, true, 1.0f, 20));
        assertEquals("player_tired", comfortReason(false, false, .50f, 20), "hurt from fall/fire counts as tired, not angry");
        assertNull(comfortReason(false, false, .85f, 18));
        assertTrue(comfortStayTicks(new Temperament(40, 80, 50, 90, 85)) > comfortStayTicks(new Temperament(40, 80, 50, 25, 25)));

        // Population check: only a minority qualify (strays > wild; pets highest).
        YukkuriVariant[] species = {
            YukkuriVariant.REIMU, YukkuriVariant.MARISA, YukkuriVariant.ALICE, YukkuriVariant.CHEN,
            YukkuriVariant.PATCHOULI, YukkuriVariant.MYON, YukkuriVariant.REMILIA, YukkuriVariant.FLANDRE
        };
        int wildOk = 0, strayOk = 0, ownedOk = 0;
        for (int i = 0; i < 400; i++) {
            var v = species[i % species.length];
            var id = new UUID(0x1228_0000_0000_0000L + i, 0xBEEF_0000L + i * 17L);
            var bp = YukkuriPersonality.BirthProfile.wild(id, v, false, SubspeciesLife.Kind.NORMAL);
            var t = new Temperament(bp.intelligence(), bp.friendliness(), bp.boldness(), bp.attachment(), bp.selfControl());
            var st = SpeciesTraits.of(v);
            var lean = Disposition.SpeciesLean.of(st.provoke(), st.bullied(), st.affection(), st.might(), st.chore());
            if (comfortEligible(t, Disposition.Group.WILD,
                    Disposition.strangerGuard(in(t, Disposition.Group.WILD, lean)), false, false, 0)) wildOk++;
            if (comfortEligible(t, Disposition.Group.STRAY,
                    Disposition.strangerGuard(in(t, Disposition.Group.STRAY, lean)), false, false, 0)) strayOk++;
            if (comfortEligible(t, Disposition.Group.OWNED,
                    Disposition.strangerGuard(in(t, Disposition.Group.OWNED, lean)), false, true, 0)) ownedOk++;
        }
        System.out.println("COMFORT400 wild=" + wildOk + " stray=" + strayOk + " owned=" + ownedOk);
        assertTrue(wildOk <= 20, "wild comfort must stay rare: " + wildOk);
        assertTrue(strayOk >= 8 && strayOk <= 80, "stray comfort is a minority: " + strayOk);
        assertTrue(ownedOk > strayOk && ownedOk <= 140, "owned pets comfort more often than strays, still a minority: " + ownedOk);
    }

    private static Disposition.Inputs in(Temperament t, Disposition.Group g, Disposition.SpeciesLean lean) {
        return new Disposition.Inputs(t, g, lean, 1.0, 0, 0, false, false, 50, 0, 1.0,
                g == Disposition.Group.OWNED ? .5 : 0, 0, Disposition.Target.PERSON, false);
    }
}
