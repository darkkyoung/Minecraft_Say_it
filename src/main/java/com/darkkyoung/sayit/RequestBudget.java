package com.darkkyoung.sayit;

/** Allocation-free server-thread token bucket. Server ticks, not client clocks, refill credits. */
final class RequestBudget {
    private final int capacity,refillTicks;
    private int credits,lastTick;
    private boolean initialized;
    RequestBudget(int capacity,int refillTicks){
        if(capacity<1||refillTicks<1)throw new IllegalArgumentException("Invalid request budget");
        this.capacity=capacity;this.refillTicks=refillTicks;credits=capacity;
    }
    boolean tryAcquire(int tick){
        if(!initialized){lastTick=tick;initialized=true;}
        int elapsed=tick-lastTick; // Handles normal int tick-counter wraparound.
        if(elapsed>=refillTicks){
            credits=(int)Math.min(capacity,(long)credits+elapsed/refillTicks);
            lastTick=tick-elapsed%refillTicks;
        }else if(elapsed<0){ // Protect against a reset or a gap exceeding half the counter range.
            reset();lastTick=tick;initialized=true;
        }
        if(credits==0)return false;
        credits--;return true;
    }
    void reset(){credits=capacity;initialized=false;}
}
