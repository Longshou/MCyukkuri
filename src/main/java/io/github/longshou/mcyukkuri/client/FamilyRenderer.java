package io.github.longshou.mcyukkuri.client;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.RemainsStem;
import io.github.longshou.mcyukkuri.family.StemDrop;
import io.github.longshou.mcyukkuri.family.StemLine;
import io.github.longshou.mcyukkuri.pose.IndividualLook;
import java.util.function.IntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Draws unborn children only. Detached children are real server entities and are never drawn twice. */
final class FamilyRenderer {
    private static final ResourceLocation WHITE=ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final RenderType WHITE_CUTOUT=RenderType.entityCutoutNoCull(WHITE);
    private static final YukkuriVariant[] VARIANTS=YukkuriVariant.values();
    private static final RenderType[] FRUIT_CUTOUT=new RenderType[VARIANTS.length];
    // The green parts are flat facets in six tones, light above and dark below (art/props/family-life/stalk_mesh.py draws the same).
    private static final int SIDES=6,SHADOW=1,BASE=2,LIGHT=3,GLEAM=4,KNOT=5;
    private static final double UPWARD=3;
    private static final int[] BAND={BASE,SHADOW,BASE,LIGHT,GLEAM,LIGHT};
    private static final double[] COS=new double[SIDES],SIN=new double[SIDES];
    static {
        for(int j=0;j<SIDES;j++){double a=j*2*Math.PI/SIDES;COS[j]=Math.cos(a);SIN[j]=Math.sin(a);}
    }
    private static final JsonObject STEM=FamilyGeometry.DATA.getAsJsonObject("stem");
    private static final int[][] LIVE=living(),WITHERED=dry(numbers(STEM.getAsJsonObject("material"),"dry"));
    private static final double[] PEDICEL=numbers(STEM.getAsJsonObject("pedicel"),"radius");
    private static final double LIFT=STEM.getAsJsonObject("pedicel").get("lift").getAsDouble()/16;
    /** A leaf or the tendril, in blocks from its place on the stalk. */
    private record Leaf(double at,Vec3[][] rows){}
    private record Tendril(double at,Vec3[] points,double[] radii){}
    private static final Leaf[] LEAVES=leaves();
    private static final Tendril TENDRIL=tendril();
    private static final double[][] CAPS=new double[YukkuriVariant.values().length][];
    static {
        var cap=STEM.getAsJsonObject("cap");
        for(var kind:VARIANTS)CAPS[kind.ordinal()]=numbers(cap,cap.has(kind.assetId())?kind.assetId():"default");
    }
    private static final int SEPALS=STEM.getAsJsonObject("cap").get("sepals").getAsInt();
    private static double[] numbers(JsonObject from,String name){
        var list=from.getAsJsonArray(name);var out=new double[list.size()];for(int i=0;i<out.length;i++)out[i]=list.get(i).getAsDouble();return out;
    }
    private static int[][] living(){
        var tones=STEM.getAsJsonObject("material").getAsJsonObject("tones");var out=new int[6][3];int k=0;
        for(var name:new String[]{"deep","shadow","base","light","gleam","knot"}){var c=numbers(tones,name);for(int i=0;i<3;i++)out[k][i]=(int)c[i];k++;}
        return out;
    }
    /** The tones of a stalk that has lost its green. */
    private static int[][] dry(double[] colour){
        double[] share={.6,.74,.9,1,1.1,.96};var out=new int[6][3];
        for(int k=0;k<6;k++)for(int i=0;i<3;i++)out[k][i]=(int)Math.min(255,Math.round(colour[i]*share[k]));
        return out;
    }
    private static Vec3 outward(JsonObject part){
        var out=numbers(part,"out");return new Vec3(part.get("side").getAsInt()*out[0],0,-out[1]).normalize();
    }
    /** Two rows of facets along a bent rib: per place the rib, its left and its right edge. */
    private static Leaf[] leaves(){
        double[] at={0,.14,.4,.7,1},wide={.1,.16,1,.78,0};var list=STEM.getAsJsonArray("leaves");var out=new Leaf[list.size()];
        for(int n=0;n<out.length;n++){
            var leaf=list.get(n).getAsJsonObject();var to=outward(leaf);var across=new Vec3(-to.z,0,to.x);
            double length=leaf.get("length").getAsDouble()/16,half=leaf.get("width").getAsDouble()/32,rise=leaf.get("rise").getAsDouble(),droop=leaf.get("droop").getAsDouble();
            var rows=new Vec3[at.length][];Vec3 p=Vec3.ZERO;
            for(int k=0;k<at.length;k++){
                double a=Math.toRadians(rise-droop*at[k]),step=k==0?0:(at[k]-at[k-1])*length,w=wide[k]*half;
                p=p.add(to.scale(step*Math.cos(a))).add(0,step*Math.sin(a),0);
                rows[k]=new Vec3[]{p,p.subtract(across.scale(w)).add(0,w*.35,0),p.add(across.scale(w)).add(0,w*.35,0)};
            }
            out[n]=new Leaf(leaf.get("at").getAsDouble(),rows);
        }
        return out;
    }
    private static Tendril tendril(){
        var part=STEM.getAsJsonObject("tendril");var to=outward(part);var thick=numbers(part,"radius");
        double size=part.get("size").getAsDouble()/16,a=Math.toRadians(part.get("rise").getAsDouble());
        var points=new Vec3[13];var radii=new double[13];points[0]=Vec3.ZERO;
        for(int k=0;k<12;k++){
            double step=size*(k<4?.36:.3*Math.pow(.86,k-4));
            points[k+1]=points[k].add(to.scale(step*Math.cos(a))).add(0,step*Math.sin(a),0);a+=k<4?.05:-.85;
        }
        for(int k=0;k<13;k++)radii[k]=Mth.lerp(k/12.0,thick[0],thick[1])/16;
        return new Tendril(part.get("at").getAsDouble(),points,radii);
    }
    // Render-thread scratch buffers for tube sweeping and two-pass opaque batching.
    private static double[] px=new double[32],py=new double[32],pz=new double[32],sweepRadii=new double[32];
    private static double[] tx=new double[32],ty=new double[32],tz=new double[32];
    private static double[] rx=new double[32*SIDES],ry=new double[32*SIDES],rz=new double[32*SIDES];
    private static double[] nx=new double[32*SIDES],ny=new double[32*SIDES],nz=new double[32*SIDES];
    private static YukkuriVariant[] queuedChild=new YukkuriVariant[8];
    private static IndividualLook[] queuedLook=new IndividualLook[queuedChild.length];
    private static float[] queuedScale=new float[8];
    private static double[] queuedHeadX=new double[8],queuedHeadY=new double[8],queuedHeadZ=new double[8];
    private static double[] queuedAnchorX=new double[8],queuedAnchorY=new double[8],queuedAnchorZ=new double[8];
    private static float[] queuedDownX=new float[8],queuedDownY=new float[8],queuedDownZ=new float[8];
    private static final int PEDICEL_SEGMENTS=6;
    private static final double[] PEDICEL_RADII=new double[PEDICEL_SEGMENTS+1];
    private static final Matrix3f TMP_LINEAR=new Matrix3f(),TMP_INV=new Matrix3f(),TMP_BACK=new Matrix3f();
    private static final Vector3f TMP_FWD=new Vector3f(),TMP_RIGHT=new Vector3f(),TMP_SWING=new Vector3f(),TMP_DOWN=new Vector3f(),TMP_POS=new Vector3f();
    private static final Quaternionf TMP_ROT=new Quaternionf();
    private static RenderType fruitMaterial(YukkuriVariant child){
        int idx=child.ordinal();
        RenderType rt=FRUIT_CUTOUT[idx];
        if(rt==null){rt=RenderType.entityCutoutNoCull(MCYukkuri.id("textures/entity/"+child.assetId()+"/sleep.png"));FRUIT_CUTOUT[idx]=rt;}
        return rt;
    }
    private static void ensureSweep(int n){
        if(n<=tx.length)return;
        int c=Math.max(n,tx.length*2);
        px=new double[c];py=new double[c];pz=new double[c];sweepRadii=new double[c];
        tx=new double[c];ty=new double[c];tz=new double[c];
        rx=new double[c*SIDES];ry=new double[c*SIDES];rz=new double[c*SIDES];
        nx=new double[c*SIDES];ny=new double[c*SIDES];nz=new double[c*SIDES];
    }
    private static void ensureFruits(int count){
        if(count<=queuedChild.length)return;
        int c=Math.max(count,queuedChild.length*2);
        queuedChild=new YukkuriVariant[c];queuedScale=new float[c];
        queuedLook=new IndividualLook[c];
        queuedHeadX=new double[c];queuedHeadY=new double[c];queuedHeadZ=new double[c];
        queuedAnchorX=new double[c];queuedAnchorY=new double[c];queuedAnchorZ=new double[c];
        queuedDownX=new float[c];queuedDownY=new float[c];queuedDownZ=new float[c];
    }
    private static final float[] STILL={0,0};
    static boolean visible(YukkuriView mother) {
        return !mother.stalks(0).isEmpty() && mother.isAlive() && !mother.profile().houseBody();
    }

