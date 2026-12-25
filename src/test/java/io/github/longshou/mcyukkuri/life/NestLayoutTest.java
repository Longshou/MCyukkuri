package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.motor.geom.Detour;
import io.github.longshou.mcyukkuri.motor.geom.FloorShape;
import io.github.longshou.mcyukkuri.motor.geom.FlightCourse;
import io.github.longshou.mcyukkuri.motor.geom.NestApproach;
import io.github.longshou.mcyukkuri.motor.geom.OccupancyMath;
import io.github.longshou.mcyukkuri.motor.geom.SeparationStep;
import io.github.longshou.mcyukkuri.motor.geom.SeparationStep.Turn;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NestLayoutTest {
    private static final double ARRIVAL=.02;
    private static final Vec FRONT=new Vec(0,0,1);
    /** The 2x2 nests' level floor behind their low lip (its opening .8 to either side, its shell out to 1.0), and the open aerie. */
    private static final NestResting.Bed NEST=NestResting.LARGE,AERIE=NestResting.PREDATOR_AERIE;
    private final FloorShape floor=NEST.floor();
    private final List<NestLayout.Place> lying=new ArrayList<>();
    /** The open side of the bed; null for the leaf bed of a den, which is stepped on from anywhere. */
    private Vec front=FRONT;

    private static NestLayout.Place body(double scale){return new NestLayout.Place(0,0,(float)(.8*scale),.6875*scale,scale>.8);}

    private static boolean takes(NestResting.Bed bed,NestLayout.Place p){
        return OccupancyMath.classify(p.x(),p.z(),0,p.width()/2+2*ARRIVAL,bed.floor(),0,0,true)==OccupancyMath.Result.INSIDE_SUPPORTED;
    }

    /** Into a nest a body steps over the low lip straight before its spot and goes round those who lie there; on an aerie it lands. */
    private NestLayout.Place lieDown(NestResting.Bed bed,NestLayout.Place body,NestLayout.Place kept,boolean middle){
        double foot=body.width()*.5+ARRIVAL,side=.8-foot;
        var solid=new ArrayList<>(NestApproach.rim(0,0,0,1,bed.levelHalf(),bed.box(),1,.8-ARRIVAL+Detour.PAST+ARRIVAL));
        for(var o:lying)solid.add(Detour.Box.aligned(0,o.x()-o.width()/2,o.z()-o.width()/2,o.x()+o.width()/2,o.z()+o.width()/2));
        var spot=NestLayout.choose(bed.levelHalf(),body,kept,lying,front,middle,p->takes(bed,p)
                &&(bed==AERIE||front==null||!Detour.through(Math.clamp(p.x(),-side,side),1.05+body.width()*.5,p.x(),p.z(),foot,solid).shut()),ARRIVAL);
        if(spot!=null)lying.add(spot);
        return spot;
    }

    private NestLayout.Place admit(double scale){return lieDown(NEST,body(scale),null,false);}

    /** Everyone lies clear of the others, the grown ones' faces open an obtuse angle, and no {@code young} lies behind either of them. */
    private void assertFamily(String order,List<NestLayout.Place> young){
        for(var a:lying)for(var b:lying)if(a!=b)assertTrue(a.gap(b)>=2*ARRIVAL-1e-9,"overlap in order "+order);
        var grown=lying.stream().filter(NestLayout.Place::grown).toList();
        double open=angle(facing(grown.get(0)),facing(grown.get(1)));
        assertTrue(open>=105&&open<=160,"faces open "+open+" in order "+order);
        for(var child:young)for(var parent:grown){
            var face=facing(parent);
            assertTrue((child.x()-parent.x())*face.x()+(child.z()-parent.z())*face.z()>-child.width()*.5,"a young behind a parent in order "+order+" "+lying);
        }
    }

    /** The young that came after both of the grown ones. */
    private List<NestLayout.Place> last(){
        return lying.subList(lying.lastIndexOf(lying.stream().filter(NestLayout.Place::grown).reduce((a,b)->b).orElseThrow())+1,lying.size());
    }

    private static Vec facing(NestLayout.Place p){return NestLayout.sleepFacing(-p.x(),-p.z(),FRONT.x(),FRONT.z());}

    private static List<List<NestLayout.Place>> orders(List<NestLayout.Place> bodies){
        if(bodies.isEmpty())return List.of(List.of());
        var out=new ArrayList<List<NestLayout.Place>>();
        for(var first:new LinkedHashSet<>(bodies)){
            var rest=new ArrayList<>(bodies);rest.remove(first);
            for(var tail:orders(rest)){var order=new ArrayList<NestLayout.Place>();order.add(first);order.addAll(tail);out.add(order);}
        }
        return out;
    }

    @Test void aFamilyFindsRoomInItsNestInWhateverOrderItComesHome(){
        for(double grown:new double[]{.88,1})for(double scale:new double[]{.12,.2}){
            var young=body(scale);
            for(var order:orders(List.of(body(grown),body(grown),young,young,young,young))){
                lying.clear();
                for(var body:order)assertNotNull(lieDown(NEST,body,null,false),"no room for "+body+" in order "+order);
                assertFamily(order.toString(),last());
            }
        }
    }

    @Test void aDensFamilyFindsRoomInWhateverOrderItComesHome(){
        front=null;
        for(var order:orders(List.of(body(.88),body(.88),body(.15),body(.16)))){
            lying.clear();
            for(var body:order)assertNotNull(lieDown(NEST,body,null,false),"no room for "+body+" in order "+order);
        }
    }

    @Test void whoComesFirstToADensBedLeavesFreeTheSideTheOthersComeFrom(){
        front=null;
        assertTrue(lieDown(NEST,new NestLayout.Place(-1.5,.2,.7f,.6,true),null,false).x()>0);
        lying.clear();
        // One that stands in it already lies down where it is.
        assertTrue(lieDown(NEST,new NestLayout.Place(-.6,.2,.7f,.6,true),null,false).x()<0);
    }

    @Test void theAeriesFamilyFindsRoomInEveryOrderWithTheYoungBetweenTheParents(){
        // The real parents wear their bonnets to bed: pred_family_night's smoke logged HeadTop.reach .480 (Remilia) and .528
        // (Flandre) for their .80 width.
        var young=new NestLayout.Place(0,0,.40f,.20,false);
        for(var order:orders(List.of(new NestLayout.Place(0,0,.80f,.4799,true),new NestLayout.Place(0,0,.80f,.5276,true),young,young))){
            lying.clear();
            for(var body:order)assertNotNull(lieDown(AERIE,body,null,false),"no room for "+body+" in order "+order);
            assertFamily(order.toString(),last());
        }
    }

    @Test void aFullTermMotherLiesInTheMiddleAndTheFatherFindsNoRoom(){
        // He is not turned out: he sleeps beside the nest, or on the branch beside the aerie.
        var mother=lieDown(AERIE,new NestLayout.Place(0,0,1.17f,.585,true),null,true);
        assertEquals(0,mother.x(),1e-9);
        assertEquals(0,mother.z(),1e-9);
        assertNull(lieDown(AERIE,new NestLayout.Place(0,0,.80f,.40,true),null,false));
    }

    @Test void whoComesToAFullNestFindsNoRoomAndMovesNobody(){
        do assertTrue(lying.size()<5);while(admit(1)!=null);
        var before=List.copyOf(lying);
        assertNull(admit(1));
        assertEquals(before,lying);
    }

    @Test void nobodyTakesASpotBehindASleeperItCannotGetPast(){
        // One lies right across the way in: there is room behind it and no way there.
        lying.add(new NestLayout.Place(0,.35,1.1f,.55,true));
        assertNull(admit(.5));
        lying.set(0,new NestLayout.Place(.4,.35,.6f,.3,true));
        assertNotNull(admit(.5));
    }

    @Test void aBodyKeepsToItsSpotUntilAnotherLiesThere(){
        var body=body(.38);
        var aim=body.at(.1,-.2);
        assertEquals(aim,lieDown(NEST,body,aim,false));
        var other=lieDown(NEST,body,aim,false);
        assertNotNull(other);
        assertTrue(other.gap(aim)>=2*ARRIVAL);
    }

    @Test void hatsTouchOnlyWhereTheBedHasNoOtherRoom(){
        for(double scale=.3;scale<.8;scale+=.1){
            lying.clear();
            assertEquals(0,admit(scale).brims(admit(scale)),ARRIVAL);
        }
        lying.clear();
        assertTrue(admit(1).brims(admit(1))>0);
    }

    @Test void realWidthCanFillTheLargePadAlone(){
        assertNotNull(admit(1.8));
        assertNull(admit(1.8));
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
        boolean walking, sleeping, pressed, waited, moved;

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
            var wanted = walking ? new Vec(dx*scale,0,dz*scale) : Vec.ZERO;
            double x = feet.x()-peer.feet.x(), z = feet.z()-peer.feet.z();
            double width = (feet.width()+peer.feet.width())*.5;
            waited = turn == Turn.WAIT && peer.moved && SeparationStep.entersWay(x,z,wanted.x(),wanted.z(),
                    peer.stand.x()-peer.feet.x(),peer.stand.z()-peer.feet.z(),width+SeparationStep.RELEASE_GAP);
            if (waited) wanted = Vec.ZERO;
            boolean touching = !SeparationStep.clear(x,z,turn.clearance(width,pressed),wanted.x(),wanted.z());
            var step = separation.step(turn,x,z,width,pressed,Integer.compare(id,peer.id),1,wanted,
                    v -> Math.max(Math.abs(x+v.x()),Math.abs(z+v.z())) >= width
                            || FlightCourse.clearsNeighbour(Math.max(Math.abs(x),Math.abs(z))<width,x,z,v.x(),v.z()));
            pressed = touching;
            moved = Math.hypot(step.x(),step.z()) > .001;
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
            lying.clear();
            var mother = new Walker(0,admit(.88),.085087,.587615,true);
            var father = new Walker(1,admit(.88),-.630073,-.099507,true);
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
        var mother = new Walker(0,admit(.88),.066507,1.215741,true); // DN-12 t=4373, before the boxes crossed.
        var stand = admit(.88);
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
        var a = new Walker(0,admit(.88),-.48,.26,true);
        var b = new Walker(1,admit(.88),a.stand.x(),a.stand.z(),true);
        replayEntry(a,b,true);
    }

    @Test void aBabyBehindAnotherWalksOverTheRimWithoutAStop() {
        // FM-34: both on their way to the same free spot, the second just behind the first over the lip.
        var baby = new NestLayout.Place(0,0,.16f,.1375,false);
        var a = new Walker(0,baby.at(.3,-.2),.28,.8,true);
        var b = new Walker(1,baby.at(.3,-.2),.27,1.05,true);
        while (!a.sleeping) {
            a.tick(b);
            b.tick(a);
            assertTrue(a.clearance(b)>=0);
            assertTrue(!b.waited || a.sleeping, "stopped at "+b.feet);
        }
        assertTrue(b.feet.z()<.3, "left behind at "+b.feet);
    }

    @Test void nobodyWaitsForOneThatIsHeldUp() {
        // FM-34 t=7380: the nearer one could not get past the other in the doorway, and that one stood there waiting for it.
        var held = new Walker(0,admit(.88),.085087,.587615,true);
        var other = new Walker(1,admit(.88),-.630073,-.099507,true);
        var from = other.feet;
        other.tick(held);
        assertFalse(other.waited);
        assertNotEquals(from,other.feet);
    }

    @Test void twoAtOneFreeSpotDoNotPressOnEachOther() {
        // FM-34 t=21572: the two swung to and fro beside the spot for forty ticks and neither lay down.
        var baby = new NestLayout.Place(0,0,.16f,.1375,false);
        for (boolean nearFirst : new boolean[]{true,false}) {
            var near = new Walker(0,baby,.03,.05,true);
            var far = new Walker(1,baby,-.12,.08,true);
            int ticks = 0;
            while (!near.sleeping) {
                (nearFirst ? near : far).tick(nearFirst ? far : near);
                (nearFirst ? far : near).tick(nearFirst ? near : far);
                assertTrue(++ticks<20, "near "+near.feet+" far "+far.feet);
            }
        }
    }

    @Test void idleResidentsSeparateOnTheShopRimAndStayApart() {
        // SP-01 t=7330, relative to the occupied bed. Both 0.16-wide bodies have zero horizontal velocity.
        var baby = new NestLayout.Place(0,0,.16f,.1375,false);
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
        var a = new Walker(0,admit(.88),.085087,.587615,true);
        var b = new Walker(1,admit(.88),-.630073,-.099507,false);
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
        var baby=admit(.18);
        assertNull(bedAtFeet(1,baby.at(1.4,0)));
        assertFalse(OccupancyMath.touchesBedding(0,0,1,baby.width()/2+ARRIVAL,floor,0,.2));
        assertFalse(OccupancyMath.touchesBedding(0,0,-1,baby.width()/2+ARRIVAL,floor,0,.2));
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
