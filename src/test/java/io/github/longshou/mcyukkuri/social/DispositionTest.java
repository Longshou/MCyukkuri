package io.github.longshou.mcyukkuri.social;

import org.junit.jupiter.api.Test;

import static io.github.longshou.mcyukkuri.social.Disposition.*;
import static org.junit.jupiter.api.Assertions.*;

class DispositionTest {
    private static Inputs base(Temperament t, Group group) {
        return new Inputs(t, group, SpeciesLean.NEUTRAL, 1.0, 0, 0, false, false, 50, 0, 1.0, 0, 0, Target.PERSON, false);
    }

    private static Inputs with(Inputs in, SpeciesLean species, double grown, int closeness, int fear,
                               boolean harmedSelf, boolean harmedKin, Target target, boolean tool) {
        return new Inputs(in.temperament(), in.group(), species, grown, closeness, fear,
                harmedSelf, harmedKin, in.esteem(), in.unease(), in.healthRatio(), in.ownerTie(), in.ownerDread(), target, tool);
    }

    @Test void orderingAcrossIdentityAndCharacterArchetypes() {
        var friendlyCurious = base(new Temperament(75, 85, 75, 65, 60), Group.STRAY);
        var ownedPolite = base(new Temperament(65, 75, 50, 70, 80), Group.OWNED);
        var wildTimid = base(new Temperament(50, 50, 15, 50, 50), Group.WILD);
        var wildCocky = base(new Temperament(40, 20, 90, 20, 20), Group.WILD);
        var wildClever = base(new Temperament(92, 50, 55, 45, 70), Group.WILD);
        var slave = base(new Temperament(50, 50, 80, 50, 20), Group.SLAVE);

        var aCurious = reckon(friendlyCurious);
        var aOwned = reckon(ownedPolite);
        var aWildTimid = reckon(wildTimid);
        var aCocky = reckon(wildCocky);
        var aClever = reckon(wildClever);
        var aSlave = reckon(slave);

        assertTrue(aWildTimid.guard() > aCurious.guard(), "wild timid is more guarded than friendly curious stray");
        assertTrue(aWildTimid.guard() > aOwned.guard(), "wild timid is more guarded than owned polite");
        assertTrue(aClever.guard() > reckon(base(new Temperament(30, 50, 55, 45, 70), Group.WILD)).guard(),
                "clever body stays more guarded than a duller peer with the same other traits");
        assertTrue(aCocky.stance() > aOwned.stance(), "wild cocky looks down more than owned polite");
        assertTrue(aCocky.stance() > aCurious.stance(), "wild cocky looks down more than friendly curious");
        assertTrue(aOwned.stance() < 0 && aCurious.stance() < 0, "owned and friendly curious welcome people");
        assertTrue(aSlave.stance() < 0, "slave never looks down on others");

        assertEquals(Tone.WELCOMING, tone(aCurious, friendlyCurious, false, false, false));
        assertEquals(Tone.POLITE, tone(aOwned, ownedPolite, false, false, false));
        assertEquals(Tone.INSOLENT, tone(aCocky, wildCocky, false, false, false));
        assertEquals(Tone.CAREFUL, tone(aClever, wildClever, false, false, false));
        assertEquals(Tone.TIMID, tone(aWildTimid, wildTimid, false, false, false));
        assertEquals(Tone.TIMID, tone(aSlave, slave, false, false, false));
        // Rage onset/peak marks EmotionCourse.subdued()=true; a defiant raging body stays insolent/proud instead of turning timid.
        var struckCocky = with(wildCocky, SpeciesLean.NEUTRAL, 1.0, -20, 14, true, false, Target.PERSON, false);
        var aStruckCocky = reckon(struckCocky);
        assertTrue(aStruckCocky.guard() >= .75, "disliked struck wild body has high guard");
        assertEquals(Tone.INSOLENT, tone(aStruckCocky, struckCocky, true, false, true));
        assertEquals(Tone.CAREFUL, tone(aStruckCocky, struckCocky, false, false, false));
        var boldStray = base(new Temperament(50, 50, 70, 50, 60), Group.STRAY);
        assertEquals(Tone.PROUD, tone(reckon(boldStray), boldStray, true, false, true));
        assertEquals(Tone.TIMID, tone(aCocky, wildCocky, false, false, true));
        assertEquals(Tone.TIMID, tone(aSlave, slave, true, false, true));
    }

