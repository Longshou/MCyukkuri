package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import io.github.longshou.mcyukkuri.entity.YukkuriView;
import io.github.longshou.mcyukkuri.family.FamilyGeometry;
import io.github.longshou.mcyukkuri.family.RemainsStem;
import io.github.longshou.mcyukkuri.family.StemDrop;
import io.github.longshou.mcyukkuri.family.StemLine;
import java.util.function.IntFunction;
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
    private static final ResourceLocation WHITE=ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png");
    private static final RenderType WHITE_CUTOUT=RenderType.entityCutoutNoCull(WHITE);
    private static final YukkuriVariant[] VARIANTS=YukkuriVariant.values();
    private static final RenderType[] FRUIT_CUTOUT=new RenderType[VARIANTS.length];
    private static final int[] LIVE_COLOR={66,186,57},WITHERED_COLOR={157,135,79},ROT_COLOR=new int[3];
    private static final double[] COS=new double[8],SIN=new double[8];
    static {
        for(int j=0;j<8;j++){double a=j*Math.PI/4;COS[j]=Math.cos(a);SIN[j]=Math.sin(a);}
    }
    // Render-thread scratch buffers for tube sweeping and two-pass opaque batching.
    private static double[] px=new double[32],py=new double[32],pz=new double[32],sweepRadii=new double[32];
    private static double[] tx=new double[32],ty=new double[32],tz=new double[32];
    private static double[] rx=new double[256],ry=new double[256],rz=new double[256];
    private static double[] nx=new double[256],ny=new double[256],nz=new double[256];
    private static YukkuriVariant[] queuedChild=new YukkuriVariant[8];
    private static float[] queuedScale=new float[8];
    private static double[] queuedHeadX=new double[8],queuedHeadY=new double[8],queuedHeadZ=new double[8];
    private static double[] queuedAnchorX=new double[8],queuedAnchorY=new double[8],queuedAnchorZ=new double[8];
    private static float[] queuedDownX=new float[8],queuedDownY=new float[8],queuedDownZ=new float[8];
    private static final int PEDICEL_SEGMENTS=10;
    private static final double[] PEDICEL_RADII=new double[PEDICEL_SEGMENTS+1];
    private static final double[] RAD_PAIR=new double[2];
    private static final Matrix3f TMP_LINEAR=new Matrix3f(),TMP_INV=new Matrix3f();
    private static final Vector3f TMP_FWD=new Vector3f(),TMP_RIGHT=new Vector3f(),TMP_ALSO=new Vector3f(),TMP_SWING=new Vector3f(),TMP_DOWN=new Vector3f(),TMP_POS=new Vector3f();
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
        rx=new double[c*8];ry=new double[c*8];rz=new double[c*8];
        nx=new double[c*8];ny=new double[c*8];nz=new double[c*8];
    }
    private static void ensureFruits(int count){
        if(count<=queuedChild.length)return;
        int c=Math.max(count,queuedChild.length*2);
        queuedChild=new YukkuriVariant[c];queuedScale=new float[c];
        queuedHeadX=new double[c];queuedHeadY=new double[c];queuedHeadZ=new double[c];
        queuedAnchorX=new double[c];queuedAnchorY=new double[c];queuedAnchorZ=new double[c];
        queuedDownX=new float[c];queuedDownY=new float[c];queuedDownZ=new float[c];
    }
    // Hanging fruit swing like pendulums about their sockets (project design), only from real motion: a sway that grows
    // with the mother's actual travel (walking, hopping) and a lag opposite it. A still mother's fruit hang plumb until they
    // are ripe and heavy (StemDrop). Display only; the fruit's rest point is FamilyGeometry.childBase.
    private static final float SWAY_PERIOD_TICKS=46,SWAY_FORE=.13f,SWAY_SIDE=.05f,TRAVEL_LAG=1.6f,MAX_SWING=.32f;
    private static final float[] STILL={0,0};
    static boolean visible(YukkuriView mother) {
        return mother.broodCount() > 0 && mother.isAlive() && !mother.profile().houseBody();
    }

    static void render(YukkuriView mother,float partialTick,PoseStack pose,MultiBufferSource buffers,int light) {
        int count=mother.broodCount();
        float progress=mother.broodProgress(partialTick),scale=mother.growthScale(),variation=mother.broodVariation();
        int types=0;for(int i=0;i<count;i++)types|=mother.broodVariant(i).ordinal()<<(i*4);
        Vec3 travel=mother.position().subtract(mother.getPosition(0));
        // The solid rim is the minimum height of a hanging fruit while the hull tilts.
        var hat=mother.vehicleHat();
        float floor=hat==null?Float.NEGATIVE_INFINITY:(float)((hat.getPosition(partialTick).y
                +hat.profile().rimY()*hat.hullScale()/16-mother.getPosition(partialTick).y)/mother.getScale());
        renderStem(count,progress,scale,variation,mother.getVariant(),mother.broodBornMask(),types,mother.hasSpentStem(),
                mother.ageTicks()+partialTick,mother.stemTicks(partialTick),travel,1,floor,mother::birthChildScale,pose,buffers,light);
    }
    /** {@code sway} scales the motion pendulum (0 keeps a planted stem plumb); {@code travel} is the mother's last tick of movement; {@code drop} are the
     *  ticks since the first ripe fruit let go ({@link StemDrop}). */
    static void renderStem(int count,float progress,float scale,float variation,YukkuriVariant parent,int born,int types,boolean spent,
                           float ticks,float drop,Vec3 travel,float sway,float floor,IntFunction<Float> birthSizes,PoseStack pose,MultiBufferSource buffers,int light){
        if(count<1||!Float.isFinite(progress)||!spent&&progress<=0)return;
        // The visible stem grows only from actual gestation progress, never from a fresh reservation: the full stalk is
        // revealed from the root, pedicels follow its tip, and fruit set once both are grown.
        var straight=StemLine.of(count,spent?1:FamilyGeometry.extension(progress),scale,variation,parent);
        var stalk=straight.heavy(count,scale,variation,parent,drop);
        int[] color=spent&&born==(1<<count)-1?WITHERED_COLOR:LIVE_COLOR;
        var stemBuffer=buffers.getBuffer(WHITE_CUTOUT);
        sweep(pose,stemBuffer,stalk.points(),stalk.radii(),light,color);
        var arc=FamilyGeometry.arc(count,scale,variation,parent);
        var linear=pose.last().pose().get3x3(TMP_LINEAR);
        ensureFruits(count);
        int fruitCount=0;
        for(int i=0;i<count;i++) {
            boolean empty=(born&(1<<i))!=0;
            var child=VARIANTS[Math.min(VARIANTS.length-1,(types>>(i*4))&15)];
            Vec3 socket=FamilyGeometry.socket(count,i,scale,variation,parent);
            double share=straight.fraction(socket);double[] radius=pedicelRadii(count,i,variation,scale,arc,socket,1);
            float grown=spent?1:FamilyGeometry.pedicelGrowth(progress,share);
            if(drop>StemDrop.HEAVY)socket=stalk.at(share);
            if(grown<=0)continue;
            float birthScale=birthSizes.apply(i),childScale=empty?0:FamilyGeometry.fruitScale(progress,count,i,birthScale);
            Vec3 anchor=FamilyGeometry.hangingAnchor(child,childScale);
            Vec3 hangPoint=socket.add(FamilyGeometry.hangOffset(count,i,scale).scale(grown));
            // The lower part hangs along world gravity (swung by sway and lag), whatever tilt the mother's root carries.
            Vector3f down=hang(linear,ticks,travel,i,sway,empty?STILL:StemDrop.swing(count,i,drop,ticks));
            double length=childScale>0?FamilyGeometry.pedicel(scale,child,childScale)*StemDrop.stretch(i,drop)
                    :FamilyGeometry.pendant(scale)*(empty?StemDrop.stub(drop-StemDrop.release(i)):grown);
            if(Float.isFinite(floor)){
                float worldSocketY=linear.transform(TMP_POS.set((float)hangPoint.x,(float)hangPoint.y,(float)hangPoint.z)).y;
                float worldDown=linear.transform(TMP_POS.set(down)).y;
                length=Math.min(length,Math.max(0,(-floor+worldSocketY-anchor.y*linear.m11())/-worldDown));
            }
            double hx=hangPoint.x+down.x*length,hy=hangPoint.y+down.y*length,hz=hangPoint.z+down.z*length;
            // One continuous twig: it leaves the stalk outward and a little downward, then bends smoothly into the drop.
            double sunk=FamilyGeometry.branchDrop();Vec3 heading=FamilyGeometry.branchHeading(count,i);
            double leaveX=heading.x*Math.cos(sunk),leaveY=-Math.sin(sunk),leaveZ=heading.z*Math.cos(sunk);
            double dx=hangPoint.x-socket.x,dz=hangPoint.z-socket.z,reach=Math.sqrt(dx*dx+dz*dz);
            double r0=radius[0],r1=radius[1]*(empty?.8:.5+.5*grown);
            fillBezier(socket.x,socket.y,socket.z,
                    socket.x+leaveX*reach*.75,socket.y+leaveY*reach*.75,socket.z+leaveZ*reach*.75,
                    hx-down.x*length*.6,hy-down.y*length*.6,hz-down.z*length*.6,
                    hx,hy,hz,PEDICEL_SEGMENTS);
            for(int k=0;k<=PEDICEL_SEGMENTS;k++)PEDICEL_RADII[k]=r0+(r1-r0)*k/PEDICEL_SEGMENTS;
            sweepPoints(pose,stemBuffer,PEDICEL_SEGMENTS+1,PEDICEL_RADII,light,color);
            if(childScale<=0)continue;
            queuedChild[fruitCount]=child;queuedScale[fruitCount]=childScale;
            queuedHeadX[fruitCount]=hx;queuedHeadY[fruitCount]=hy;queuedHeadZ[fruitCount]=hz;
            queuedAnchorX[fruitCount]=anchor.x;queuedAnchorY[fruitCount]=anchor.y;queuedAnchorZ[fruitCount]=anchor.z;
            queuedDownX[fruitCount]=down.x;queuedDownY[fruitCount]=down.y;queuedDownZ[fruitCount]=down.z;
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
            YukkuriModel.get(child.assetId()).render("idle",0,pose,skin,light,OverlayTexture.NO_OVERLAY);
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
        var stalk=StemLine.of(count,FamilyGeometry.extension(p),scale,variation,stem.mother());
        var origin=FamilyGeometry.root(stem.mother()).scale(scale);
        float turn=(float)-Math.toRadians(roll);
        var relative=stalk.points().stream().map(q->q.subtract(origin).scale(unit).zRot(turn)).toList();
        int n=relative.size();
        double[] along=new double[n],radii=new double[n];
        for(int k=0;k<n;k++){along[k]=stalk.along()[k]*unit;radii[k]=stalk.radii()[k]*unit*look.thickness();}
        double total=stalk.length()*unit;
        var curve=folded?fold(root,relative,along,total)
                :StemLine.wilt(root,relative,along,total,radii,look.droop()*FamilyGeometry.length(count,variation),look.steepest());
        int[] colour=look.colour();
        if(rot>0){ROT_COLOR[0]=(colour[0]+105)/2;ROT_COLOR[1]=(colour[1]+105)/2;ROT_COLOR[2]=(colour[2]+105)/2;colour=ROT_COLOR;}
        var stemBuffer=buffers.getBuffer(WHITE_CUTOUT);
        sweep(pose,stemBuffer,curve,radii,light,colour);
        var arc=FamilyGeometry.arc(count,scale,variation,stem.mother());
        Vec3 shrivel=look.shrivel();
        ensureFruits(count);
        int fruitCount=0;
        for(int i=0;i<count;i++){
            if(!stem.attached(i))continue;
            Vec3 living=FamilyGeometry.socket(count,i,scale,variation,stem.mother());
            double fraction=stalk.fraction(living);
            float grown=FamilyGeometry.pedicelGrowth(p,fraction);
            if(grown<=0)continue;
            var child=stem.child(i);
            float size=FamilyGeometry.fruitScale(p,count,i,stem.birthScale(i));
            Vec3 socket=StemLine.pointAt(curve,along,fraction*total);
            Vec3 anchor=FamilyGeometry.hangingAnchor(child,size).multiply(shrivel);
            double length=(grown*FamilyGeometry.pendant(scale)+(size>0?FamilyGeometry.hangClearance(child,size)*shrivel.y-anchor.y:0))*unit*look.slack();
            anchor=anchor.scale(unit);
            fillLimp(socket,length,anchor.y,(count-1-i)%2==0?1:-1,look.splay());
            double[] radius=pedicelRadii(count,i,variation,scale,arc,living,grown);
            double r0=radius[0]*unit*look.thickness(),r1=radius[1]*unit*look.thickness();
            for(int k=0;k<=PEDICEL_SEGMENTS;k++)PEDICEL_RADII[k]=r0+(r1-r0)*k/PEDICEL_SEGMENTS;
            sweepPoints(pose,stemBuffer,PEDICEL_SEGMENTS+1,PEDICEL_RADII,light,colour);
            if(size<=0)continue;
            queuedChild[fruitCount]=child;queuedScale[fruitCount]=size;
            queuedHeadX[fruitCount]=px[PEDICEL_SEGMENTS];queuedHeadY[fruitCount]=py[PEDICEL_SEGMENTS];queuedHeadZ[fruitCount]=pz[PEDICEL_SEGMENTS];
            queuedAnchorX[fruitCount]=anchor.x;queuedAnchorY[fruitCount]=anchor.y;queuedAnchorZ[fruitCount]=anchor.z;
            fruitCount++;
        }
        // All opaque WHITE twigs finish before any fruit cutout buffer is acquired.
        for(int f=0;f<fruitCount;f++){
            var child=queuedChild[f];float size=queuedScale[f];
            pose.pushPose();
            pose.translate(queuedHeadX[f]-queuedAnchorX[f],queuedHeadY[f]-queuedAnchorY[f],queuedHeadZ[f]-queuedAnchorZ[f]);
            pose.scale((float)(size*unit*shrivel.x),(float)(size*unit*shrivel.y),(float)(size*unit*shrivel.z));
            var skin=buffers.getBuffer(RenderType.entityCutoutNoCull(RemainsAssets.stemFruit(child.assetId())));
            YukkuriModel.get(child.assetId()).render("idle",0,pose,skin,light,OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
    }

    /** Pedicel radius at the socket and at its end: at most 60% of the local stalk, never thinner than a third of it;
     *  a growing pedicel narrows toward its end. */
    private static double[] pedicelRadii(int count,int index,float variation,float scale,List<Vec3> arc,Vec3 socket,float grown){
        double radius=Math.min(.0075*scale,FamilyGeometry.radius(count,(index+.5)/count,variation)*scale*.6);
        int nearest=0;double best=Double.MAX_VALUE;
        for(int k=0;k<arc.size();k++){double d=arc.get(k).distanceToSqr(socket);if(d<best){best=d;nearest=k;}}
        double stalk=FamilyGeometry.radius(count,nearest/(double)(arc.size()-1),variation)*scale;
        RAD_PAIR[0]=Math.max(radius*1.15,stalk*.55);
        RAD_PAIR[1]=Math.max(radius*.72,stalk/3)*(.5+.5*grown);
        return RAD_PAIR;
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
    /** Local direction of a hanging pedicel: world down, swung by the motion sway, the travel lag and what it does of itself (forward and to the right). */
    private static Vector3f hang(Matrix3f linear,float ticks,Vec3 travel,int index,float sway,float[] own) {
        if(Math.abs(linear.determinant())<1e-9f)return TMP_DOWN.set(0,-1,0);
        Vector3f forward=linear.transform(TMP_FWD.set(0,0,-1)).mul(1,0,1),right=linear.transform(TMP_RIGHT.set(1,0,0)).mul(1,0,1);
        if(forward.lengthSquared()>1e-8f)forward.normalize();
        if(right.lengthSquared()>1e-8f)right.normalize();
        TMP_ALSO.set(forward).mul(own[0]).fma(own[1],right);
        float speed=(float)Math.min(.25,travel.length()),phase=(ticks/SWAY_PERIOD_TICKS+index*.31f)*Mth.TWO_PI,amount=sway*Math.min(1,speed*10);
        Vector3f swing=TMP_SWING.set(forward).mul(SWAY_FORE*amount*Mth.sin(phase))
                .fma(SWAY_SIDE*amount*Mth.sin(phase*.63f+index),right)
                .add((float)-travel.x*TRAVEL_LAG,0,(float)-travel.z*TRAVEL_LAG);
        float horizontal=(float)Math.sqrt(swing.x*swing.x+swing.z*swing.z);
        if(horizontal>MAX_SWING)swing.mul(MAX_SWING/horizontal);
        swing.add(TMP_ALSO);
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
    /** A continuous tapering tube along a polyline, with rings carried by parallel transport so bends never crease. */
    static void sweep(PoseStack pose,VertexConsumer buffer,List<Vec3> points,double r0,double r1,int light,int[] color) {
        int n=points.size();
        ensureSweep(n);
        for(int k=0;k<n;k++){
            var p=points.get(k);px[k]=p.x;py[k]=p.y;pz[k]=p.z;
            sweepRadii[k]=r0+(r1-r0)*k/Math.max(1,n-1);
        }
        sweepPoints(pose,buffer,n,sweepRadii,light,color);
    }
    /** As above with a radius per point. */
    static void sweep(PoseStack pose,VertexConsumer buffer,List<Vec3> points,double[] radii,int light,int[] color) {
        int n=points.size();if(n<2)return;
        ensureSweep(n);
        for(int k=0;k<n;k++){var p=points.get(k);px[k]=p.x;py[k]=p.y;pz[k]=p.z;}
        sweepPoints(pose,buffer,n,radii,light,color);
    }
    private static void sweepPoints(PoseStack pose,VertexConsumer buffer,int n,double[] radii,int light,int[] color) {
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
        double refX=Math.abs(tz[0])<.9?0:1,refZ=Math.abs(tz[0])<.9?1:0;
        double ux=ty[0]*refZ,uy=tz[0]*refX-tx[0]*refZ,uz=-ty[0]*refX;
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
            int base=k*8;
            for(int j=0;j<8;j++){
                double c=COS[j],s=SIN[j];
                double nkx=ux*c+vx*s,nky=uy*c+vy*s,nkz=uz*c+vz*s;
                nx[base+j]=nkx;ny[base+j]=nky;nz[base+j]=nkz;
                rx[base+j]=pkx+nkx*r;ry[base+j]=pky+nky*r;rz[base+j]=pkz+nkz*r;
            }
        }
        var last=pose.last();var mat=last.pose();
        int cr=color[0],cg=color[1],cb=color[2];
        for(int k=1;k<n;k++){
            int b0=(k-1)*8,b1=k*8;
            for(int j=0;j<8;j++){
                int m=(j+1)&7;
                vertex(last,mat,buffer,rx[b0+j],ry[b0+j],rz[b0+j],nx[b0+j],ny[b0+j],nz[b0+j],0,0,light,cr,cg,cb);
                vertex(last,mat,buffer,rx[b1+j],ry[b1+j],rz[b1+j],nx[b1+j],ny[b1+j],nz[b1+j],0,1,light,cr,cg,cb);
                vertex(last,mat,buffer,rx[b1+m],ry[b1+m],rz[b1+m],nx[b1+m],ny[b1+m],nz[b1+m],1,1,light,cr,cg,cb);
                vertex(last,mat,buffer,rx[b0+m],ry[b0+m],rz[b0+m],nx[b0+m],ny[b0+m],nz[b0+m],1,0,light,cr,cg,cb);
            }
        }
        // Closed ends keep the narrow twig solid from close viewpoints.
        double bx=-tx[0],by=-ty[0],bz=-tz[0],fx=tx[n-1],fy=ty[n-1],fz=tz[n-1];
        int lastBase=(n-1)*8;
        for(int j=0;j<8;j++){
            int m=(j+1)&7;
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
