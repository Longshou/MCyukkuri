package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.YukkuriVariant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** The drawn part of the full stalk (stem_growth.grow): the smoothed authored line cut at the grown fraction of its
 *  length. Each point keeps its final radius; within the tip taper behind the growing end it narrows to the tip radius. */
public record StemLine(List<Vec3> points,double[] radii,double[] along,List<Vec3> full,double[] fullAlong){
    private static final int SUBDIVISIONS=2;
    /** As steep as a weighed down stalk gets (radians below level). */
    private static final double STEEPEST=Math.toRadians(80);

    public static StemLine of(int count,float extension,float scale,float variation,YukkuriVariant parent){
        return of(count,extension,scale,variation,parent,FamilyGeometry.Seat.CENTER);
    }
    public static StemLine of(int count,float extension,float scale,float variation,YukkuriVariant parent,FamilyGeometry.Seat seat){
        var full=smooth(FamilyGeometry.arc(count,scale,variation,parent,seat),SUBDIVISIONS);
        int n=full.size();
        double[] s=new double[n];
        for(int k=1;k<n;k++)s[k]=s[k-1]+full.get(k).distanceTo(full.get(k-1));
        var thick=FamilyGeometry.radii(count,scale,variation);double r1=thick[thick.length-1];
        double end=extension*s[n-1],taper=FamilyGeometry.tipTaper()*scale;
        List<Vec3> points=new ArrayList<>();List<Double> radii=new ArrayList<>(),along=new ArrayList<>();
        for(int k=0;k<n;k++){
            int knot=Math.min(k/SUBDIVISIONS,thick.length-2);double r=Mth.lerp(k/(double)SUBDIVISIONS-knot,thick[knot],thick[knot+1]);
            if(s[k]<end){points.add(full.get(k));radii.add(r);along.add(s[k]);continue;}
            double w=(end-s[k-1])/(s[k]-s[k-1]);
            points.add(full.get(k-1).lerp(full.get(k),w));radii.add(Mth.lerp(w,radii.getLast(),r));along.add(end);
            break;
        }
        double[] radius=new double[points.size()],length=new double[points.size()];
        for(int k=0;k<radius.length;k++){
            double t=Math.clamp((end-along.get(k))/taper,0,1),r=radii.get(k);
            length[k]=along.get(k);
            radius[k]=r>r1?r1+(r-r1)*t*t*(3-2*t):r;
        }
        return new StemLine(points,radius,length,full,s);
    }
    /** The full stalk of a ripe stem this many ticks after its first fruit let go. */
    public StemLine heavy(int count,float scale,float variation,YukkuriVariant parent,float ticks){
        return heavy(count,scale,variation,parent,ticks,FamilyGeometry.Seat.CENTER);
    }
    public StemLine heavy(int count,float scale,float variation,YukkuriVariant parent,float ticks,FamilyGeometry.Seat seat){
        if(ticks<=StemDrop.HEAVY)return this;
        var shares=new double[count];for(int i=0;i<count;i++)shares[i]=fraction(FamilyGeometry.socket(count,i,scale,variation,parent,seat));
        var root=points.getFirst();var relative=points.stream().map(p->p.subtract(root)).toList();
        return new StemLine(wilt(root,relative,along,length(),radii,StemDrop.bend(shares,ticks)+StemDrop.shiver(count,ticks),STEEPEST),radii,along,full,fullAlong);
    }
    /** Where this fruit is the moment it lets go of the stalk that its and the others' weight bends, relative to her feet at the size of her body.
     *  {@code carried}: where her body's pose brings a point of the stalk; the fruit hangs straight down from there. */
    public static Vec3 release(int count,int index,float scale,float variation,YukkuriVariant parent,YukkuriVariant child,float birthScale,UnaryOperator<Vec3> carried){
        return release(count,index,scale,variation,parent,child,birthScale,carried,FamilyGeometry.Seat.CENTER);
    }
    public static Vec3 release(int count,int index,float scale,float variation,YukkuriVariant parent,YukkuriVariant child,float birthScale,UnaryOperator<Vec3> carried,FamilyGeometry.Seat seat){
        var stalk=of(count,1,scale,variation,parent,seat);float ticks=StemDrop.release(index);
        var socket=stalk.heavy(count,scale,variation,parent,ticks,seat).at(stalk.fraction(FamilyGeometry.socket(count,index,scale,variation,parent,seat)));
        var anchor=FamilyGeometry.hangingAnchor(child,birthScale);
        return carried.apply(socket.add(FamilyGeometry.hangOffset(count,index,scale,seat))).subtract(0,FamilyGeometry.pedicel(count,index,scale,child,birthScale)*StemDrop.stretch(index,ticks),0).subtract(anchor);
    }
    /** The same stalk with its end pushed aside by this much, less and less toward the root. */
    public StemLine pushed(double x,double y,double z){
        var out=new ArrayList<Vec3>(points.size());double total=length();
        for(int k=0;k<along.length;k++){double share=along[k]/total,most=share*Math.sqrt(share);out.add(points.get(k).add(x*most,y*most,z*most));}
        return new StemLine(out,radii,along,full,fullAlong);
    }
    /** The two drawn points at the knot of this child (it is thicker and lighter there). */
    public static int ring(int count,int index){return FamilyGeometry.knot(count,index)*SUBDIVISIONS;}
    public double length(){return fullAlong[fullAlong.length-1];}
    /** The point this share of the full length along what is drawn. */
    public Vec3 at(double share){return pointAt(points,along,share*length());}
    /** Arc fraction of the full stalk's point closest to {@code q}. */
    public double fraction(Vec3 q){
        double best=Double.POSITIVE_INFINITY,at=0;
        for(int k=0;k+1<full.size();k++){
            Vec3 start=full.get(k),edge=full.get(k+1).subtract(start);
            double t=Math.clamp(q.subtract(start).dot(edge)/edge.lengthSqr(),0,1),gap=q.distanceToSqr(start.add(edge.scale(t)));
            if(gap<best){best=gap;at=Mth.lerp(t,fullAlong[k],fullAlong[k+1]);}
        }
        return at/length();
    }
    /** From the root, each segment keeps its length and heading, its pitch lowered by {@code droop} x its arc fraction of
     *  the full stalk, never steeper than {@code steepest} below level, so sockets along a falling stalk stay spread out;
     *  a segment that would go under the ground lies along it instead. */
    public static List<Vec3> wilt(Vec3 root,List<Vec3> relative,double[] along,double total,double[] radii,double droop,double steepest) {
        List<Vec3> out=new ArrayList<>(relative.size());
        out.add(root.add(relative.getFirst()));
        Vec3 heading=new Vec3(0,0,-1);
        for(int k=0;k+1<relative.size();k++){
            Vec3 d=relative.get(k+1).subtract(relative.get(k)),last=out.getLast();
            double length=d.length(),horizontal=d.horizontalDistance();
            if(horizontal>1e-9)heading=new Vec3(d.x/horizontal,0,d.z/horizontal);
            double pitch=Math.max(-steepest,Math.atan2(d.y,horizontal)-droop*(along[k]+along[k+1])/2/total);
            if(length>1e-12&&last.y+length*Math.sin(pitch)<radii[k+1])pitch=Math.asin(Math.clamp((radii[k+1]-last.y)/length,-1,1));
            out.add(last.add(heading.scale(length*Math.cos(pitch))).add(0,length*Math.sin(pitch),0));
        }
        return out;
    }
    public static Vec3 pointAt(List<Vec3> points,double[] along,double at) {
        int k=1;
        while(k<along.length-1&&along[k]<at)k++;
        double w=Math.clamp((at-along[k-1])/Math.max(1e-12,along[k]-along[k-1]),0,1);
        return points.get(k-1).lerp(points.get(k),w);
    }
    /** Uniform Catmull-Rom spline through the points (ends clamped), {@code subdivisions} samples per span. */
    private static List<Vec3> smooth(List<Vec3> points,int subdivisions) {
        int n=points.size();if(n<3)return points;
        List<Vec3> result=new ArrayList<>((n-1)*subdivisions+1);
        for(int k=0;k<n-1;k++){
            Vec3 p0=points.get(Math.max(0,k-1)),p1=points.get(k),p2=points.get(k+1),p3=points.get(Math.min(n-1,k+2));
            for(int s=0;s<subdivisions;s++){
                double t=s/(double)subdivisions,t2=t*t,t3=t2*t;
                result.add(p1.scale(2).add(p2.subtract(p0).scale(t)).add(p0.scale(2).subtract(p1.scale(5)).add(p2.scale(4)).subtract(p3).scale(t2))
                        .add(p1.scale(3).subtract(p0).subtract(p2.scale(3)).add(p3).scale(t3)).scale(.5));
            }
        }
        result.add(points.get(n-1));
        return result;
    }
}