    @Test void wildWarmsSlowerAndHistoryAndAgeAndSpeciesLeanOrder() {
        var t = new Temperament(55, 55, 55, 50, 55);
        var wild = base(t, Group.WILD);
        var stray = base(t, Group.STRAY);

        assertTrue(settlingFactor(Group.WILD) > settlingFactor(Group.STRAY));
        assertTrue(settlingFactor(Group.STRAY) > settlingFactor(Group.OWNED));

        var wildClose8 = reckon(with(wild, SpeciesLean.NEUTRAL, 1.0, 8, 0, false, false, Target.PERSON, false));
        var strayClose8 = reckon(with(stray, SpeciesLean.NEUTRAL, 1.0, 8, 0, false, false, Target.PERSON, false));
        assertTrue(wildClose8.guard() > strayClose8.guard(), "wild stays guarded longer as closeness rises");

        var hurtSelf = reckon(with(stray, SpeciesLean.NEUTRAL, 1.0, 10, 0, true, false, Target.PERSON, false));
        var hurtKin = reckon(with(stray, SpeciesLean.NEUTRAL, 1.0, 10, 0, false, true, Target.PERSON, false));
        var calm = reckon(with(stray, SpeciesLean.NEUTRAL, 1.0, 10, 0, false, false, Target.PERSON, false));
        assertTrue(hurtSelf.guard() > hurtKin.guard() && hurtKin.guard() > calm.guard());
        assertEquals(Tone.CAREFUL, tone(hurtSelf, with(stray, SpeciesLean.NEUTRAL, 1.0, 10, 0, true, false, Target.PERSON, false), false, false, false));

        var baby = reckon(with(wild, SpeciesLean.NEUTRAL, 0.0, 0, 0, false, false, Target.PERSON, false));
        var adult = reckon(with(wild, SpeciesLean.NEUTRAL, 1.0, 0, 0, false, false, Target.PERSON, false));
        assertTrue(baby.guard() > adult.guard());

        var marisaLean = SpeciesLean.of(1.5f, 1.0f, 1.0f, 1.1f, 0.9f);
        var reimuLean = SpeciesLean.of(1.0f, 1.0f, 1.3f, 1.0f, 0.8f);
        var cockyBase = base(new Temperament(50, 30, 80, 30, 30), Group.WILD);
        assertTrue(reckon(with(cockyBase, marisaLean, 1.0, 0, 0, false, false, Target.PERSON, false)).stance()
                > reckon(with(cockyBase, reimuLean, 1.0, 0, 0, false, false, Target.PERSON, false)).stance());
        // Species lean never overrides personality.
        var gentleMarisa = reckon(with(base(new Temperament(60, 90, 50, 80, 80), Group.OWNED), marisaLean, 1.0, 0, 0, false, false, Target.PERSON, false));
        var harshReimu = reckon(with(base(new Temperament(40, 15, 90, 20, 20), Group.WILD), reimuLean, 1.0, 0, 0, false, false, Target.PERSON, false));
        assertTrue(harshReimu.stance() > gentleMarisa.stance());
    }

    @Test void peerStrangerBaselineAndToolGuard() {
        var t = new Temperament(50, 50, 50, 50, 50);
        var peerWild = reckon(with(base(t, Group.WILD), SpeciesLean.NEUTRAL, 1.0, 0, 0, false, false, Target.PEER, false));
        var peerKnown = reckon(with(base(t, Group.WILD), SpeciesLean.NEUTRAL, 1.0, 16, 0, false, false, Target.PEER, false));
        var humanWild = reckon(base(t, Group.WILD));
        assertTrue(peerWild.guard() > peerKnown.guard(), "unknown wild peer is more guarded than known peer");
        assertTrue(peerWild.guard() < humanWild.guard() && peerWild.guard() < .40, "peer stranger baseline stays below retreat threshold");

        var plain = reckon(with(base(t, Group.STRAY), SpeciesLean.NEUTRAL, 1.0, 10, 0, false, false, Target.THING, false));
        var tool = reckon(with(base(t, Group.STRAY), SpeciesLean.NEUTRAL, 1.0, 10, 0, false, false, Target.THING, true));
        assertTrue(tool.guard() > plain.guard());

        // A predator is never met with welcoming/polite peer calm even on first sight (fear=0); an angry fighter still keeps proud/insolent.
        var friendly = new Temperament(55, 85, 70, 65, 60);
        var predInput = with(base(friendly, Group.STRAY), SpeciesLean.NEUTRAL, 1.0, 0, 0, false, false, Target.PREDATOR, false);
        var predAnswer = reckon(predInput);
        assertTrue(predAnswer.guard() >= .75, "predator carries high guard even before any blow");
        assertEquals(Tone.TIMID, tone(predAnswer, predInput, false, false, false));
        assertEquals(Tone.PROUD, tone(predAnswer, predInput, true, false, true));
        var clever = new Temperament(90, 60, 55, 50, 70);
        var predClever = with(base(clever, Group.OWNED), SpeciesLean.NEUTRAL, 1.0, 0, 0, false, false, Target.PREDATOR, false);
        assertEquals(Tone.CAREFUL, tone(reckon(predClever), predClever, false, false, false));
    }

