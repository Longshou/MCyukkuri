package io.github.longshou.mcyukkuri.pose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.joml.Vector3f;

/** The posed front of a swollen body: face cards are cut small and laid on its actual triangles. */
public final class BellySurface {
    /** How far the face lies over the skin: the small panes of both are flat, so the face clears the edges between the skin's. */
    private static final float COVER=.055f;
    /** The longest side of a pane of the face, and the most it is cut into. */
    private static final float PANE=.5f;
    private static final int MOST=14;
    private static final float FIT_EPSILON=.0001f,CELL_SIZE=1;
    private static final int RETAINED_CELL_LIMIT=2048,MAX_CELLS=4096;
    private final ArrayList<Triangle> triangles=new ArrayList<>();
    private final Map<Long,Bucket> cells=new HashMap<>();
    private final Vector3f[] grid=new Vector3f[(MOST+1)*(MOST+2)/2],normals=new Vector3f[grid.length],pane=new Vector3f[3],light=new Vector3f[3];
    private final float[] shares=new float[9];
    private int triangleCount,generation;
    private boolean indexed;

    public BellySurface(){for(int i=0;i<grid.length;i++){grid[i]=new Vector3f();normals[i]=new Vector3f();}}

    /** Reuse the model-owned containers for the current pose. */
    public BellySurface begin(){
        triangleCount=0;indexed=true;
        if(cells.size()>RETAINED_CELL_LIMIT)cells.clear();
        if(++generation==0){cells.clear();generation=1;}
        return this;
    }

    /** A triangle of the skin with the normals it is lit by; they are read while the face is laid. */
    public void add(Vector3f a,Vector3f b,Vector3f c,Vector3f normalA,Vector3f normalB,Vector3f normalC){
        float ax=b.x-a.x,ay=b.y-a.y,bx=c.x-a.x,by=c.y-a.y;
        if(ax*by-ay*bx>=-.00001f)return;
        Triangle triangle=triangleCount<triangles.size()?triangles.get(triangleCount):new Triangle();
        if(triangleCount==triangles.size())triangles.add(triangle);
        triangle.set(a,b,c);triangle.normals[0].set(normalA);triangle.normals[1].set(normalB);triangle.normals[2].set(normalC);int index=triangleCount++;
        if(indexed)for(int x=triangle.minCellX;x<=triangle.maxCellX&&indexed;x++)for(int y=triangle.minCellY;y<=triangle.maxCellY;y++){
            if(!addToCell(x,y,index)){indexed=false;break;}
        }
    }

    /** A small pane of the face: its three corners on the skin, the skin's normals there, and for each its shares of the three corners of the card's triangle. */
    @FunctionalInterface public interface Pane { void draw(Vector3f[] points,Vector3f[] normals,float[] shares); }

    /** Lay a triangle of a face card on the skin, {@code layer} further over it, and draw it pane by pane. */
    public void lay(Vector3f[] card,float layer,Pane draw){
        float longest=Math.max(card[0].distanceSquared(card[1]),Math.max(card[1].distanceSquared(card[2]),card[2].distanceSquared(card[0])));
        int cuts=Math.clamp((int)Math.ceil(Math.sqrt(longest)/PANE),1,MOST);
        for(int row=0,at=0;row<=cuts;row++)for(int i=0;i<=cuts-row;i++,at++){
            var point=grid[at].set(card[0]).mul((cuts-row-i)/(float)cuts).fma(i/(float)cuts,card[1]).fma(row/(float)cuts,card[2]);
            fit(point,normals[at]);point.z-=layer;
        }
        for(int row=0,at=0;row<cuts;at+=cuts-row+1,row++)for(int i=0;i<cuts-row;i++){
            int above=at+cuts-row+1;
            corner(0,at+i,row,i,cuts);corner(1,at+i+1,row,i+1,cuts);corner(2,above+i,row+1,i,cuts);draw.draw(pane,light,shares);
            if(i==cuts-row-1)continue;
            corner(0,at+i+1,row,i+1,cuts);corner(1,above+i+1,row+1,i+1,cuts);corner(2,above+i,row+1,i,cuts);draw.draw(pane,light,shares);
        }
    }
    private void corner(int corner,int at,int row,int i,int cuts){
        pane[corner]=grid[at];light[corner]=normals[at];shares[corner*3]=(cuts-row-i)/(float)cuts;shares[corner*3+1]=i/(float)cuts;shares[corner*3+2]=row/(float)cuts;
    }

