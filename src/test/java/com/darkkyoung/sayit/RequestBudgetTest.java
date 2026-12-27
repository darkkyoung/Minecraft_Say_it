package com.darkkyoung.sayit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RequestBudgetTest {
    @Test void isolatedBurstAndRefill(){
        var a=new Session();var b=new Session();
        for(int i=0;i<12;i++)assertTrue(a.eraseBudget.tryAcquire(100));
        for(int i=0;i<1000;i++)assertFalse(a.eraseBudget.tryAcquire(100));
        assertTrue(b.eraseBudget.tryAcquire(100));
        assertFalse(a.eraseBudget.tryAcquire(103));
        assertTrue(a.eraseBudget.tryAcquire(104));
        assertFalse(a.eraseBudget.tryAcquire(104));
        for(int i=0;i<12;i++)assertTrue(a.eraseBudget.tryAcquire(10000));
        assertFalse(a.eraseBudget.tryAcquire(10000));
    }
    @Test void globalBoundWrapAndReset(){
        var global=new RequestBudget(32,1);
        for(int i=0;i<32;i++)assertTrue(global.tryAcquire(Integer.MAX_VALUE));
        assertFalse(global.tryAcquire(Integer.MAX_VALUE));
        assertTrue(global.tryAcquire(Integer.MIN_VALUE));
        assertFalse(global.tryAcquire(Integer.MIN_VALUE));
        global.reset();
        for(int i=0;i<32;i++)assertTrue(global.tryAcquire(0));
        assertFalse(global.tryAcquire(0));
    }
}
