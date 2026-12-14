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
                    int a=part.x(i)-x+24,b=part.y(i)-y+24,c=part.z(i)-z+24;
                    assertTrue(a>=0&&a<48&&b>=0&&b<48&&c>=0&&c<48);
                    visited.set(a+48*c+2304*b);
                }
            }
            assertEquals(110592,visited.cardinality());
        }
        assertEquals(24*2304,Cube.split(0,-64,0,-64,319).stream().mapToInt(Cube.Part::volume).sum());
        assertEquals(25*2304,Cube.split(0,319,0,-64,319).stream().mapToInt(Cube.Part::volume).sum());
    }
    @Test void nearbySectionsComeFirst() {
        var parts=Cube.split(-1,46,23,-64,319,48);
        assertEquals(0,parts.getFirst().distanceSquared(-1,46,23));
        long last=-1;
        for (var part:parts) {
            long distance=part.distanceSquared(-1,46,23);
            assertTrue(last<=distance);
            last=distance;
        }
    }

    private static Names dictionary() {
        var n=new Names();
        n.add("minecraft:stone","돌");
        n.add("minecraft:cobblestone","조약돌");
        n.add("minecraft:stonecutter","석재 절단기");
        n.add("minecraft:grindstone","숫돌");
        n.add("minecraft:iron_ore","철 광석");
        n.add("minecraft:deepslate_iron_ore","심층암 철 광석");
        n.add("minecraft:iron_bars","철창살");
        n.add("minecraft:iron_block","철 블록");
        n.add("minecraft:coal_ore","석탄 광석");
        n.add("minecraft:deepslate_coal_ore","심층암 석탄 광석");
        n.add("minecraft:oak_log","참나무 원목");
        n.add("minecraft:oak_planks","참나무 판자");
        n.add("minecraft:birch_log","자작나무 원목");
        n.add("minecraft:dirt","흙");
        n.add("minecraft:coarse_dirt","거친 흙");
        n.add("minecraft:grass_block","잔디 블록");
        n.add("minecraft:tall_grass","키 큰 잔디");
        n.add("minecraft:torch","횃불");
        n.add("minecraft:wall_torch","횃불");
        n.add("minecraft:chest","상자");
        n.add("minecraft:trapped_chest","덫 상자");
        n.add("minecraft:oak_fence","참나무 울타리");
        n.add("minecraft:birch_fence","자작나무 울타리");
        return n;
    }

    @Test void typedNamesStayExactAndUnambiguous() {
        var n=dictionary();
        assertEquals("minecraft:iron_ore",n.text(" 철광석 "));
        assertEquals("minecraft:stone",n.text("stone"));
        assertEquals("",n.text("철이 있네"));
        n.add("minecraft:other","철 광석");
        assertEquals("",n.text("철 광석"));
        assertEquals("minecraft:iron_ore",n.text("iron_ore"));
    }

    @Test void keywordFamiliesAndLongerMentions() {
        var n=dictionary();
        var iron=n.voice(result(0.98,"여기","철이","있네"));
        assertEquals(java.util.List.of(new Names.Match("철",java.util.List.of(
            "minecraft:deepslate_iron_ore","minecraft:iron_bars","minecraft:iron_block","minecraft:iron_ore"))),iron);
        assertEquals(4,n.voice(result(0.92,"광석","이","별로","없네")).getFirst().ids().size());
        assertEquals(java.util.List.of("철 광석","석탄 광석"),
            n.voice(result(0.99,"철","광석이랑","석탄","광석")).stream().map(Names.Match::label).toList());
        assertEquals(java.util.List.of("minecraft:deepslate_iron_ore","minecraft:iron_ore"),
            n.voice(result(0.98,"철광석이랑","철","광석")).getFirst().ids());
        assertEquals(1,n.voice(result(0.98,"철광석이랑","철","광석")).size());
        assertEquals(java.util.List.of("minecraft:oak_fence","minecraft:oak_log","minecraft:oak_planks"),
            n.voice(result(0.98,"참나무가","보여")).getFirst().ids());
        assertEquals(3,n.voice(result(0.96,"돌이","너무","많아")).getFirst().ids().size());
        assertEquals(java.util.List.of("minecraft:cobblestone"),
            n.voice(result(0.97,"조약","돌이","많네")).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:stone"),n.voice(result(0.97,"돌","블록")).getFirst().ids());
    }

    @Test void finalTextIgnoresConfidenceButNotPartialOrEmbeddedSyllables() {
        var n=dictionary();
        assertEquals(1,n.voice(result(0.55,"철이","있네")).size());
        assertTrue(n.voice(result(0.99,"철수가","돌아가자")).isEmpty());
        assertTrue(n.voice(result(0.99,"철수","가","돌아","가","자")).isEmpty());
        assertTrue(n.voice(result(0.99,"자갈돌무리","돌고래")).isEmpty());
        assertTrue(n.voice("{\"partial\":\"돌\"}").isEmpty());
        assertEquals(1,n.voice("{\"text\":\"철 광석\",\"result\":[{\"word\":\"철\",\"conf\":1},{\"word\":\"광석\",\"conf\":0.59}]}").size());
        assertEquals(1,n.voice("{\"text\":\"철이 있네\",\"result\":[{\"word\":\"철이\",\"conf\":0.97},{\"word\":\"있네\",\"conf\":0.45}]}").size());
    }

    @Test void grassTorchesContainersAndShortWords() {
        var n=dictionary();
        assertEquals(java.util.List.of("minecraft:coarse_dirt","minecraft:dirt"),n.voice(result(0.82,"흙")).getFirst().ids());
        assertEquals(2,n.voice(result(0.69,"흙")).getFirst().ids().size());
        assertEquals(2,n.voice(result(0.72,"흙")).getFirst().ids().size());
        assertEquals(java.util.List.of("minecraft:grass_block","minecraft:tall_grass"),n.voice(result(0.95,"잔디")).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:torch","minecraft:wall_torch"),n.voice(result(0.95,"횃불")).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:chest","minecraft:trapped_chest"),n.voice(result(0.95,"상자")).getFirst().ids());
        assertEquals(2,n.voice(result(0.95,"울타리")).getFirst().ids().size());
        n.add("minecraft:test_pillar","보라색 기둥"); n.add("minecraft:test_pillar2","파란색 기둥");
        assertEquals(2,n.voice(result(0.95,"기둥")).getFirst().ids().size());
    }

    @Test void colloquialLeafAliasesAndRegistryFallbacks() {
        var n=new Names();
        n.add("minecraft:oak_leaves","참나무 잎");
        n.add("minecraft:birch_leaves","자작나무 잎");
        n.add("minecraft:leaf_litter","낙엽");
        n.add("minecraft:oak_log","참나무 원목");
        n.add("minecraft:short_grass","풀");
        n.add("minecraft:grass_block","잔디 블록");
        n.add("minecraft:tall_grass","키 큰 잔디");
        n.add("minecraft:wall_torch","");
        n.add("minecraft:torch","횃불");
        for(String word:java.util.List.of("낙엽","나뭇잎","잎"))
            assertEquals(java.util.List.of("minecraft:birch_leaves","minecraft:leaf_litter","minecraft:oak_leaves"),
                n.voice(result(0.98,word)).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:oak_leaves"),n.voice(result(0.98,"참나무","잎")).getFirst().ids());
        assertEquals(3,n.voice(result(0.98,"잔디")).getFirst().ids().size());
        assertEquals(2,n.voice(result(0.98,"횃불")).getFirst().ids().size());
    }

    @Test void allContainingNamesAndCompoundFragments() {
        var n=dictionary();
        n.add("minecraft:sandstone","사암");
        n.add("minecraft:smooth_sandstone","매끄러운 사암");
        n.add("minecraft:red_sandstone","붉은 사암");
        n.add("minecraft:sandstone_stairs","사암 계단");
        n.add("minecraft:terracotta","테라코타");
        n.add("minecraft:blue_terracotta","파란색 테라코타");
        n.add("minecraft:blue_glazed_terracotta","파란색 유광 테라코타");
        n.add("minecraft:deepslate","심층암");
        n.add("minecraft:polished_deepslate","윤나는 심층암");
        n.add("minecraft:stage_fixture","3단계 시험 블록");
        assertEquals(java.util.List.of("minecraft:stage_fixture"),n.voice(result(0.95,"단계")).getFirst().ids());
        assertEquals(4,n.voice(result(0.95,"사암")).getFirst().ids().size());
        assertEquals(3,n.voice(result(0.95,"테라코타")).getFirst().ids().size());
        var stone=java.util.List.of("minecraft:deepslate","minecraft:polished_deepslate");
        assertEquals(stone,n.voice(result(0.95,"심층")).getFirst().ids());
        assertEquals(stone,n.voice(result(0.95,"심층암이","있네")).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:deepslate_iron_ore"),
            n.voice(result(0.95,"심층암","철","광석")).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:smooth_sandstone"),n.voice(result(0.95,"매끄러운","사암")).getFirst().ids());
        assertEquals(4,n.voice(result(0.65,"사암")).getFirst().ids().size());
        assertEquals(4,n.voice(result(0.59,"사암")).getFirst().ids().size());
        assertEquals(4,n.voice(result(0.99,"여기","사암이","있네")).getFirst().ids().size());
        assertEquals(java.util.List.of("minecraft:sandstone"),java.util.List.of(n.text("사암")));
    }

    @Test void genericBlockAndAlmondDoNotErase() {
        var n=dictionary();
        n.add("minecraft:diamond_block","다이아몬드 블록");
        n.add("minecraft:diamond_ore","다이아몬드 광석");
        n.add("item/minecraft:diamond","다이아몬드");
        n.add("item/minecraft:command_block_minecart","명령 블록이 실린 광산 수레");
        assertTrue(n.words().contains("블록"));
        assertTrue(n.fragments().contains("아몬드"));
        assertTrue(n.voice(result(0.99,"아몬드"),Names.Sensitivity.HIGH).getFirst().ids().contains("minecraft:diamond_ore"));
        assertEquals(java.util.List.of("item/minecraft:command_block_minecart"),
            n.voice(result(0.99,"명령","블록이","실린","광산","수레")).getFirst().ids());
        for(String phrase:java.util.List.of("블록","블록이 있네","이 블록을","아몬드","아몬드가","아 몬드가","여기아몬드가있네"))
            assertTrue(n.voice(result(0.99,phrase.split(" ")),Names.Sensitivity.NORMAL).isEmpty(),phrase);
        assertEquals(n.voice(result(0.99,"철이","있네"),Names.Sensitivity.NORMAL),n.voice(result(0.99,"아","몬드가","철이","있네"),Names.Sensitivity.NORMAL));
        assertEquals(java.util.List.of("minecraft:iron_block"),n.voice(result(0.99,"철","블록")).getFirst().ids());
        assertEquals(3,n.voice(result(0.99,"다이아몬드")).getFirst().ids().size());
    }

    @Test void sensitivityLevels(){
        var n=dictionary();
        n.add("minecraft:diamond_ore","다이아몬드 광석");
        n.add("minecraft:diamond_block","다이아몬드 블록");
        assertTrue(n.voice(result(0.99,"아몬드"),Names.Sensitivity.NORMAL).isEmpty());
        assertTrue(n.voice(result(0.99,"아몬드"),Names.Sensitivity.LOW).isEmpty());
        assertEquals(2,n.voice(result(0.99,"아몬드"),Names.Sensitivity.HIGH).getFirst().ids().size());
        assertEquals(2,n.voice(result(0.99,"다이아몬드"),Names.Sensitivity.NORMAL).getFirst().ids().size());
        assertTrue(n.voice(result(0.99,"다이아몬드"),Names.Sensitivity.LOW).isEmpty());
        assertEquals(java.util.List.of("minecraft:diamond_ore"),n.voice(result(0.99,"다이아몬드 광석"),Names.Sensitivity.LOW).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:stone"),n.voice(result(0.99,"돌"),Names.Sensitivity.LOW).getFirst().ids());
        assertEquals(3,n.voice(result(0.99,"돌"),Names.Sensitivity.NORMAL).getFirst().ids().size());
    }

    @Test void deepslateExceptionAlsoAppliesToCarriedOres() {
        var n=new Names();
        n.add("item/minecraft:deepslate","심층암");
        n.add("item/minecraft:deepslate_diamond_ore","심층암 다이아몬드 광석");
        assertEquals(java.util.List.of("item/minecraft:deepslate"),n.voice(result(0.99,"심층암")).getFirst().ids());
        assertEquals(java.util.List.of("item/minecraft:deepslate_diamond_ore"),
            n.voice(result(0.99,"다이아몬드")).getFirst().ids());
    }

    @Test void noisyFinalTranscriptStillTriggersKnownKeywords() {
        var n=dictionary();
        n.add("minecraft:andesite","안산암");
        n.add("minecraft:polished_andesite","윤나는 안산암");
        n.add("minecraft:sandstone","사암");
        var expected=java.util.List.of("minecraft:andesite","minecraft:polished_andesite");
        for(String json:java.util.List.of(
            result(0.15,"안산암","버시","뭐"),
            result(0.10,"여기","안산암버시","뭐"),
            result(0.20,"버시안산암","뭐"),
            result(0.15,"안","산암","버시"),
            "{\"text\":\"안산암 버시 뭐\"}",
            "{\"text\":\"안산암 버시 뭐\",\"result\":[{\"word\":\"버시\",\"conf\":0.1}]}"))
            assertEquals(expected,n.voice(json).getFirst().ids());
        assertEquals(java.util.List.of("안산암","사암"),
            n.voice(result(0.12,"안산암","버시","사암","뭐")).stream().map(Names.Match::label).toList());
        assertTrue(n.voice("{\"partial\":\"안산암 버시 뭐\"}").isEmpty());
        assertTrue(n.voice(result(0.99,"철수가","돌아가자")).isEmpty());
    }

    @Test void shortPronunciationVariantsSelectCanonicalBlockFamily() {
        var n=dictionary();
        n.add("minecraft:obsidian","흑요석");
        n.add("minecraft:flower_fixture","꽃");
        n.add("minecraft:oak_leaves","참나무 잎");
        var dirt=java.util.List.of("minecraft:coarse_dirt","minecraft:dirt");
        for(String spelling:java.util.List.of("흙","흑","흑이","흙이","흑 뭐야","여기 흑이 있네")){
            var matches=n.voice("{\"text\":\""+spelling+"\"}");
            assertEquals(java.util.List.of(new Names.Match("흙",dirt)),matches);
        }
        assertTrue(n.words().contains("흑"));
        assertEquals("",n.text("흑"));
        assertEquals(java.util.List.of("minecraft:obsidian"),n.voice(result(0.1,"흑요석")).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:flower_fixture"),n.voice(result(0.1,"꼿")).getFirst().ids());
        assertEquals(java.util.List.of("minecraft:oak_leaves"),n.voice(result(0.1,"입")).getFirst().ids());
        assertTrue(n.voice(result(0.99,"철수가","돌아가자")).isEmpty());
        assertTrue(n.voice("{\"partial\":\"흑\"}").isEmpty());
        // Exact standalone names retain priority over a pronunciation alias.
        n.add("minecraft:exact_fixture","흑");
        assertEquals(java.util.List.of("minecraft:exact_fixture","minecraft:obsidian"),n.voice(result(0.99,"흑")).getFirst().ids());
    }

    @Test void shortSpeechCanFinalizeEvenWithoutPartialText() {
        var endpoint=new SpeechEndpoint();
        for(int i=0;i<13;i++) endpoint.update(0,40);
        assertFalse(endpoint.ready(false)); // silence alone cannot finalize
        endpoint.update(0.6f,40);
        for(int i=0;i<9;i++) endpoint.update(0,40);
        assertTrue(endpoint.ready(true));
        assertFalse(endpoint.ready(false)); // 520ms quiet still required
        endpoint.update(0.6f,40);
        for(int i=0;i<12;i++) endpoint.update(0,40);
        assertFalse(endpoint.ready(false));
        endpoint.update(0,40);
        assertTrue(endpoint.ready(false));
        endpoint.reset();
        assertFalse(endpoint.ready(false));
    }

    @Test void earlyEndpointNeedsSpeechAndConsecutiveQuiet() {
        var endpoint=new SpeechEndpoint();
        for (int i=0;i<10;i++) endpoint.update(0,40);
        assertFalse(endpoint.ready(true));
        for (int i=0;i<2;i++) endpoint.update(0.55f,40);
        for (int i=0;i<8;i++) endpoint.update(0.01f,40);
        assertFalse(endpoint.ready(true));
        endpoint.update(0.4f,40);
        assertFalse(endpoint.ready(true));
        for (int i=0;i<9;i++) endpoint.update(0.01f,40);
        assertFalse(endpoint.ready(false));
        assertTrue(endpoint.ready(true));
        endpoint.reset();
        assertFalse(endpoint.ready(true));
    }

    @Test void quietShortPcmSpeechTriggersFallbackWithoutChangingOrdinaryTiming() {
        var e=new SpeechEndpoint();
        // Two 10ms voiced windows, buried in a 40ms capture frame.
        byte[] frame=new byte[1280];
        for(int i=0;i<320;i++){
            short v=(short)(i%2==0?120:-120);
            frame[2*i]=(byte)v;frame[2*i+1]=(byte)(v>>8);
        }
        float aggregate=AudioMeter.level(frame,frame.length);
        assertTrue(aggregate<0.20f);
        assertTrue(AudioMeter.level(frame,0,320)>=0.10f);
        e.update(frame,frame.length,aggregate);
        byte[] silence=new byte[1280];
        for(int i=0;i<12;i++) e.update(silence,silence.length,0);
        assertFalse(e.ready(false));
        e.update(silence,silence.length,0);
        assertTrue(e.ready(false));
        e.resetInput();
        for(int i=0;i<30;i++) e.update(0,10);
        e.update(0.16f,10);
        for(int i=0;i<60;i++) e.update(0,10);
        assertFalse(e.ready(false)); // lone click
        e.resetInput();
        for(int i=0;i<100;i++) e.update(0.08f,10);
        for(int i=0;i<30;i++) e.update(0.09f,10);
        assertFalse(e.ready(false)); // steady low background
        e.update(0.18f,10);e.update(0.18f,10);
        for(int i=0;i<52;i++) e.update(0.08f,10);
        assertTrue(e.ready(false)); // above local floor and returned to it
    }

    static String result(double confidence,String... words) {
        var obj=new com.google.gson.JsonObject();
        obj.addProperty("text",String.join(" ",words));
        var tokens=new com.google.gson.JsonArray();
        for (String word:words) {
            var token=new com.google.gson.JsonObject();
            token.addProperty("word",word);
            token.addProperty("conf",confidence);
            tokens.add(token);
        }
        obj.add("result",tokens);
        return obj.toString();
    }
}