    @Test void walkIsNotRushWhileSprintAndLungeAreAndPersonAttackMatchesSpec() {
        assertFalse(isRush(4.3, 4.3));
        assertFalse(isRush(4.3, 0.0));
        assertEquals(0.0, rushWariness(4.3, 4.3, 3.0));
        assertEquals(0.0, rushWariness(4.3, 0.0, 3.0));
        assertTrue(isRush(5.6, 5.6));
        assertTrue(rushWariness(5.6, 5.6, 3.0) > .5);
        assertTrue(isRush(4.75, 0.4));
        assertTrue(rushWariness(4.75, 0.4, 3.0) > .4);
        assertFalse(isApproachRush(4.3, 0.0, 4.3));
        assertTrue(isApproachRush(4.47, 0.0, 5.6));
        assertTrue(rushWariness(4.47, 0.0, 5.3, 5.6) > .1);
        assertFalse(isApproachRush(0.5, 0.0, 5.6));

        assertEquals(0.5f, PersonAttack.DAMAGE);
        int impulsive = PersonAttack.cooldownTicks(new Temperament(50, 30, 90, 30, 10));
        int patient = PersonAttack.cooldownTicks(new Temperament(50, 70, 20, 70, 90));
        assertTrue(impulsive < patient);
        assertTrue(impulsive >= 45 && patient <= 75);
    }

    @Test void contactWishIsSeparateFromWarinessAndOrdersByKindnessLonelinessAndHistory() {
        var kindBold = base(new Temperament(65, 88, 82, 70, 60), Group.WILD);
        var kindTimid = base(new Temperament(50, 88, 18, 78, 60), Group.WILD);
        var coldTimid = base(new Temperament(50, 18, 18, 20, 50), Group.WILD);
        var kindTimidStray = base(new Temperament(50, 88, 18, 78, 60), Group.STRAY);

        // Wariness stays high for timid wild ones regardless of kindness.
        assertTrue(strangerGuard(kindTimid) >= .85, "kind timid wild still stays very wary");
        // Yet contactWish separates kind timid from cold timid (wanting contact vs coldness).
        assertTrue(contactWish(kindTimid, 0, 0, 0) > contactWish(coldTimid, 0, 0, 0) + .35);
        assertTrue(contactWish(kindBold, 0, 0, 0) > contactWish(kindTimid, 0, 0, 0));
        // Stray loneliness lifts wish; kin kindness lifts wish; harm and wary rumours drop it.
        assertTrue(contactWish(kindTimidStray, .7, 0, 0) > contactWish(kindTimidStray, 0, 0, 0));
        assertTrue(contactWish(kindTimidStray, 0, .8, 0) > contactWish(kindTimidStray, 0, 0, 0));
        assertTrue(contactWish(kindTimidStray, 0, 0, .8) < contactWish(kindTimidStray, 0, 0, 0));
        var harmed = with(kindBold, SpeciesLean.NEUTRAL, 1.0, 0, 0, true, false, Target.PERSON, false);
        assertTrue(contactWish(harmed, 0, 0, 0) < contactWish(kindBold, 0, 0, 0) - .40);
        // Non-person targets produce 0 contact wish.
        assertEquals(0.0, contactWish(with(kindBold, SpeciesLean.NEUTRAL, 1.0, 0, 0, false, false, Target.PEER, false), 0, 0, 0));
    }
}
