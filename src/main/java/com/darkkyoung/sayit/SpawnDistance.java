package com.darkkyoung.sayit;

import java.util.random.RandomGenerator;

/** Horizontal distance is measured in Overworld blocks, not independently per axis. */
final class SpawnDistance {
    static final int MIN=5_000, MAX=20_000;
    record Point(int x,int z) {}
    static Point sample(double x,double z,RandomGenerator random) {
        // Uniform area within the annulus. Leave room for rounding and a candidate's
        // neighboring columns; the actual landing position is checked separately.
        double min=MIN+24, max=MAX-24;
        double radius=Math.sqrt(random.nextDouble(min*min,max*max));
        double angle=random.nextDouble(2*Math.PI);
        return new Point((int)Math.floor(x+radius*Math.cos(angle)),(int)Math.floor(z+radius*Math.sin(angle)));
    }
    static boolean valid(double x,double z,double atX,double atZ) {
        double dx=atX-x,dz=atZ-z,d2=dx*dx+dz*dz;
        return d2>=MIN*(double)MIN && d2<=MAX*(double)MAX;
    }
    private SpawnDistance(){}
}
