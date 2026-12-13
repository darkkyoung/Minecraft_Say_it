package com.darkkyoung.sayit;

import java.util.BitSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RulesTest {
    @Test void clippingAndSectionAlignment() {
        for (int x:new int[]{-2049,-17,-16,-1,0,8,23,159}) {
            int y=x%20,z=-x;
            var visited=new BitSet();
            for (var part:Cube.split(x,y,z,-64,319)) {
                assertEquals(part.x0()>>4,(part.x1()-1)>>4);
                assertEquals(part.y0()>>4,(part.y1()-1)>>4);
                assertEquals(part.z0()>>4,(part.z1()-1)>>4);
                for (int i=0;i<part.volume();i++) {
                    int a=part.x(i)-x+24,b=part.y(i)+64,c=part.z(i)-z+24;
                    assertTrue(a>=0&&a<48&&b>=0&&b<384&&c>=0&&c<48);
                    visited.set(a+48*c+2304*b);
                }
            }
            assertEquals(884736,visited.cardinality());
        }
        assertEquals(384*2304,Cube.split(0,-64,0,-64,319).stream().mapToInt(Cube.Part::volume).sum());
        assertEquals(384*2304,Cube.split(0,319,0,-64,319).stream().mapToInt(Cube.Part::volume).sum());
    }
    @Test void onlyCompleteAndUnambiguousNames() {
        var n=new Names();
        n.add("minecraft:stone","돌");
        n.add("minecraft:cobblestone","조약돌");
        n.add("minecraft:iron_ore","철 광석");
        assertEquals("minecraft:iron_ore",n.text(" 철광석 "));
        assertEquals("minecraft:stone",n.text("stone"));
        assertEquals("minecraft:cobblestone",n.voice(result("조약 돌",0.95)));
        assertEquals("minecraft:stone",n.voice(result("돌 삭제",0.93)));
        assertEquals("minecraft:stone",n.voice(result("돌 블록",1)));
        assertEquals("",n.voice(result("돌",0.55)));
        assertEquals("",n.voice(result("돌 많다",1)));
        assertEquals("",n.voice("{\"partial\":\"돌\"}"));
        assertEquals("",n.text("돌괴물"));
        n.add("minecraft:other","돌");
        assertEquals("",n.voice(result("돌",1)));
    }
    static String result(String s,double confidence) {
        return "{\"text\":\""+s+"\",\"result\":[{\"conf\":"+confidence+"}]}";
    }
}
