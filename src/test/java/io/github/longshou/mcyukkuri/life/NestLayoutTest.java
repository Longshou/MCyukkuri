package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.motor.geom.FloorShape;
import io.github.longshou.mcyukkuri.motor.geom.FlightCourse;
import io.github.longshou.mcyukkuri.motor.geom.OccupancyMath;
import io.github.longshou.mcyukkuri.motor.geom.SeparationStep;
import io.github.longshou.mcyukkuri.motor.geom.SeparationStep.Turn;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NestLayoutTest {
    private static final double HALF=14.6/16, ARRIVAL=.02;
    private final LinkedHashMap<UUID,NestLayout.Place> occupants=new LinkedHashMap<>();
    private final FloorShape floor=new FloorShape.RoundedRect(HALF,8/16.);

    private NestLayout.Place admit(int member,double scale){
        var id=new UUID(0,member);
        var body=new NestLayout.Place(0,0,(float)(.8*scale),.6875*scale);
        var spot=NestLayout.choose(id,body,HALF,occupants,p->occupancy(p)==OccupancyMath.Result.INSIDE_SUPPORTED,false,false,ARRIVAL);
        if(spot!=null)occupants.put(id,spot);
        return spot;
    }

    @Test void aFamilyFitsWithRealClearanceAndAnOverfullBedKeepsItsLayout(){
        for(int i=0;i<6;i++)assertNotNull(admit(i,i<2?.88:.20));
        for(var a:occupants.values())for(var b:occupants.values())if(a!=b)assertTrue(a.gap(b)>=2*ARRIVAL);
        var before=new LinkedHashMap<>(occupants);
        assertNull(admit(6,1.8));
        assertEquals(before,occupants);
    }

    /** What a place must offer: the whole footprint inside from anywhere within the arrival tolerance. */
    private boolean takes(NestLayout.Place p){
        return OccupancyMath.classify(p.x(),p.z(),0,p.width()/2+2*ARRIVAL,floor,0,0,true)==OccupancyMath.Result.INSIDE_SUPPORTED;
    }

    private static NestLayout.Place body(double scale,double x,double z){return new NestLayout.Place(x,z,(float)(.8*scale),.6875*scale);}

    private Map<UUID,NestLayout.Place> reseat(int member,NestLayout.Place at,Map<UUID,NestLayout.Place> lying,Map<UUID,NestLayout.Place> standing,boolean squeeze){
        var plan=NestLayout.reseat(new UUID(0,member),at,HALF,occupants,lying,standing,(id,p)->takes(p),squeeze?NestLayout.Fit.SQUEEZE:NestLayout.Fit.CONSIDERATE,squeeze,ARRIVAL);
        if(plan!=null)for(var a:plan.entrySet())for(var b:plan.entrySet())if(!a.getKey().equals(b.getKey()))
            assertTrue(a.getValue().gap(b.getValue())>=2*ARRIVAL,a+" "+b);
        return plan;
    }

    @Test void aParentShutOffFromItsPlaceByAYoungOnesTakesTheNearestAndEveryOneKeepsAPlace(){
        // night_sleep: the mother's place lay behind the young one, whose own lay behind her.
        occupants.put(new UUID(0,0),body(.88,-.30,.33));
        occupants.put(new UUID(0,1),body(.38,-.64,-.58));
        occupants.put(new UUID(0,2),body(.38,.64,.58));
        var mother=body(.88,-.11,.14);
        var plan=reseat(0,mother,Map.of(),Map.of(new UUID(0,1),body(.38,-.53,.66)),false);
        assertNotNull(plan);
        assertEquals(occupants.keySet(),plan.keySet());
        var spot=plan.get(new UUID(0,0));
        assertTrue(Math.hypot(spot.x()-mother.x(),spot.z()-mother.z())<.45,spot.toString());
        assertTrue(spot.gap(body(.38,-.53,.66))>=2*ARRIVAL);
    }

    @Test void twoYoungOnesInEachOthersWaySettleWhereTheyAre(){
        occupants.put(new UUID(0,0),body(.88,.4,0));
        occupants.put(new UUID(0,1),body(.2,-.7,-.5));
        occupants.put(new UUID(0,2),body(.2,-.7,.5));
        var plan=reseat(1,body(.2,-.7,.2),Map.of(),Map.of(new UUID(0,2),body(.2,-.7,0),new UUID(0,0),body(.88,.4,0)),false);
        assertNotNull(plan);
        assertTrue(plan.get(new UUID(0,1)).z()>0,plan.toString());
        assertEquals(3,plan.size());
    }

    @Test void onlyABodyAlreadyInTheHollowTakesThePlaceOfOneThatIsNot(){
        occupants.put(new UUID(0,1),body(1.2,-.3,-.3));
        var inside=body(1.2,.2,.2);
        assertNull(reseat(0,inside,Map.of(),Map.of(),false));
        var plan=reseat(0,inside,Map.of(),Map.of(),true);
        assertEquals(java.util.Set.of(new UUID(0,0)),plan.keySet());
        assertNull(reseat(0,inside,Map.of(new UUID(0,1),body(1.2,-.3,-.3)),Map.of(),true));
    }

    @Test void aNewPlaceDoesNotShutAStandingOneOffUnlessTheBodyHasToSqueezeIn(){
        // den_mold_keep: the father stood in the baby's corner, and the baby lay down across his way to his own.
        occupants.put(new UUID(0,0),body(.88,-.51,-.45));
        occupants.put(new UUID(0,1),body(.18,.64,-.73));
        var baby=body(.18,.42,-.6);
        var lying=Map.of(new UUID(0,2),body(.88,.36,.48));
        var father=Map.of(new UUID(0,0),body(.88,.87,-1.02));
        var plan=reseat(1,baby,lying,father,false);
        assertTrue(plan==null||clearWay(father.get(new UUID(0,0)),plan.get(new UUID(0,0)),plan.get(new UUID(0,1))),String.valueOf(plan));
        assertNotNull(reseat(1,baby,lying,father,true));
    }

    private static boolean clearWay(NestLayout.Place from,NestLayout.Place to,NestLayout.Place other){
        for(int i=0;i<=40;i++)if(from.at(from.x()+(to.x()-from.x())*i/40,from.z()+(to.z()-from.z())*i/40).apart(other)<-1e-6)return false;
        return true;
    }

    @Test void realWidthCanFillTheLargePadAlone(){
        assertNotNull(admit(0,1.8));
        assertNull(admit(1,1.8));
    }

    private Integer bedAtFeet(Integer assigned, NestLayout.Place feet) {
        return OccupancyMath.touchesBedding(feet.x(), feet.z(), 0, feet.width()/2+ARRIVAL, floor, 0, 0) ? assigned : null;
    }

    private OccupancyMath.Result occupancy(NestLayout.Place feet) {
        return OccupancyMath.classify(feet.x(),feet.z(),0,feet.width()/2+ARRIVAL,floor,0,0,true);
    }

    private final class Walker {
        final NestLayout.Place stand;
        final int id;
        final SeparationStep separation = new SeparationStep();
        NestLayout.Place feet;
        Integer bed = 1;
        boolean walking, sleeping, pressed;

        Walker(int id, NestLayout.Place stand, double x, double z, boolean walking) {
            this.id = id;
            this.stand = stand;
            this.feet = stand.at(x,z);
            this.walking = walking;
        }

        float distance() {
            if (sleeping) return NestLayout.SETTLED;
            double dx = stand.x()-feet.x(), dz = stand.z()-feet.z();
            return walking ? (float)(dx*dx + dz*dz) : NestLayout.INACTIVE;
        }

        Turn turn(Walker peer) {
            var own = bedAtFeet(bed,feet);
            return own != null && own.equals(bedAtFeet(peer.bed,peer.feet))
                    ? NestLayout.turn(distance(),peer.distance(),Integer.compare(id,peer.id)) : Turn.ORDINARY;
        }

        void tick(Walker peer) {
            var turn = turn(peer);
            double dx = stand.x()-feet.x(), dz = stand.z()-feet.z();
            double length = Math.hypot(dx,dz), scale = length > .03 ? .03/length : 1;
            var wanted = walking && turn != Turn.WAIT ? new Vec(dx*scale,0,dz*scale) : Vec.ZERO;
            double x = feet.x()-peer.feet.x(), z = feet.z()-peer.feet.z();
            double width = (feet.width()+peer.feet.width())*.5;
            boolean touching = !SeparationStep.clear(x,z,turn.clearance(width,pressed),wanted.x(),wanted.z());
            var step = separation.step(turn,x,z,width,pressed,Integer.compare(id,peer.id),1,wanted,
                    v -> Math.max(Math.abs(x+v.x()),Math.abs(z+v.z())) >= width
                            || FlightCourse.clearsNeighbour(Math.max(Math.abs(x),Math.abs(z))<width,x,z,v.x(),v.z()));
            pressed = touching;
            feet = feet.at(feet.x()+step.x(),feet.z()+step.z());
            if (walking && feet.equals(stand)) {
                sleeping = true;
                walking = false;
            }
        }

        double clearance(Walker peer) {
            return Math.max(Math.abs(feet.x()-peer.feet.x()),Math.abs(feet.z()-peer.feet.z()))
                    -(feet.width()+peer.feet.width())*.5;
        }
    }

    @Test void bothAwakeResidentsBoardInOrderWithoutCrossingEachOthersBoxes() {
        // DN-12, two awake entrants at t=4908. Repeat in both entity tick orders.
        for (boolean leaderTicksFirst : new boolean[]{true,false}) {
            var mother = new Walker(0,admit(0,.88),.085087,.587615,true);
            var father = new Walker(1,admit(1,.88),-.630073,-.099507,true);
            replayEntry(mother,father,leaderTicksFirst);
        }
    }

    private void replayEntry(Walker first, Walker second, boolean leaderTicksFirst) {
        assertEquals(Turn.PASS,first.turn(second));
        assertEquals(Turn.WAIT,second.turn(first));
        int firstArrival = -1, secondArrival = -1;
        var a = leaderTicksFirst ? first : second;
        var b = leaderTicksFirst ? second : first;
        for (int tick=0;tick<200;tick++) {
            a.tick(b);
            assertTrue(first.clearance(second)>=0,"overlap after first move at "+tick);
            b.tick(a);
            assertTrue(first.clearance(second)>=0,"overlap after second move at "+tick);
            if (first.sleeping && firstArrival<0) firstArrival=tick;
            if (second.sleeping && secondArrival<0) secondArrival=tick;
        }
        assertTrue(firstArrival>=0 && firstArrival<secondArrival, "arrivals "+firstArrival+", "+secondArrival+" feet "+first.feet+", "+second.feet);
        assertEquals(first.stand,first.feet);
        assertEquals(second.stand,second.feet);
        assertEquals(OccupancyMath.Result.INSIDE_SUPPORTED,occupancy(first.feet));
        assertEquals(OccupancyMath.Result.INSIDE_SUPPORTED,occupancy(second.feet));
        assertTrue(first.feet.gap(second.feet)>=2*ARRIVAL);
    }

    @Test void anEntrantPassesTheSettlingFatherWithoutMovingHim() {
        var mother = new Walker(0,admit(0,.88),.066507,1.215741,true); // DN-12 t=4373, before the boxes crossed.
        var stand = admit(1,.88);
        var father = new Walker(1,stand,stand.x(),stand.z(),false);
        father.sleeping = true;
        for (int tick=0;tick<200;tick++) {
            mother.tick(father);
            father.tick(mother);
            assertTrue(father.clearance(mother)>=0);
            assertEquals(stand,father.feet);
        }
        assertEquals(mother.stand,mother.feet);
    }

    @Test void aBoarderWaitingAcrossTheLeadersStandMakesRoom() {
        var a = new Walker(0,admit(0,.88),-.48,.26,true);
        var b = new Walker(1,admit(1,.88),a.stand.x(),a.stand.z(),true);
        replayEntry(a,b,true);
    }

    @Test void idleResidentsSeparateOnTheShopRimAndStayApart() {
        // SP-01 t=7330, relative to the occupied bed. Both 0.16-wide bodies have zero horizontal velocity.
        var baby = new NestLayout.Place(0,0,.16f,.1375);
        var a = new Walker(0,baby,.020215,-.570515,false);
        var b = new Walker(1,baby,-.102284,-.547033,false);
        assertEquals(1,bedAtFeet(a.bed,a.feet));
        assertEquals(1,bedAtFeet(b.bed,b.feet));
        assertEquals(Turn.ORDINARY,a.turn(b));
        assertTrue(a.clearance(b)<0);
        for (int tick=0;tick<578;tick++) {
            a.tick(b);
            b.tick(a);
            assertTrue(a.clearance(b)>=0);
        }
    }

    @Test void aSleeperKeepsItsStandAndOnlyItsOwnBedGrantsPriority() {
        var a = new Walker(0,admit(0,.88),.085087,.587615,true);
        var b = new Walker(1,admit(1,.88),-.630073,-.099507,false);
        assertEquals(Turn.PASS,a.turn(b));
        assertEquals(Turn.YIELD,b.turn(a));
        b.bed = 2;
        assertEquals(Turn.ORDINARY,a.turn(b));
        b.bed = null;
        assertEquals(Turn.ORDINARY,b.turn(a));
        b.feet = b.feet.at(a.feet.x()+.68,a.feet.z());
        double before = a.clearance(b);
        b.tick(a);
        assertTrue(a.clearance(b)>before);
        b.bed = 1;
        b.feet = b.stand;
        b.sleeping = true;
        a.feet = a.feet.at(b.feet.x()-.68,b.feet.z());
        b.tick(a);
        assertEquals(b.stand,b.feet);
        assertEquals(Turn.AROUND,a.turn(b));
        assertEquals(Turn.PASS,NestLayout.turn(.5f,.5f,-1));
        assertEquals(Turn.WAIT,NestLayout.turn(.5f,.5f,1));
    }

    @Test void theBedReleasesResidentsBeyondItsRimOrOnAnotherFloor() {
        var baby=admit(0,.18);
        assertNull(bedAtFeet(1,baby.at(1.4,0)));
        assertFalse(OccupancyMath.touchesBedding(0,0,1,baby.width()/2+ARRIVAL,floor,0,.2));
        assertFalse(OccupancyMath.touchesBedding(0,0,-1,baby.width()/2+ARRIVAL,floor,0,.2));
    }

    @Test void aNewcomerCannotMoveAnExistingResidentEvenIfRepackingWouldMakeRoom() {
        var resident=new UUID(0,0);
        var place=new NestLayout.Place(0,0,.7f,.58);
        occupants.put(resident,place);
        assertNull(admit(1,.88));
        assertEquals(place,occupants.get(resident));
        assertNull(NestLayout.choose(resident,place,HALF,occupants,p->p.x()!=0,true,false,ARRIVAL));
        assertEquals(place,occupants.get(resident));
    }

    // -- wp-aerie-block: the predator aerie's real Bed (NestResting.PREDATOR_AERIE), not the pet/wild-nest LARGE bed. --
    private static final double AERIE_HALF=NestResting.PREDATOR_AERIE.levelHalf();
    private static final FloorShape AERIE_FLOOR=NestResting.PREDATOR_AERIE.floor();
    private final LinkedHashMap<UUID,NestLayout.Place> aerie=new LinkedHashMap<>();

    private OccupancyMath.Result aerieOccupancy(NestLayout.Place feet) {
        return OccupancyMath.classify(feet.x(),feet.z(),0,feet.width()/2+ARRIVAL,AERIE_FLOOR,0,0,true);
    }

    // Mirrors CareBlockEntity's AERIE_ADULT_HALF/AERIE_YOUNG_HALF/AERIE_ADULT_SIDE/AERIE_YOUNG_SIDE/aerieReservedSeats
    // (kept as plain values, not references to CareBlockEntity: that class extends BlockEntity, so even naming it
    // from a test would need the full game classpath to resolve its supertype, which the pure-Java test runner does
    // not have -- see the deleted CareBlockEntityPadTopTest attempt). AERIE_ADULT_SIDE is the same real max reach a
    // lone canonical .80 adult already finds on this floor; AERIE_YOUNG_SIDE is the least a young can sit off-axis
    // from a side seat and still clear a canonical adult there -- neither is a separately chosen number.
    private static final double AERIE_ADULT_HALF=.40,AERIE_YOUNG_HALF=.20;
    private static final double AERIE_ADULT_SIDE=AERIE_HALF-AERIE_ADULT_HALF-ARRIVAL;
    private static final double AERIE_YOUNG_SIDE=AERIE_ADULT_HALF+AERIE_YOUNG_HALF+2*ARRIVAL+1/64.0;
    private static final UUID AERIE_SEAT_A=new UUID(1,-1001),AERIE_SEAT_B=new UUID(1,-1002);

    /** {@code width}: real collision width (adult .80, full-term mother 1.17, red .40, juvenile .55/.72, docs/features).
     *  Reach is HeadTop.reach's bare-head case ({@code width/2}): a sleeping family is not wearing hats. {@code centre}
     *  mirrors CareBlockEntity.prefersCentre, passed straight to NestLayout.choose. {@code reserved} mirrors
     *  CareBlockEntity.supportedPlace's class-based reservation: a dependent young (centre=true) searches against
     *  two fixed adult-sized placeholders on the X axis, an ordinary adult (centre=false) searches against two fixed
     *  young-sized placeholders on the Z axis, and an expecting mother passes reserved=false to search the real
     *  occupant map untouched (her designed overflow of the father is unaffected). */
    private NestLayout.Place admitAerie(int member,double width,boolean centre,boolean reserved){
        return admitAerie(member,width,width/2,centre,reserved);
    }

    private NestLayout.Place admitAerie(int member,double width,double reach,boolean centre,boolean reserved){
        var id=new UUID(1,member);
        var body=new NestLayout.Place(0,0,(float)width,reach);
        Predicate<NestLayout.Place> supported=p->aerieOccupancy(p)==OccupancyMath.Result.INSIDE_SUPPORTED;
        Map<UUID,NestLayout.Place> places=aerie;
        if(reserved){
            places=new LinkedHashMap<>(aerie);
            if(centre){
                var adult=new NestLayout.Place(0,0,(float)(2*AERIE_ADULT_HALF),AERIE_ADULT_HALF);
                places.put(AERIE_SEAT_A,adult.at(AERIE_ADULT_SIDE,0));
                places.put(AERIE_SEAT_B,adult.at(-AERIE_ADULT_SIDE,0));
            } else {
                var youngBody=new NestLayout.Place(0,0,(float)(2*AERIE_YOUNG_HALF),AERIE_YOUNG_HALF);
                places.put(AERIE_SEAT_A,youngBody.at(0,AERIE_YOUNG_SIDE));
                places.put(AERIE_SEAT_B,youngBody.at(0,-AERIE_YOUNG_SIDE));
            }
        }
        var spot=NestLayout.choose(id,body,AERIE_HALF,places,supported,false,centre,ARRIVAL);
        if(spot!=null)aerie.put(id,spot);
        return spot;
    }

    private static List<List<Integer>> permutationsOf(int n){
        var out=new ArrayList<List<Integer>>();
        var all=new ArrayList<Integer>();for(int i=0;i<n;i++)all.add(i);
        permute(new ArrayList<>(),all,out);
        return out;
    }
    private static void permute(List<Integer> prefix,List<Integer> remaining,List<List<Integer>> out){
        if(remaining.isEmpty()){out.add(List.copyOf(prefix));return;}
        for(int i=0;i<remaining.size();i++){
            var next=new ArrayList<>(remaining);var picked=next.remove(i);
            prefix.add(picked);permute(prefix,next,out);prefix.remove(prefix.size()-1);
        }
    }

    /**
     * Ground truth for design 3.3's capacity claims, pinned on the real Bed and {@link NestLayout#choose}. User 12-07
     * replaced "most free space" seating with body-class seating (CareBlockEntity.prefersCentre): an expecting mother,
     * or any dependent young, prefers the true centre; an ordinary adult does not, so the existing "most free space"
     * rule naturally pushes the two adults to the floor's two opposite sides around the centred young. {@code centre}
     * below mirrors {@code prefersCentre} for each role (adults false, young/expecting true), on the enlarged
     * {@code NestResting.PREDATOR_AERIE} (16.0u, matching the promoted mesh's own interior clear radius).
     */
    @Test void aFullTermMotherAloneFitsCentred(){
        var spot=admitAerie(0,1.17,true,false);
        assertNotNull(spot);
        assertEquals(0,spot.x(),1e-9);
        assertEquals(0,spot.z(),1e-9);
    }

    @Test void aFullTermMotherAtCentreLeavesNoRoomForTheFatherTonight(){
        // 3.5's designed overflow: "父油放不下时自己睡到巢旁的枝上守着". NO_SPACE_TONIGHT (CareBlockEntity.claim) keeps his
        // address; he is not evicted, he just has no slot tonight.
        var mother=admitAerie(0,1.17,true,false);
        assertNotNull(mother);
        assertEquals(0,mother.x(),1e-9);assertEquals(0,mother.z(),1e-9);
        assertNull(admitAerie(1,.80,false,true),"the father has no supported place tonight while she is centred full-term");
    }

    @Test void motherFatherAndTwoRedYoungFitInEveryArrivalOrder(){
        // Adults (centre=false) take the sides via "most free space"; young (centre=true) take the middle: this must
        // hold for all 24 orders now, not just some of them (user 12-07's seating rule removes the order dependence
        // the old "most free space for everyone" rule had).
        double[] widths={.80,.80,.40,.40};
        boolean[] centre={false,false,true,true};
        for(var order:permutationsOf(4)){
            aerie.clear();
            for(int slot:order){
                var spot=admitAerie(slot,widths[slot],centre[slot],true);
                assertNotNull(spot,"member "+slot+" (width "+widths[slot]+") did not fit in order "+order);
            }
            for(var a:aerie.values())for(var b:aerie.values())if(a!=b)assertTrue(a.gap(b)>=2*ARRIVAL,"overlap in order "+order);
        }
    }

    @Test void bonnetedAdultsAndTwoRedYoungFitInEveryArrivalOrder(){
        // The real parents wear their bonnets to bed: pred_family_night's smoke logged HeadTop.reach .480 (Remilia) and .528
        // (Flandre) for their .80 width, so the swept head circles, not the bodies, set how close the two may sleep.
        double[] widths={.80,.80,.40,.40},reach={.4799,.5276,.20,.20};
        boolean[] centre={false,false,true,true};
        for(var order:permutationsOf(4)){
            aerie.clear();
            for(int slot:order)
                assertNotNull(admitAerie(slot,widths[slot],reach[slot],centre[slot],true),"member "+slot+" did not fit in order "+order);
            for(var a:aerie.values())for(var b:aerie.values())if(a!=b)assertTrue(a.gap(b)>=2*ARRIVAL,"overlap in order "+order);
        }
    }

    @Test void theTwoAdultsLandOnOppositeSidesWithTheYoungBetweenThem(){
        aerie.clear();
        var mother=admitAerie(0,.80,false,true);
        var father=admitAerie(1,.80,false,true);
        var youngA=admitAerie(2,.40,true,true);
        var youngB=admitAerie(3,.40,true,true);
        assertNotNull(mother);assertNotNull(father);assertNotNull(youngA);assertNotNull(youngB);
        // Opposite sides: the adults are far apart compared to how close either young sits to the centre. .64-ish is
        // the real floor on a young's distance here (combined half-width .6 plus 2*ARRIVAL against either .8-wide
        // adult), not an arbitrary round number -- CareBlockEntity.prefersCentre only biases ranking, it does not
        // relax gaps, and AERIE_ADULT_SIDE (~.58) is where that lone-adult reach actually lands.
        assertTrue(Math.hypot(mother.x()-father.x(),mother.z()-father.z())>2*AERIE_ADULT_SIDE-.1,"the two adults should be on opposite sides, not adjacent");
        assertTrue(Math.hypot(youngA.x(),youngA.z())<.7,"a young body should sit near the centre");
        assertTrue(Math.hypot(youngB.x(),youngB.z())<.7,"a young body should sit near the centre");
    }

    @Test void aFifthYoungOverflowsOnceTheFamilyFloorIsFull(){
        assertNotNull(admitAerie(0,.80,false,true));
        assertNotNull(admitAerie(1,.80,false,true));
        assertNotNull(admitAerie(2,.40,true,true));
        assertNotNull(admitAerie(3,.40,true,true));
        assertNull(admitAerie(4,.40,true,true),"a fifth body has no room left on the real floor");
    }

    private static double angle(Vec a, Vec b){
        return Math.toDegrees(Math.acos(Math.max(-1,Math.min(1,a.x()*b.x()+a.z()*b.z()))));
    }

    @Test
    void twoSideSleepersOpenAnObtuseAngleTowardTheFrontInsteadOfFacingEachOther(){
        // The aerie's two parents at their logged side seats (+-0.549 on x), front +z (user 12-08: 钝角夹角, not face to face).
        var mother=NestLayout.sleepFacing(.549,0,0,1);
        var father=NestLayout.sleepFacing(-.549,0,0,1);
        assertEquals(135,angle(mother,father),1e-6,"180 - 2 x 22.5");
        var front=new Vec(0,0,1);
        assertEquals(67.5,angle(mother,front),1e-6,"each turned toward the open front by the same amount");
        assertEquals(67.5,angle(father,front),1e-6);
        assertTrue(mother.x()>0&&father.x()<0,"each still faces inward, toward the young between them");
    }

    @Test
    void aSleeperNeverTurnsPastTheFrontAndOneAtTheCentreFacesIt(){
        var near=NestLayout.sleepFacing(Math.sin(Math.toRadians(10)),Math.cos(Math.toRadians(10)),0,1);
        assertEquals(0,angle(near,new Vec(0,0,1)),1e-6,"10 degrees off the front: turned onto it, not past it");
        assertEquals(0,angle(NestLayout.sleepFacing(0,0,0,1),new Vec(0,0,1)),1e-9,"at the centre itself it faces the front");
        var back=NestLayout.sleepFacing(0,-1,0,1);
        assertEquals(180,angle(back,new Vec(0,0,1)),1e-9,"facing straight away from the front has no side to turn to and keeps the centre");
    }
}
