package com.darkkyoung.sayit;

import java.util.ArrayDeque;

/** Half-open bounds. Split at section boundaries, including negative coordinates. */
final class Cube {
    record Part(int x0,int y0,int z0,int x1,int y1,int z1) {
        int volume() { return (x1-x0)*(y1-y0)*(z1-z0); }
        int x(int i) { return x0 + i % (x1-x0); }
        int z(int i) { return z0 + i / (x1-x0) % (z1-z0); }
        int y(int i) { return y0 + i / ((x1-x0)*(z1-z0)); }
    }
    private static int next(int i) { return (i & ~15) + 16; }

    static ArrayDeque<Part> split(int x,int y,int z,int bottom,int top) {
        var result = new ArrayDeque<Part>();
        int endY = Math.min(y+24,top+1);
        for (int j=Math.max(y-24,bottom);j<endY;j=next(j))
            for (int k=z-24;k<z+24;k=next(k))
                for (int i=x-24;i<x+24;i=next(i))
                    result.add(new Part(i,j,k, Math.min(next(i),x+24),Math.min(next(j),endY),Math.min(next(k),z+24)));
        return result;
    }
}