    static void render(YukkuriView mother,float partialTick,YukkuriModel.StemFrame stemFrame,PoseStack pose,MultiBufferSource buffers,int light) {
        var stalks=mother.stalks(partialTick);
        if(stalks.isEmpty())return;
        float scale=mother.growthScale();
        var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var root=FamilyGeometry.root(mother.getVariant()).scale(scale);
        var hat=mother.vehicleHat();
        // World rim height relative to camera so tilted/squashed parents still clamp fruits cleanly above the solid brim.
        double hatRimY=hat==null?Double.NEGATIVE_INFINITY:hat.getPosition(partialTick).y
                +hat.profile().rimY()*hat.hullScale()/16-camera.y;
        // Anchor directly on the posed forehead skin point in camera space (includes squash, lean, roll, and head slice bones).
        var bodyMat=pose.last().pose();
        var anchor=stemFrame.anchor();
        var rootCam=bodyMat.transformPosition(anchor.x/16f,anchor.y/16f,anchor.z/16f,TMP_POS);
        var bodyLin=bodyMat.get3x3(TMP_LINEAR);
        var headLin=new Matrix3f(bodyLin).mul(stemFrame.basis());
        var up=new Vector3f(headLin.m10,headLin.m11,headLin.m12);
        var back=new Vector3f(headLin.m20,headLin.m21,headLin.m22);
        if(up.lengthSquared()<1e-8f)up.set(0,1,0);else up.normalize();
        back.fma(-back.dot(up),up);
        if(back.lengthSquared()<1e-8f)back.set(0,0,1);else back.normalize();
        var right=new Vector3f(up).cross(back).normalize();
        // Preserve entity scale while keeping stalk thickness and hanging children free of non-uniform body squash.
        float entityScale=mother.getScale();
        pose.pushPose();
        var placed=pose.last().pose();
        placed.set(right.x*entityScale,right.y*entityScale,right.z*entityScale,0,
                up.x*entityScale,up.y*entityScale,up.z*entityScale,0,
                back.x*entityScale,back.y*entityScale,back.z*entityScale,0,
                rootCam.x,rootCam.y,rootCam.z,1);
        pose.last().normal().set(right.x,right.y,right.z,up.x,up.y,up.z,back.x,back.y,back.z);
        pose.translate(-root.x,-root.y,-root.z);
        int total=stalks.size();
        double now=mother.ageTicks()+partialTick;
        for(int s=0;s<total;s++){
            var stalk=stalks.get(s);
            var sway=StemSway.of(mother,stalk.seed());
            var seat=sway.easeSeat(FamilyGeometry.seat(total,s),now);
            // Drive sway from the rigid tip position so both body translation and head pitch/yaw/nod whip the tip behind the pinned root.
            var tipArc=StemLine.of(stalk.count(),stalk.progress()>0?FamilyGeometry.extension(stalk.progress()):0,scale,stalk.variation(),mother.getVariant(),seat).points();
            if(!tipArc.isEmpty()){
                var tipLocal=tipArc.getLast();
                var tipCam=pose.last().pose().transformPosition((float)tipLocal.x,(float)tipLocal.y,(float)tipLocal.z,TMP_POS);
                sway.follow(tipCam.x+camera.x,tipCam.y+camera.y,tipCam.z+camera.z,now);
            }
            renderStem(stalk.count(),stalk.progress(),scale,stalk.variation(),mother.getVariant(),stalk.born(),stalk.types(),false,
                    (float)now,stalk.stemTicks(),sway,stalk.seed(),hatRimY,stalk::childScale,seat,pose,buffers,light);
        }
        pose.popPose();
    }
    /** {@code sway}: how it hangs behind its mother's movement, none on a planted stem; {@code seed}: when its children stir; {@code drop} are the
     *  ticks since the first ripe fruit let go ({@link StemDrop}): then the stalk moves only with that, as the server reckons. */
    static void renderStem(int count,float progress,float scale,float variation,YukkuriVariant parent,int born,int types,boolean spent,
                           float ticks,float drop,StemSway sway,int seed,double hatRimY,IntFunction<Float> birthSizes,PoseStack pose,MultiBufferSource buffers,int light){
        renderStem(count,progress,scale,variation,parent,born,types,spent,ticks,drop,sway,seed,hatRimY,birthSizes,FamilyGeometry.Seat.CENTER,pose,buffers,light);
    }
    static void renderStem(int count,float progress,float scale,float variation,YukkuriVariant parent,int born,int types,boolean spent,
                           float ticks,float drop,StemSway sway,int seed,double hatRimY,IntFunction<Float> birthSizes,FamilyGeometry.Seat seat,PoseStack pose,MultiBufferSource buffers,int light){
        if(count<1||!Float.isFinite(progress)||!spent&&progress<=0)return;
        // The visible stem grows only from actual gestation progress, never from a fresh reservation: the full stalk is
        // revealed from the root, pedicels follow its tip, and fruit set once both are grown.
        var straight=StemLine.of(count,spent?1:FamilyGeometry.extension(progress),scale,variation,parent,seat);
        var stalk=straight.heavy(count,scale,variation,parent,drop,seat);
        var linear=pose.last().pose().get3x3(TMP_LINEAR);
        // It hangs still by the time the first one lets go, where the server has it.
        float free=1-(float)Mth.smoothstep(Math.clamp((drop+28)/22,0,1));
        if(free>0&&Math.abs(linear.determinant())>1e-9f){
            var push=TMP_POS.set(0);if(sway!=null)push.set(sway.stalk(0),sway.stalk(1),sway.stalk(2));
            TMP_BACK.set(linear).invert().transform(push).add(StemSway.tug(seed,count,born,ticks,progress),0,0).mul(free);
            stalk=stalk.pushed(push.x,push.y,push.z);
        }
        int[][] tones=spent&&born==(1<<count)-1?WITHERED:LIVE;
        var stemBuffer=buffers.getBuffer(WHITE_CUTOUT);
        int knots=0;for(int i=0;i<count;i++)knots|=3<<StemLine.ring(count,i);
        sweep(pose,stemBuffer,stalk.points(),stalk.radii(),knots,light,tones);
        float extension=spent?1:FamilyGeometry.extension(progress);
        for(var leaf:LEAVES)leaf(pose,stemBuffer,stalk,leaf,scale*Math.clamp((extension-leaf.at())/.2,0,1),seat,light,tones);
        tendril(pose,stemBuffer,stalk,scale*Math.clamp((extension-TENDRIL.at())/.2,0,1),seat,light,tones);
        ensureFruits(count);
        int fruitCount=0;
        for(int i=0;i<count;i++) {
            boolean empty=(born&(1<<i))!=0;
            var child=VARIANTS[Math.min(VARIANTS.length-1,(types>>(i*4))&15)];
            Vec3 socket=FamilyGeometry.socket(count,i,scale,variation,parent,seat);
            double share=straight.fraction(socket);
            float grown=spent?1:FamilyGeometry.pedicelGrowth(progress,share);
            if(grown<=0)continue;
            socket=stalk.at(share);
            float birthScale=birthSizes.apply(i),childScale=empty?0:FamilyGeometry.fruitScale(progress,count,i,birthScale);
            Vec3 anchor=FamilyGeometry.hangingAnchor(child,childScale);
            Vec3 hangPoint=socket.add(FamilyGeometry.hangOffset(count,i,scale,seat).scale(grown));
            // The lower part hangs along world gravity (swung by sway and lag), whatever tilt the mother's root carries.
            Vector3f down=hang(linear,sway,i,free,empty?0:free*StemSway.stir(seed,i,ticks,progress),empty?STILL:StemDrop.swing(count,i,drop,ticks));
            double length=childScale>0?FamilyGeometry.pedicel(count,i,scale,child,childScale)*StemDrop.stretch(i,drop)
                    :FamilyGeometry.pendant(count,i,scale)*(empty?StemDrop.stub(drop-StemDrop.release(i)):grown);
            if(Double.isFinite(hatRimY)){
                float worldSocketY=pose.last().pose().transformPosition(TMP_POS.set((float)hangPoint.x,(float)hangPoint.y,(float)hangPoint.z)).y;
                float worldDown=linear.transform(TMP_POS.set(down)).y;
                if(worldDown<-1e-5f)length=Math.min(length,Math.max(0,(worldSocketY-hatRimY-anchor.y*linear.m11())/-worldDown));
            }
            double hx=hangPoint.x+down.x*length,hy=hangPoint.y+down.y*length,hz=hangPoint.z+down.z*length;
            // One continuous twig: it leaves the stalk outward and a little upward, then bends into the drop; an only child's goes on from the end.
            double ox=(hangPoint.x-socket.x)*.8,oy=(hangPoint.y-socket.y)*.8+LIFT*scale,oz=(hangPoint.z-socket.z)*.8,bend=.7;
            if(count==1){var end=stalk.points().getLast().subtract(stalk.points().get(stalk.points().size()-2)).normalize().scale(FamilyGeometry.pendant(count,i,scale)*.5);ox=end.x;oy=end.y;oz=end.z;bend=.5;}
            fillBezier(socket.x,socket.y,socket.z,socket.x+ox,socket.y+oy,socket.z+oz,
                    hx-down.x*length*bend,hy-down.y*length*bend,hz-down.z*length*bend,hx,hy,hz,PEDICEL_SEGMENTS);
            pedicelRadii(scale*variation*(empty?.8:.5+.5*grown));
            sweepPoints(pose,stemBuffer,PEDICEL_SEGMENTS+1,PEDICEL_RADII,0,light,tones);
            if(childScale<=0)continue;
            queuedChild[fruitCount]=child;queuedScale[fruitCount]=childScale;
            queuedLook[fruitCount]=IndividualLook.inLitter(child.assetId(),types,i);
            queuedHeadX[fruitCount]=hx;queuedHeadY[fruitCount]=hy;queuedHeadZ[fruitCount]=hz;
            queuedAnchorX[fruitCount]=anchor.x;queuedAnchorY[fruitCount]=anchor.y;queuedAnchorZ[fruitCount]=anchor.z;
            queuedDownX[fruitCount]=down.x;queuedDownY[fruitCount]=down.y;queuedDownZ[fruitCount]=down.z;
            pose.pushPose();pose.translate(hx,hy,hz);pose.mulPose(TMP_ROT.rotationTo(0,-1,0,down.x,down.y,down.z));
            cap(pose,stemBuffer,child,childScale/16,1,i,light,tones);pose.popPose();
            fruitCount++;
        }
        // Opaque depth-tested cutout passes: draw all fruits after the single WHITE stalk/pedicel batch.
        for(int f=0;f<fruitCount;f++){
            float childScale=queuedScale[f];
            pose.pushPose();
            pose.translate(queuedHeadX[f],queuedHeadY[f],queuedHeadZ[f]);
            pose.mulPose(TMP_ROT.rotationTo(0,-1,0,queuedDownX[f],queuedDownY[f],queuedDownZ[f]));
            pose.translate(-queuedAnchorX[f],-queuedAnchorY[f],-queuedAnchorZ[f]);
            pose.scale(childScale,childScale,childScale);
            var child=queuedChild[f];
            var skin=buffers.getBuffer(fruitMaterial(child));
            YukkuriModel.get(child.assetId()).renderFruit(queuedLook[f],pose,skin,light,OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
    }
    /** The withered stem a dead mother keeps (art/props/family-life/stem_growth.py remains_pose): the part grown by death,
     *  rooted at {@code root} on the corpse, shrivelled, browned and wilting along its length; pedicels limp and splayed,
     *  unripe fruit shrunk at their death size. */
    static void renderRemains(RemainsStem stem,Vec3 root,float roll,boolean folded,int rot,PoseStack pose,MultiBufferSource buffers,int light) {
        var look=RemainsAssets.stem();
        if(look==null)return;
        float p=stem.progress(),scale=stem.growthScale(),unit=stem.entityScale(),variation=stem.variation();
        int count=stem.count();
        var seat=stem.seat();
        var stalk=StemLine.of(count,FamilyGeometry.extension(p),scale,variation,stem.mother(),seat);
        var origin=FamilyGeometry.root(stem.mother()).scale(scale).add(seat.right()*scale,0,0);
        float turn=(float)-Math.toRadians(roll);
        var relative=stalk.points().stream().map(q->q.subtract(origin).scale(unit).zRot(turn)).toList();
        int n=relative.size();
        double[] along=new double[n],radii=new double[n];
        for(int k=0;k<n;k++){along[k]=stalk.along()[k]*unit;radii[k]=stalk.radii()[k]*unit*look.thickness();}
        double total=stalk.length()*unit;
        var curve=folded?fold(root,relative,along,total)
                :StemLine.wilt(root,relative,along,total,radii,look.droop()*FamilyGeometry.length(count,variation),look.steepest());
        var raw=look.colour();double fade=rot>0?.5:1;
        int[][] tones=dry(new double[]{Mth.lerp(fade,105,raw[0]),Mth.lerp(fade,105,raw[1]),Mth.lerp(fade,105,raw[2])});
        var stemBuffer=buffers.getBuffer(WHITE_CUTOUT);
        int knots=0;for(int i=0;i<count;i++)knots|=3<<StemLine.ring(count,i);
        sweep(pose,stemBuffer,curve,radii,knots,light,tones);
        Vec3 shrivel=look.shrivel();
        ensureFruits(count);
        int fruitCount=0;
        for(int i=0;i<count;i++){
            if(!stem.attached(i))continue;
            Vec3 living=FamilyGeometry.socket(count,i,scale,variation,stem.mother(),seat);
            double fraction=stalk.fraction(living);
            float grown=FamilyGeometry.pedicelGrowth(p,fraction);
            if(grown<=0)continue;
            var child=stem.child(i);
            float size=FamilyGeometry.fruitScale(p,count,i,stem.birthScale(i));
            Vec3 socket=StemLine.pointAt(curve,along,fraction*total);
            Vec3 anchor=FamilyGeometry.hangingAnchor(child,size).multiply(shrivel);
            double length=(grown*(FamilyGeometry.pendant(count,i,scale)+FamilyGeometry.hangOffset(count,i,scale,seat).length())+(size>0?FamilyGeometry.hangClearance(child,size)*shrivel.y-anchor.y:0))*unit*look.slack();
            anchor=anchor.scale(unit);
            fillLimp(socket,length,anchor.y,(count-1-i)%2==0?1:-1,look.splay());
            pedicelRadii(scale*variation*unit*look.thickness()*(.5+.5*grown));
            sweepPoints(pose,stemBuffer,PEDICEL_SEGMENTS+1,PEDICEL_RADII,0,light,tones);
            if(size<=0)continue;
            queuedChild[fruitCount]=child;queuedScale[fruitCount]=size;
            queuedLook[fruitCount]=IndividualLook.inLitter(child.assetId(),stem.types(),i);
            queuedHeadX[fruitCount]=px[PEDICEL_SEGMENTS];queuedHeadY[fruitCount]=py[PEDICEL_SEGMENTS];queuedHeadZ[fruitCount]=pz[PEDICEL_SEGMENTS];
            queuedAnchorX[fruitCount]=anchor.x;queuedAnchorY[fruitCount]=anchor.y;queuedAnchorZ[fruitCount]=anchor.z;
            pose.pushPose();pose.translate(px[PEDICEL_SEGMENTS],py[PEDICEL_SEGMENTS],pz[PEDICEL_SEGMENTS]);
            cap(pose,stemBuffer,child,size*unit/16,shrivel.y,i,light,tones);pose.popPose();
            fruitCount++;
        }
        // All opaque WHITE twigs finish before any fruit cutout buffer is acquired.
        for(int f=0;f<fruitCount;f++){
            var child=queuedChild[f];float size=queuedScale[f];
            pose.pushPose();
            pose.translate(queuedHeadX[f]-queuedAnchorX[f],queuedHeadY[f]-queuedAnchorY[f],queuedHeadZ[f]-queuedAnchorZ[f]);
            pose.scale((float)(size*unit*shrivel.x),(float)(size*unit*shrivel.y),(float)(size*unit*shrivel.z));
            var skin=buffers.getBuffer(RenderType.entityCutoutNoCull(RemainsAssets.stemFruit(child.assetId())));
            YukkuriModel.get(child.assetId()).renderFruit(queuedLook[f],pose,skin,light,OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
    }

    /** Thick at the stalk, thin behind it and a little thicker again where the child hangs. */
    private static void pedicelRadii(double scale){
        for(int k=0;k<=PEDICEL_SEGMENTS;k++){
            double at=3.0*k/PEDICEL_SEGMENTS;int i=Math.min(2,(int)at);PEDICEL_RADII[k]=Mth.lerp(at-i,PEDICEL[i],PEDICEL[i+1])/16*scale;
        }
    }
    private static void leaf(PoseStack pose,VertexConsumer buffer,StemLine stalk,Leaf leaf,double size,FamilyGeometry.Seat seat,int light,int[][] tones){
        if(size<=0)return;
        var at=stalk.at(leaf.at());var rows=leaf.rows();
        for(int k=1;k<rows.length;k++){
            sheet(pose,buffer,at,size,seat.orient(rows[k-1][0]),seat.orient(rows[k][0]),seat.orient(rows[k][1]),seat.orient(rows[k-1][1]),light,tones[k==2?LIGHT:BASE]);
            sheet(pose,buffer,at,size,seat.orient(rows[k-1][0]),seat.orient(rows[k-1][2]),seat.orient(rows[k][2]),seat.orient(rows[k][0]),light,tones[k==2?GLEAM:LIGHT]);
        }
    }
    private static void tendril(PoseStack pose,VertexConsumer buffer,StemLine stalk,double size,FamilyGeometry.Seat seat,int light,int[][] tones){
        if(size<=0)return;
        var at=stalk.at(TENDRIL.at());int n=TENDRIL.points().length;ensureSweep(n);
        for(int k=0;k<n;k++){var p=seat.orient(TENDRIL.points()[k]);px[k]=at.x+p.x*size;py[k]=at.y+p.y*size;pz[k]=at.z+p.z*size;sweepRadii[k]=TENDRIL.radii()[k]*size;}
        sweepPoints(pose,buffer,n,sweepRadii,0,light,tones);
    }
    /** Green leaflets on the crown of a child whose hanging point is the origin; {@code size} in blocks a model unit. */
    private static void cap(PoseStack pose,VertexConsumer buffer,YukkuriVariant child,double size,double flat,int index,int light,int[][] tones){
        double top=CAPS[child.ordinal()][0]*size*flat,wide=CAPS[child.ordinal()][1]*size,lift=.03/16;
        for(int k=0;k<SEPALS;k++){
            double a=index*1.3+k*2*Math.PI/SEPALS,x=Math.cos(a)*wide,z=Math.sin(a)*wide,ax=-z*.3,az=x*.3;
            var last=pose.last();var mat=last.pose();int[] c=tones[(k&1)==1?LIGHT:BASE];float nx=(float)Math.cos(a)*.4f,nz=(float)Math.sin(a)*.4f;
            vertex(last,mat,buffer,0,top+lift*2,0,nx,.9f,nz,0,0,light,c[0],c[1],c[2]);
            vertex(last,mat,buffer,x*.5+ax,top+lift,z*.5+az,nx,.9f,nz,0,1,light,c[0],c[1],c[2]);
            vertex(last,mat,buffer,x,top-wide*.45,z,nx,.9f,nz,1,1,light,c[0],c[1],c[2]);
            vertex(last,mat,buffer,x*.5-ax,top+lift,z*.5-az,nx,.9f,nz,1,0,light,c[0],c[1],c[2]);
        }
    }
    /** A flat piece seen from both sides, lit from above. */
    private static void sheet(PoseStack pose,VertexConsumer buffer,Vec3 at,double size,Vec3 a,Vec3 b,Vec3 c,Vec3 d,int light,int[] colour){
        double ex=c.x-a.x,ey=c.y-a.y,ez=c.z-a.z,fx=d.x-b.x,fy=d.y-b.y,fz=d.z-b.z,x=ey*fz-ez*fy,y=ez*fx-ex*fz,z=ex*fy-ey*fx;
        double l=Math.sqrt(x*x+y*y+z*z)*(y<0?-1:1);if(Math.abs(l)<1e-12)return;x/=l;y/=l;z/=l;
        var last=pose.last();var mat=last.pose();int r=colour[0],g=colour[1],o=colour[2];
        vertex(last,mat,buffer,at.x+a.x*size,at.y+a.y*size,at.z+a.z*size,x,y,z,0,0,light,r,g,o);
        vertex(last,mat,buffer,at.x+b.x*size,at.y+b.y*size,at.z+b.z*size,x,y,z,0,1,light,r,g,o);
        vertex(last,mat,buffer,at.x+c.x*size,at.y+c.y*size,at.z+c.z*size,x,y,z,1,1,light,r,g,o);
        vertex(last,mat,buffer,at.x+d.x*size,at.y+d.y*size,at.z+d.z*size,x,y,z,1,0,light,r,g,o);
    }
    /** The end of a cut stalk, from where it stands to where the drawn one begins. */
    static void cutEnd(List<Vec3> points,double radius,boolean withered,PoseStack pose,MultiBufferSource buffers,int light){
        var radii=new double[points.size()];java.util.Arrays.fill(radii,radius);
        sweep(pose,buffers.getBuffer(WHITE_CUTOUT),points,radii,0,light,withered?WITHERED:LIVE);
    }
    /** Without room in front of the corpse the stalk lies back along the body. */
    private static List<Vec3> fold(Vec3 root,List<Vec3> relative,double[] along,double total) {
        List<Vec3> out=new ArrayList<>(relative.size());
        for(int k=0;k<relative.size();k++){var q=relative.get(k);out.add(root.add(q.x*.35,-root.y*along[k]/total*.8,-q.z*.45));}
        return out;
    }
    /** A slack pedicel of this length from the socket, splayed from plumb to one side across the stalk's vertical plane
     *  (which wilting keeps); when the fruit's base ({@code rest} below the pedicel end) would reach the ground the rest of
     *  its length lays the fruit out beside the stalk. The path sags between them; its last point is the pedicel end. */
    private static void fillLimp(Vec3 socket,double length,double rest,int side,double splay) {
        double drop=Math.min(length*Math.cos(splay),Math.max(0,socket.y-rest)),out=Math.sqrt(Math.max(0,length*length-drop*drop));
        double tipX=socket.x+side*out,tipY=Math.max(socket.y-drop,rest),tipZ=socket.z;
        double ddx=tipX-socket.x,ddy=tipY-socket.y,ddz=tipZ-socket.z;
        double chord=Math.sqrt(ddx*ddx+ddy*ddy+ddz*ddz);
        double ctrlX=(socket.x+tipX)*.5,ctrlY=Math.max((socket.y+tipY)*.5-.2*chord-.5*Math.max(0,length-chord),0),ctrlZ=(socket.z+tipZ)*.5;
        ensureSweep(PEDICEL_SEGMENTS+1);
        for(int k=0;k<=PEDICEL_SEGMENTS;k++){
            double t=k/(double)PEDICEL_SEGMENTS,s=1-t,s2=s*s,st2=2*s*t,t2=t*t;
            px[k]=socket.x*s2+ctrlX*st2+tipX*t2;
            py[k]=socket.y*s2+ctrlY*st2+tipY*t2;
            pz[k]=socket.z*s2+ctrlZ*st2+tipZ*t2;
        }
    }
    /** Local direction of a hanging pedicel: world down, swung behind the mother's movement, by the child's stirring and by what a ripe one does (forward and to the right). */
    private static Vector3f hang(Matrix3f linear,StemSway sway,int index,float free,float stir,float[] own) {
        if(Math.abs(linear.determinant())<1e-9f)return TMP_DOWN.set(0,-1,0);
        Vector3f forward=linear.transform(TMP_FWD.set(0,0,-1)).mul(1,0,1),right=linear.transform(TMP_RIGHT.set(1,0,0)).mul(1,0,1);
        if(forward.lengthSquared()>1e-8f)forward.normalize();
        if(right.lengthSquared()>1e-8f)right.normalize();
        Vector3f swing=TMP_SWING.set(forward).mul(own[0]+stir*.4f).fma(own[1]+stir,right);
        if(sway!=null)swing.add((float)sway.child(index,0)*free,0,(float)sway.child(index,2)*free);
        return TMP_INV.set(linear).invert().transform(TMP_DOWN.set(swing.x,-1,swing.z)).normalize();
    }
    private static void fillBezier(double p0x,double p0y,double p0z,double p1x,double p1y,double p1z,
                                   double p2x,double p2y,double p2z,double p3x,double p3y,double p3z,int segments){
        ensureSweep(segments+1);
        for(int k=0;k<=segments;k++){
            double t=k/(double)segments,s=1-t,s3=s*s*s,s2t=3*s*s*t,st2=3*s*t*t,t3=t*t*t;
            px[k]=p0x*s3+p1x*s2t+p2x*st2+p3x*t3;
            py[k]=p0y*s3+p1y*s2t+p2y*st2+p3y*t3;
            pz[k]=p0z*s3+p1z*s2t+p2z*st2+p3z*t3;
        }
    }
    static List<Vec3> bezier(Vec3 p0,Vec3 p1,Vec3 p2,Vec3 p3,int segments) {
        List<Vec3> points=new ArrayList<>(segments+1);
        for(int k=0;k<=segments;k++){
            double t=k/(double)segments,s=1-t;
            points.add(p0.scale(s*s*s).add(p1.scale(3*s*s*t)).add(p2.scale(3*s*t*t)).add(p3.scale(t*t*t)));
        }
        return points;
    }
    /** A continuous tube along a polyline with a radius per point, with rings carried by parallel transport so bends never crease.
     *  {@code knots}: the bits of the rings that are knots. */
    private static void sweep(PoseStack pose,VertexConsumer buffer,List<Vec3> points,double[] radii,int knots,int light,int[][] tones) {
        int n=points.size();if(n<2)return;
        ensureSweep(n);
        for(int k=0;k<n;k++){var p=points.get(k);px[k]=p.x;py[k]=p.y;pz[k]=p.z;}
        sweepPoints(pose,buffer,n,radii,knots,light,tones);
    }
    private static int grain(int ring,int facet){return ((ring*73856093)^(facet*19349663))>>>3;}
    /** Which tone a facet has: by the side it is on, a little uneven, lighter at a knot. */
    private static int tone(int ring,int facet,boolean knot){
        int band=BAND[facet];
        if(knot)return band==SHADOW?BASE:KNOT;
        if(band==GLEAM)return grain(ring,11)%3!=0?GLEAM:LIGHT;
        int r=grain(ring,facet)%7;return r==0?band-1:r==1?Math.min(LIGHT,band+1):band;
    }
    private static void sweepPoints(PoseStack pose,VertexConsumer buffer,int n,double[] radii,int knots,int light,int[][] tones) {
        if(n<2)return;
        for(int k=0;k<n;k++){
            int hi=Math.min(n-1,k+1),lo=Math.max(0,k-1);
            double dx=px[hi]-px[lo],dy=py[hi]-py[lo],dz=pz[hi]-pz[lo];
            double sq=dx*dx+dy*dy+dz*dz;
            if(sq<1e-14){
                if(k>0){tx[k]=tx[k-1];ty[k]=ty[k-1];tz[k]=tz[k-1];}
                else{tx[k]=0;ty[k]=-1;tz[k]=0;}
            }else{
                double l=Math.sqrt(sq);
                if(l<1e-4){tx[k]=0;ty[k]=0;tz[k]=0;}
                else{tx[k]=dx/l;ty[k]=dy/l;tz[k]=dz/l;}
            }
        }
        // The first facet begins at her right, so the bands of light and shade lie along the stalk.
        double refX=Math.abs(tx[0])<.9?1:0,refZ=1-refX,along=refX*tx[0]+refZ*tz[0];
        double ux=refX-tx[0]*along,uy=-ty[0]*along,uz=refZ-tz[0]*along;
        double ul=Math.sqrt(ux*ux+uy*uy+uz*uz);
        if(ul<1e-4){ux=0;uy=0;uz=0;}else{ux/=ul;uy/=ul;uz/=ul;}
        for(int k=0;k<n;k++){
            double tkx=tx[k],tky=ty[k],tkz=tz[k];
            if(k>0){
                double d=ux*tkx+uy*tky+uz*tkz;
                double prx=ux-tkx*d,pry=uy-tky*d,prz=uz-tkz*d;
                double psq=prx*prx+pry*pry+prz*prz;
                if(psq>1e-12){
                    double pl=Math.sqrt(psq);
                    if(pl<1e-4){ux=0;uy=0;uz=0;}else{ux=prx/pl;uy=pry/pl;uz=prz/pl;}
                }
            }
            double vx=tky*uz-tkz*uy,vy=tkz*ux-tkx*uz,vz=tkx*uy-tky*ux;
            double vl=Math.sqrt(vx*vx+vy*vy+vz*vz);
            if(vl<1e-4){vx=0;vy=0;vz=0;}else{vx/=vl;vy/=vl;vz/=vl;}
            double r=radii[k],pkx=px[k],pky=py[k],pkz=pz[k];
            int base=k*SIDES;
            for(int j=0;j<SIDES;j++){
                double c=COS[j],s=SIN[j];
                double nkx=ux*c+vx*s,nky=uy*c+vy*s,nkz=uz*c+vz*s;
                nx[base+j]=nkx;ny[base+j]=nky;nz[base+j]=nkz;
                rx[base+j]=pkx+nkx*r;ry[base+j]=pky+nky*r;rz[base+j]=pkz+nkz*r;
            }
        }
        var last=pose.last();var mat=last.pose();
        for(int k=1;k<n;k++){
            int b0=(k-1)*SIDES,b1=k*SIDES;boolean knot=k<32&&(knots>>k&1)!=0;
            for(int j=0;j<SIDES;j++){
                int m=(j+1)%SIDES;int[] c=tones[tone(k,j,knot)];
                // Lit mostly from above like other plants: the tones already tell the lit side from the shaded one.
                double fx=nx[b1+j]+nx[b1+m],fy=ny[b1+j]+ny[b1+m]+UPWARD,fz=nz[b1+j]+nz[b1+m],fl=Math.sqrt(fx*fx+fy*fy+fz*fz);
                if(fl<1e-6)continue;
                fx/=fl;fy/=fl;fz/=fl;
                vertex(last,mat,buffer,rx[b0+j],ry[b0+j],rz[b0+j],fx,fy,fz,0,0,light,c[0],c[1],c[2]);
                vertex(last,mat,buffer,rx[b1+j],ry[b1+j],rz[b1+j],fx,fy,fz,0,1,light,c[0],c[1],c[2]);
                vertex(last,mat,buffer,rx[b1+m],ry[b1+m],rz[b1+m],fx,fy,fz,1,1,light,c[0],c[1],c[2]);
                vertex(last,mat,buffer,rx[b0+m],ry[b0+m],rz[b0+m],fx,fy,fz,1,0,light,c[0],c[1],c[2]);
            }
        }
        int cr=tones[LIGHT][0],cg=tones[LIGHT][1],cb=tones[LIGHT][2];
        // Closed ends keep the narrow twig solid from close viewpoints.
        double bx=-tx[0],by=-ty[0],bz=-tz[0],fx=tx[n-1],fy=ty[n-1],fz=tz[n-1];
        int lastBase=(n-1)*SIDES;
        for(int j=0;j<SIDES;j++){
            int m=(j+1)%SIDES;
            vertex(last,mat,buffer,px[0],py[0],pz[0],bx,by,bz,.5f,.5f,light,cr,cg,cb);
            vertex(last,mat,buffer,rx[m],ry[m],rz[m],bx,by,bz,1,0,light,cr,cg,cb);
            vertex(last,mat,buffer,rx[j],ry[j],rz[j],bx,by,bz,0,0,light,cr,cg,cb);
            vertex(last,mat,buffer,px[0],py[0],pz[0],bx,by,bz,.5f,.5f,light,cr,cg,cb);
            vertex(last,mat,buffer,px[n-1],py[n-1],pz[n-1],fx,fy,fz,.5f,.5f,light,cr,cg,cb);
            vertex(last,mat,buffer,rx[lastBase+j],ry[lastBase+j],rz[lastBase+j],fx,fy,fz,0,0,light,cr,cg,cb);
            vertex(last,mat,buffer,rx[lastBase+m],ry[lastBase+m],rz[lastBase+m],fx,fy,fz,1,0,light,cr,cg,cb);
            vertex(last,mat,buffer,px[n-1],py[n-1],pz[n-1],fx,fy,fz,.5f,.5f,light,cr,cg,cb);
        }
    }
    private static void vertex(PoseStack.Pose last,org.joml.Matrix4f mat,VertexConsumer buffer,double x,double y,double z,
                               double vx,double vy,double vz,float u,float v,int light,int cr,int cg,int cb) {
        buffer.addVertex(mat,(float)x,(float)y,(float)z)
                .setColor(cr,cg,cb,255).setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                .setNormal(last,(float)vx,(float)vy,(float)vz);
    }
    private FamilyRenderer() {}
}