    /** Lay a point of a face card on the skin in front of it and take the normal there; past the skin's edge it stays where it is. */
    private void fit(Vector3f point,Vector3f normal){
        float front=Float.POSITIVE_INFINITY;normal.set(0,0,-1);
        var bucket=indexed?cells.get(cellKey(cell(point.x),cell(point.y))):null;
        int count=!indexed?triangleCount:bucket!=null&&bucket.generation==generation?bucket.count:0;
        for(int i=0;i<count;i++){
            var triangle=triangles.get(indexed?bucket.indices[i]:i);
            if(Math.abs(triangle.det)<1e-8f)continue;
            float x=point.x-triangle.x,y=point.y-triangle.y;
            float u=(x*triangle.by-y*triangle.bx)/triangle.det,v=(triangle.ax*y-triangle.ay*x)/triangle.det;
            float z=triangle.z+u*triangle.az+v*triangle.bz;
            if(u<-FIT_EPSILON||v<-FIT_EPSILON||u+v>1.0001f||z>=front)continue;
            front=z;normal.set(triangle.normals[0]).mul(1-u-v).fma(u,triangle.normals[1]).fma(v,triangle.normals[2]).normalize();
        }
        if(Float.isFinite(front))point.z=front-COVER;
    }

    private boolean addToCell(int x,int y,int triangle){
        long key=cellKey(x,y);Bucket bucket=cells.get(key);
        if(bucket==null&&cells.size()>=MAX_CELLS)return false;
        if(bucket==null){bucket=new Bucket();cells.put(key,bucket);}
        if(bucket.generation!=generation){bucket.generation=generation;bucket.count=0;}
        bucket.add(triangle);return true;
    }

    private static int cell(float value){return (int)Math.floor(value/CELL_SIZE);}
    private static long cellKey(int x,int y){return ((long)x<<32)^(y&0xffffffffL);}

    private static final class Bucket {
        private int[] indices=new int[8];
        private int count,generation;
        void add(int index){
            if(count==indices.length)indices=Arrays.copyOf(indices,indices.length*2);
            indices[count++]=index;
        }
    }

    private static final class Triangle {
        private float x,y,z,ax,ay,bx,by,az,bz,det;
        private final Vector3f[] normals={new Vector3f(),new Vector3f(),new Vector3f()};
        private int minCellX,maxCellX,minCellY,maxCellY;
        void set(Vector3f a,Vector3f b,Vector3f c){
            x=a.x;y=a.y;z=a.z;ax=b.x-x;ay=b.y-y;bx=c.x-x;by=c.y-y;
            az=b.z-z;bz=c.z-z;det=ax*by-ay*bx;
            float minX=Math.min(x,Math.min(b.x,c.x)),maxX=Math.max(x,Math.max(b.x,c.x));
            float minY=Math.min(y,Math.min(b.y,c.y)),maxY=Math.max(y,Math.max(b.y,c.y));
            float marginX=2*FIT_EPSILON*(Math.abs(ax)+Math.abs(bx));
            float marginY=2*FIT_EPSILON*(Math.abs(ay)+Math.abs(by));
            minCellX=cell(minX-marginX);maxCellX=cell(maxX+marginX);
            minCellY=cell(minY-marginY);maxCellY=cell(maxY+marginY);
        }
    }
}
