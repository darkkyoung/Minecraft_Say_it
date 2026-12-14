package com.darkkyoung.sayit;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;

/** Player-centered cube, clipped to dimension build height; split at section boundaries. */
final class Cube {
    record Part(int x0,int y0,int z0,int x1,int y1,int z1) {
        long distanceSquared(int x,int y,int z) {
            long dx=distance(x,x0,x1),dy=distance(y,y0,y1),dz=distance(z,z0,z1);
            return dx*dx+dy*dy+dz*dz;
        }
        private static long distance(int p,int a,int b) { return p<a?(long)a-p:p>=b?(long)p-b+1:0; }
        int volume() { return (x1-x0)*(y1-y0)*(z1-z0); }
        int x(int i) { return x0 + i % (x1-x0); }
        int z(int i) { return z0 + i / (x1-x0) % (z1-z0); }
        int y(int i) { return y0 + i / ((x1-x0)*(z1-z0)); }
    }
    private static int next(int i) { return (i & ~15) + 16; }

    static ArrayDeque<Part> split(int x,int y,int z,int bottom,int top) {
        return split(x,y,z,bottom,top,48);
    }
    static ArrayDeque<Part> split(int x,int y,int z,int bottom,int top,int size) {
        if(size!=16 && size!=32 && size!=48 && size!=64) throw new IllegalArgumentException("size");
        int half=size/2;
        var result = new ArrayList<Part>();
        int endY = Math.min(top+1,y+half);
        for (int j=Math.max(bottom,y-half);j<endY;j=next(j))
            for (int k=z-half;k<z+half;k=next(k))
                for (int i=x-half;i<x+half;i=next(i))
                    result.add(new Part(i,j,k, Math.min(next(i),x+half),Math.min(next(j),endY),Math.min(next(k),z+half)));
        result.sort(Comparator.comparingLong(p->p.distanceSquared(x,y,z)));
        return new ArrayDeque<>(result);
    }
}
