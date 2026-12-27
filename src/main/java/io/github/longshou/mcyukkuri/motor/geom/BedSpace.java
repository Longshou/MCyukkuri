package io.github.longshou.mcyukkuri.motor.geom;

import io.github.longshou.mcyukkuri.pose.WallYield;
import java.util.List;

/** Block collision boxes relative to the bedding plane, level within {@link OccupancyMath#MARGIN}. The sole must be covered even between its corners. */
public final class BedSpace {
    public record Box(double x0,double y0,double z0,double x1,double y1,double z1) {
        boolean supportsSide(double x,double z,double bodyTop) {
            return WallYield.supportsSide(x,z,bodyTop,x0,y0,z0,x1,y1,z1);
        }
    }

    /** Original cloth/felt headwear folds against side walls; rigid junk hats and shelled/kotatsu forms keep full clearance. */
    public static boolean yieldsToSideWall(boolean hasAccessory, boolean hasJunk, boolean rigidForm) {
        return hasAccessory && !hasJunk && !rigidForm;
    }

    public static boolean fits(List<Box> boxes,double x,double z,double width,double height,double reach,double brim,double top,boolean yieldingBrim) {
        int count=boxes.size();
        double[] flat=new double[count*6];
        for(int i=0;i<count;i++){
            var b=boxes.get(i);
            int o=i*6;
            flat[o]=b.x0;flat[o+1]=b.y0;flat[o+2]=b.z0;
            flat[o+3]=b.x1;flat[o+4]=b.y1;flat[o+5]=b.z1;
        }
        return fits(flat,count,x,z,width,height,reach,brim,top,yieldingBrim);
    }

    /** Primitive overload taking packed {@code (x0,y0,z0,x1,y1,z1)} quads; identical decisions and order as {@link #fits(List, double, double, double, double, double, double, double, boolean)}. */
    public static boolean fits(double[] boxes,int boxCount,double x,double z,double width,double height,double reach,double brim,double top,boolean yieldingBrim) {
        double r=width*.5;
        double sx0=x-r,sz0=z-r,sx1=x+r,sz1=z+r;
        double[] cur=null,next=null;
        int curCount=1;
        double reachSq=reach*reach;
        int len=boxCount*6;
        for(int i=0;i<len;i+=6) {
            double bx0=boxes[i],by0=boxes[i+1],bz0=boxes[i+2];
            double bx1=boxes[i+3],by1=boxes[i+4],bz1=boxes[i+5];
            if(curCount>0 && Math.abs(by1)<=OccupancyMath.MARGIN){
                if(cur==null){
                    double left=Math.max(sx0,bx0),right=Math.min(sx1,bx1);
                    double near=Math.max(sz0,bz0),far=Math.min(sz1,bz1);
                    if(left<right && near<far){
                        int n=0;
                        if(sx0<left)n++;
                        if(right<sx1)n++;
                        if(sz0<near)n++;
                        if(far<sz1)n++;
                        if(n==0){
                            curCount=0;
                        }else if(n==1){
                            if(sx0<left)sx1=left;
                            else if(right<sx1)sx0=right;
                            else if(sz0<near){sx0=left;sx1=right;sz1=near;}
                            else{sx0=left;sx1=right;sz0=far;}
                        }else{
                            cur=new double[Math.max(16,n*4)];
                            int out=0;
                            if(sx0<left){cur[out]=sx0;cur[out+1]=sz0;cur[out+2]=left;cur[out+3]=sz1;out+=4;}
                            if(right<sx1){cur[out]=right;cur[out+1]=sz0;cur[out+2]=sx1;cur[out+3]=sz1;out+=4;}
                            if(sz0<near){cur[out]=left;cur[out+1]=sz0;cur[out+2]=right;cur[out+3]=near;out+=4;}
                            if(far<sz1){cur[out]=left;cur[out+1]=far;cur[out+2]=right;cur[out+3]=sz1;out+=4;}
                            curCount=n;
                        }
                    }
                }else{
                    int needed=curCount*16;
                    if(next==null||next.length<needed)next=new double[Math.max(16,needed)];
                    int out=0;
                    for(int j=0,clen=curCount*4;j<clen;j+=4){
                        double rx0=cur[j],rz0=cur[j+1],rx1=cur[j+2],rz1=cur[j+3];
                        double left=Math.max(rx0,bx0),right=Math.min(rx1,bx1);
                        double near=Math.max(rz0,bz0),far=Math.min(rz1,bz1);
                        if(left>=right||near>=far){
                            next[out]=rx0;next[out+1]=rz0;next[out+2]=rx1;next[out+3]=rz1;out+=4;
                            continue;
                        }
                        if(rx0<left){next[out]=rx0;next[out+1]=rz0;next[out+2]=left;next[out+3]=rz1;out+=4;}
                        if(right<rx1){next[out]=right;next[out+1]=rz0;next[out+2]=rx1;next[out+3]=rz1;out+=4;}
                        if(rz0<near){next[out]=left;next[out+1]=rz0;next[out+2]=right;next[out+3]=near;out+=4;}
                        if(far<rz1){next[out]=left;next[out+1]=far;next[out+2]=right;next[out+3]=rz1;out+=4;}
                    }
                    double[] tmp=cur;cur=next;next=tmp;
                    curCount=out>>2;
                }
            }
            if(by1<=OccupancyMath.MARGIN)continue;
            if(by0<height && bx0<x+r && bx1>x-r && bz0<z+r && bz1>z-r)return false;
            if(by0<top && by1>brim){
                double nearX=Math.clamp(x,bx0,bx1),nearZ=Math.clamp(z,bz0,bz1);
                double dx=x-nearX,dz=z-nearZ;
                if(dx*dx+dz*dz>=reachSq)continue;
                if(!yieldingBrim || !pressesSide(boxes,len,x,z,nearX,nearZ,by0,height))return false;
            }
        }
        return curCount==0;
    }

    private static boolean pressesSide(double[] boxes,int len,double x,double z,double nearX,double nearZ,double low,double bodyTop){
        return (x!=nearX||z!=nearZ) && (low<bodyTop || hasSideSupport(boxes,len,nearX,nearZ,bodyTop));
    }

    private static boolean hasSideSupport(double[] boxes,int len,double px,double pz,double bodyTop){
        for(int i=0;i<len;i+=6){
            if(WallYield.supportsSide(px,pz,bodyTop,boxes[i],boxes[i+1],boxes[i+2],boxes[i+3],boxes[i+4],boxes[i+5]))return true;
        }
        return false;
    }
    private BedSpace() {}
}
