package io.github.longshou.mcyukkuri.pose;

import java.util.List;

/**
 * Triangles in small pieces, for what bends: each is halved at its longest edge until none is longer than asked. Neighbours halve the
 * edge they share alike, so nothing opens between them.
 */
final class Fine {
    /** Split a triangle of three corners with as many floats each (place first) into {@code out}. */
    static void split(float[] triangle,float most,List<float[]> out){
        int n=triangle.length/3;float longest=most*most;int at=-1;
        for(int k=0;k<3;k++){
            int p=k*n,q=(k+1)%3*n;float x=triangle[p]-triangle[q],y=triangle[p+1]-triangle[q+1],z=triangle[p+2]-triangle[q+2],length=x*x+y*y+z*z;
            if(length>longest*1.0001f){longest=length;at=k;}
        }
        if(at<0){out.add(triangle);return;}
        int p=at*n,q=(at+1)%3*n,o=(at+2)%3*n;float[] one=new float[3*n],two=new float[3*n];
        for(int k=0;k<n;k++){
            float middle=(triangle[p+k]+triangle[q+k])/2;
            one[k]=triangle[p+k];one[n+k]=middle;one[2*n+k]=triangle[o+k];two[k]=middle;two[n+k]=triangle[q+k];two[2*n+k]=triangle[o+k];
        }
        split(one,most,out);split(two,most,out);
    }
    private Fine(){}
}
