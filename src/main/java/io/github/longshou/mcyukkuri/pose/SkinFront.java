package io.github.longshou.mcyukkuri.pose;

import java.util.Arrays;
import org.joml.Vector3f;

/** How far forward the skin of a belly stands round its middle, read off a grid of its drawn triangles in the frame of the root bone. */
final class SkinFront {
    private static final int WIDE=80,HIGH=80;
    private static final float STEP=.08f;
    private final float[] grid=new float[WIDE*HIGH];
    private final float across,up,left,otherwise;

    SkinFront(Belly body,BellySurface skin,float otherwise){
        across=STEP*body.wide();up=STEP*body.tall();left=-across*WIDE/2;this.otherwise=otherwise;
        Arrays.fill(grid,Float.POSITIVE_INFINITY);skin.fronts(this::add);
    }
    private void add(Vector3f a,Vector3f b,Vector3f c){
        float det=(b.y-c.y)*(a.x-c.x)+(c.x-b.x)*(a.y-c.y);if(Math.abs(det)<1e-9f||Math.min(a.z,Math.min(b.z,c.z))>0)return;
        int x0=Math.max(0,(int)Math.ceil((Math.min(a.x,Math.min(b.x,c.x))-left)/across)),x1=Math.min(WIDE-1,(int)Math.floor((Math.max(a.x,Math.max(b.x,c.x))-left)/across));
        int y0=Math.max(0,(int)Math.ceil(Math.min(a.y,Math.min(b.y,c.y))/up)),y1=Math.min(HIGH-1,(int)Math.floor(Math.max(a.y,Math.max(b.y,c.y))/up));
        for(int m=x0;m<=x1;m++)for(int n=y0;n<=y1;n++){
            float x=left+m*across,y=n*up,u=((b.y-c.y)*(x-c.x)+(c.x-b.x)*(y-c.y))/det,v=((c.y-a.y)*(x-c.x)+(a.x-c.x)*(y-c.y))/det,w=1-u-v;
            if(u>=-1e-5f&&v>=-1e-5f&&w>=-1e-5f)grid[n*WIDE+m]=Math.min(grid[n*WIDE+m],u*a.z+v*b.z+w*c.z);
        }
    }
    float z(float x,float y){
        // Right over the floor her skin turns under.
        float m=Math.clamp((x-left)/across,0,WIDE-2),n=Math.clamp(y/up,6,HIGH-2);int i=(int)m,j=(int)n;float e=m-i,f=n-j;
        return (at(i,j)*(1-e)+at(i+1,j)*e)*(1-f)+(at(i,j+1)*(1-e)+at(i+1,j+1)*e)*f;
    }
    private float at(int m,int n){float z=grid[n*WIDE+m];return Float.isFinite(z)?z:otherwise;}
    /** The way the skin looks here. */
    Vector3f normal(float x,float y){
        float e=2*across;return new Vector3f((z(x+e,y)-z(x-e,y))/(2*e),(z(x,y+e)-z(x,y-e))/(2*e),-1).normalize();
    }
}
