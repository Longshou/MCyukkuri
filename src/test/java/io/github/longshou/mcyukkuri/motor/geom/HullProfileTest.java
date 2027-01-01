package io.github.longshou.mcyukkuri.motor.geom;

import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.headwear.HullProfile;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HullProfileTest {
    private static double landTolerance(HullProfile p) { return p.data().get("level_tolerance").getAsDouble() / p.measuredUnit(); }
    @Test void landHatWalkingKeepsItsObstacleAtEveryHeight() {
        var land = HullProfile.of(HullProfile.CURRENT); var boat = HullProfile.of(HullProfile.BASIN);
        for (double feet : new double[]{62, 63.9, 64, 64.1, 65, Double.NaN})
            assertTrue(land.blocksWalking(feet, 64.1), "land outline remains an obstacle at " + feet);
        assertFalse(boat.blocksWalking(64, 63.9));
        assertTrue(boat.blocksWalking(63.8, 63.9));
        assertTrue(boat.blocksWalking(Double.NaN, 63.9));
    }
    @Test void anglesJustBelowZeroWrapToTheFirstRay() {
        for (var id : new String[]{HullProfile.CURRENT, HullProfile.BASIN}) {
            var p = HullProfile.of(id);
            for (double a : new double[]{-1e-17, -Math.ulp(2 * Math.PI), 2 * Math.PI, 4 * Math.PI - 1e-16}) {
                assertEquals(p.reach(0), p.reach(a), 1e-6, id + " reach at " + a);
                assertEquals(p.mouth(0), p.mouth(a), 1e-6, id + " mouth at " + a);
            }
        }
    }
    @Test void loadsBothExportedProfilesInTheirOwnFrame() {
        var current=HullProfile.of(HullProfile.CURRENT);var basin=HullProfile.of(HullProfile.BASIN);
        assertEquals("marisa_hat_turned",current.hull());assertEquals("aquatic_basin_hat_turned",basin.hull());
        assertEquals(.28,current.top()*current.measuredUnit(),1e-6);
        assertEquals(0,basin.top(),1e-6);
        assertEquals(0,basin.rimY(),1e-6);
        assertEquals(.6344,basin.mouth(.37)*basin.measuredUnit(),1e-6);
        assertEquals(-.2494,basin.surface(0,0)*basin.measuredUnit(),1e-6);
        assertThrows(IllegalArgumentException.class,()->HullProfile.of("missing"));
    }
    @Test void supportRestsOnTheUndersideAtEveryRadius() {
        for(var id:new String[]{HullProfile.CURRENT}){
            var p=HullProfile.of(id);double u=p.measuredUnit();
            for(double scale:new double[]{.145,.2,.45,1,1.2}){
                var body=BodyFootprint.of("marisa",.8*scale/u,.6*scale/u,0);
                for(double radius:new double[]{0,.075,.15}){
                    double y=p.support(radius/u,0,body);
                    assertTrue(Double.isFinite(y),id+" scale="+scale+" radius="+radius);
                    double gap=Double.POSITIVE_INFINITY;
                    for(var c:body.columns())gap=Math.min(gap,y+c.bottom()-p.surface(radius/u+c.x(),c.z()));
                    assertEquals(0,gap,1e-9);
                }
            }
            assertTrue(Double.isNaN(p.support(2/u,0,BodyFootprint.of("marisa",.8/u,.6/u,0))));
            double owner=p.support(0,0,BodyFootprint.of("marisa",.8/u,.6/u,0));
            assertEquals(p.data().getAsJsonObject("anchors").get("owner_y").getAsDouble(),(owner-p.top())*u,
                    landTolerance(p)*u,id+" owner underside");
        }
    }
    @Test void currentLandCatchKeepsTheExistingFloorLedgesOpeningAndBrim() {
        var p=HullProfile.of(HullProfile.CURRENT);double u=1.0/16,tolerance=landTolerance(p)*u;
        // Existing hat_vessel.json floor/ledge depths and catch lip, at land scale 1.
        double[][] sections={{0,0,7.029},{1,0,7.029},{2.5,0,4.8136},{3.5,0,2.2484},{5,0,0},{0,4,4.8136},{0,-5.5,.6}};
        for(var s:sections)assertEquals((3.2-s[2]*.2935)*u,p.surface(s[0],s[1])*u,tolerance,"land surface "+s[0]+","+s[1]);
        assertEquals(7.2132*u,p.reach(0)*u,tolerance);
        assertEquals(6.01*u,p.mouth(Math.PI/2)*u,tolerance);
        var newborn=BodyFootprint.of("marisa",.8*.145/u,.6*.145/u,0);
        assertEquals((3.2-7.029*.2935)*u,p.support(0,0,newborn)*u,tolerance);
        assertTrue(p.inOpening(0,5));assertFalse(p.inOpening(0,7));
    }
    @Test void cornersAndOffAxisCatchPointsKeepTheAuthoredOutline() {
        var p=HullProfile.of(HullProfile.CURRENT);double u=p.measuredUnit();
        double[][] boxes={{-3.0763,1.9488,-3.7167,3.5033,7.029},{-3.7223,3.1586,-4,4.7833,4.8136},
                {-4.3683,4.3683,-6.01,6.01,0}};
        var floor=new FloorShape.Circle(Math.min(p.reach(0),p.reach(Math.PI/2))/16);
        double newbornRadius=.8*.145/2+.02;
        var newborn=BodyFootprint.of("marisa",.8*.145*16,.6*.145*16,0);
        for(var b:boxes)for(double x=b[0]+newbornRadius*16;x<=b[1]-newbornRadius*16;x+=.25)
            for(double z=b[2]+newbornRadius*16;z<=b[3]-newbornRadius*16;z+=.25)
                assertEquals(OccupancyMath.Result.INSIDE_SUPPORTED,OccupancyMath.classify(x/16,z/16,p.support(x,z,newborn)/16,
                        newbornRadius,floor,p.floor()/16,p.rimY()/16,true),"catch interior "+x+","+z);
        for(var b:boxes)for(double x:new double[]{b[0]+.03,b[1]-.03})for(double z:new double[]{b[2]+.03,b[3]-.03}){
            assertTrue(p.inOpening(x,z),"opening corner "+x+","+z);
            if(b[4]>0)assertEquals((3.2-b[4]*.2935)/16,p.surface(x,z)/16,.02,"well corner "+x+","+z);
            double px=x-Math.copySign(newbornRadius*16,x),pz=z-Math.copySign(newbornRadius*16,z);
            assertEquals(OccupancyMath.Result.INSIDE_SUPPORTED,OccupancyMath.classify(px/16,pz/16,p.floor()/16,
                    newbornRadius,floor,p.floor()/16,p.rimY()/16,true));
        }
        // Off-axis outer corners of the centre and side brim rectangles, measured from the exported prop.
        for(double[] v:new double[][]{{7.2132,7.7867},{-6.5143,7.7867},{6.5307,-9.1733},{-6.0583,-9.1733},
                {5.1657,10.1333},{-5.0703,10.1333},{5.1657,-10.1333},{-5.0703,-10.1333}}){
            double a=Math.atan2(v[1],v[0]),r=Math.hypot(v[0],v[1]);
            assertEquals(r*u,p.reach(a)*u,.02,"brim corner");
        }
        for(var id:new String[]{HullProfile.CURRENT,HullProfile.BASIN})for(var point:HullProfile.of(id).rimPoints())
            assertTrue(Double.isFinite(point.y()),id+" rim "+point);
    }
    @Test void authoredWornGripsAndBothFormsStandClearOfTheirBrims() {
        var data=GeometryJson.read("yukkuri_presentation/hat_vessel.json").data();
        double[][] grips={{6,10.85,-6.9},{7.5,10.85,-6.9},{10,10.85,-2.9},{5.5,10.85,-6.9}};
        int i=0;
        for(var kind:List.of("land","aquatic"))for(var role:List.of("helper","self")){
            var p=data.getAsJsonObject("placements").getAsJsonObject(kind).getAsJsonObject(role);
            var grip=p.getAsJsonArray("grip_worn");
            // The aquatic basin hat is worn lower than this frame by its recipe's worn_fit share of the land hat's 1.5 fit drop,
            // and its brim point with it: the same brim point (x, z), no higher than the land brim and no lower than the full drop.
            for(int k=0;k<3;k++)if(k!=1||kind.equals("land"))assertEquals(grips[i][k],grip.get(k).getAsDouble(),1e-6);
            if(kind.equals("aquatic"))assertTrue(grip.get(1).getAsDouble()<=10.85+1e-6&&grip.get(1).getAsDouble()>=10.85-1.5-1e-6);
            i++;
            if(!kind.equals("land"))continue;
            double x=p.getAsJsonArray("offset").get(0).getAsDouble(),z=p.getAsJsonArray("offset").get(2).getAsDouble(),yaw=p.get("yaw").getAsDouble();
            for(var id:List.of(HullProfile.CURRENT,HullProfile.BASIN)){
                var form=HullProfile.of(id);var offset=form.placementOffset(x,z,yaw);
                if(id.equals(HullProfile.CURRENT)){assertEquals(x,offset.x(),1e-9);assertEquals(z,offset.z(),1e-9);}
                double a=Math.toRadians(yaw-180),c=Math.cos(a),sin=Math.sin(a);
                double lx=-offset.x()*c-offset.z()*sin,lz=-offset.z()*c+offset.x()*sin,length=Math.hypot(lx,lz);
                double r=(.8/2+.02+.13)/form.measuredUnit(),distance=form.standDistance(lx/length,lz/length,r,length);
                assertTrue(form.clearance(lx/length*distance,lz/length*distance)>=r-1e-6);
                double originalAngle=Math.atan2(-z*c+x*sin,-x*c-z*sin);
                assertEquals(Math.hypot(x,z)+form.reach(originalAngle)-HullProfile.of(HullProfile.CURRENT).reach(originalAngle),length,1e-6);
            }
        }
    }
    @Test void everyHatFormResolvesAndNonMarisaFormsAreNotListed() {
        var forms=GeometryJson.read("yukkuri_presentation/hat_vessel.json").data().getAsJsonObject("forms");
        for(var entry:forms.entrySet())assertTrue(HullProfile.known(entry.getValue().getAsString()),entry.getKey());
        for(var variant:YukkuriVariant.values()){
            if(variant.accessory()==YukkuriVariant.Accessory.HAT){
                assertTrue(forms.has(variant.assetId()),"missing hat vessel form for "+variant.assetId());
            } else {
                assertFalse(forms.has(variant.assetId()),"non-hat variant must not have hat vessel form: "+variant.assetId());
            }
        }
        for(var form:List.of("marisa","marisa_sparse","marisa_face","marisa_bean","marisa_tsumuri","marisa_kotatsu","house_marisa"))
            assertTrue(forms.has(form),"missing marisa form "+form);
        for(var form:List.of("reimu_wasa","reimu_deibu","reimu_wasa_deibu","reimu_sparse","reimu_face","reimu_bean","chen_longtail","chen_roundtail","myon_redeye"))
            assertFalse(forms.has(form),"non-hat form must not have hat vessel form: "+form);
    }
    @Test void shapeCacheQuantizesYawAndUsesEachSpeciesBody() {
        var a=BodyFootprint.of("marisa",.8,.6,.001);
        assertSame(a,BodyFootprint.of("marisa",.8,.6,.002));
        var reimu=BodyFootprint.of("reimu",.8,.6,0);
        assertNotSame(a.shape(),reimu.shape());
        assertFalse(a.columns().equals(BodyFootprint.of("reimu_bean",.8,.6,0).columns()));
        for(var id:List.of("reimu_bean","house_marisa","remilia"))
            assertFalse(BodyFootprint.of(id,.8,.6,0).columns().isEmpty());
    }
    @Test void bankLaunchStandClearsBothBrimsEvenAtTheWalkingTolerance() {
        for(var id:List.of(HullProfile.CURRENT,HullProfile.BASIN)) {
            var form=HullProfile.of(id);double unit=form.measuredUnit();
            double width=.8,foot=width/2+.02,arrival=.1,margin=arrival+.03;
            double oldDistance=.47+width/2+.05;
            assertTrue(form.clearance(oldDistance/unit,0)*unit<width/2,id+" old stand overlaps hull");
            for(double side:new double[]{-1,1}) {
                double distance=form.standDistance(side,0,(foot+margin)/unit,oldDistance/unit)*unit;
                assertTrue(form.clearance(side*(distance-arrival)/unit,0)*unit>width/2,
                        id+" crouching body must not shove the deployed hull");
                double boarding=form.standDistance(side,0,foot/unit,oldDistance/unit)*unit;
                assertTrue(form.clearance(side*(boarding-.02)/unit,0)*unit>=width/2-1e-6,
                        id+" precise boarding walk still clears physical contact");
            }
        }
    }
    @Test void malformedResourceReportsItsFileAndField() {
        var data=new com.google.gson.JsonObject();var source=new GeometryJson("fixture.json",data);
        var error=assertThrows(IllegalArgumentException.class,()->source.number("keel.y"));
        assertTrue(error.getMessage().contains("fixture.json: keel.y"));
    }
    @Test void bodyCollisionExcludesSoftAccessoriesAndSeparatesOnlyRealContact() {
        var adult=BodyFootprint.of("marisa",.8,.6,0);var baby=BodyFootprint.of("marisa",.116,.087,0);
        assertTrue(adult.radius()>.42,"the broad phase must include the body's diagonal corners");
        assertTrue(new Disc(0,0,.42).overlaps(new Disc(0,-.4,.078),0));
        assertFalse(adult.overlaps(0,0,0,baby,0,0,-.4,.002));
        assertTrue(adult.overlaps(0,0,0,baby,0,0,0,.002));
        assertFalse(adult.overlaps(0,0,0,baby,0,1,0,.002));
        assertTrue(adult.overlaps(0,0,0,baby,0,1,0,.002,1));
        var moves=Squeeze.separate(List.of(new Squeeze.Body(0,0,.42,1,.1),new Squeeze.Body(0,-.4,.078,.1,.1)),
                List.of(),0,0,0,(a,b,dx,dz)->adult.overlaps(a.x()+dx,0,a.z()+dz,baby,b.x(),0,b.z(),.002));
        assertEquals(0,moves[0][2]);assertEquals(0,moves[1][2]);
    }

}
