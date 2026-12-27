package com.darkkyoung.sayit;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SpawnDistanceTest {
    @Test void boundaries(){
        assertFalse(SpawnDistance.valid(0,0,4999,0));assertTrue(SpawnDistance.valid(0,0,5000,0));
        assertTrue(SpawnDistance.valid(0,0,0,-20000));assertFalse(SpawnDistance.valid(0,0,20000,1));
        assertTrue(SpawnDistance.valid(0,0,3000,4000));assertFalse(SpawnDistance.valid(0,0,20000,20000));
    }
    @Test void candidatesAndChunkInterior(){
        var rng=new Random(26);
        for(int i=0;i<10000;i++){
            var p=SpawnDistance.sample(-100.5,930.25,rng);
            for(int dx:new int[]{1,13})for(int dz:new int[]{1,13})
                assertTrue(SpawnDistance.valid(-100.5,930.25,(p.x()&~15)+dx+.5,(p.z()&~15)+dz+.5));
        }
    }
}
