package com.darkkyoung.sayit;

import java.util.concurrent.atomic.AtomicReference;
import java.util.List;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.GameType;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.EquipmentSlot;

public class SayItClientTest implements FabricClientGameTest {
    private static net.minecraft.world.level.block.Block materialVariant(String id) {
        var block=SayIt.resolve("minecraft:"+id,false);
        if(block==null) throw new AssertionError("Missing registry fixture: "+id);
        return block;
    }
    private static boolean expectedSubstring(String keyword,String id,String name) {
        return name.contains(keyword) && (!(keyword.equals("심층") || keyword.equals("심층암"))
            || !(id.startsWith("minecraft:deepslate_") && id.endsWith("_ore")));
    }
    private static String clickCommand(net.minecraft.network.chat.Component prompt,String label){
        for(var part:prompt.getSiblings()){
            if(part.getString().equals(label) && part.getStyle().getClickEvent() instanceof net.minecraft.network.chat.ClickEvent.RunCommand run)
                return run.command();
        }
        throw new AssertionError("Missing clickable chat option "+label);
    }
    private static void actualReport(List<GuideResult> reports,int index,net.minecraft.world.level.block.Block... blocks) {
        var report=reports.get(index);
        var keys=List.of(report.blocks().split("\n"));
        for(var block:blocks) if(!keys.contains(SayIt.reportKey(block)))
            throw new AssertionError("Missing actual block name "+SayIt.reportKey(block)+" in "+report);
    }
    private static void actualItemReport(List<GuideResult> reports,net.minecraft.world.item.Item... items){
        var report=reports.getFirst();
        var keys=List.of(report.items().split("\n"));
        for(var item:items) if(!keys.contains(item.getDescriptionId()))
            throw new AssertionError("Missing actual item name "+item.getDescriptionId()+" in "+report);
    }
    private static void drag(ClientGameTestContext context,double sx,double sy,int fromX,int fromY,int toX,int toY){
        var input=context.getInput();input.setCursorPos(fromX*sx,fromY*sy);context.waitTicks(2);
        input.holdMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);context.waitTicks(2);
        input.setCursorPos(toX*sx,toY*sy);context.waitTicks(2);
        input.releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);context.waitTick();
    }
    private static void pressContaining(ClientGameTestContext context,String label){
        context.runOnClient(mc->{
            var button=mc.gui.screen().children().stream()
                .filter(c->c instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().contains(label))
                .map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow();
            button.onPress(new net.minecraft.client.input.KeyEvent(0,0,0,false));
        });
        context.waitTicks(2);
    }
    private static void exerciseHudEditor(ClientGameTestContext context){
        context.waitForScreen(HudEditorScreen.class);
        double sx=context.computeOnClient(c->c.getWindow().getScreenWidth()/(double)c.getWindow().getGuiScaledWidth());
        double sy=context.computeOnClient(c->c.getWindow().getScreenHeight()/(double)c.getWindow().getGuiScaledHeight());
        context.takeScreenshot("sayit-editor-before-drag");
        var persistedBefore=context.computeOnClient(c->{
            var loaded=new HudOptions();loaded.load();return loaded.placement.clone();
        });
        boolean originalEnabled=context.computeOnClient(c->((HudEditorScreen)c.gui.screen()).hudEnabled());
        boolean originalGuide=context.computeOnClient(c->((HudEditorScreen)c.gui.screen()).guideEnabled());
        boolean originalDate=context.computeOnClient(c->((HudEditorScreen)c.gui.screen()).infoVisible(0));
        for(int i=0;i<HudOptions.TARGETS;i++){
            final int target=i;
            var before=context.computeOnClient(c->((HudEditorScreen)c.gui.screen()).box(target));
            int dx=i<HudOptions.INFO_COUNT?40:i==HudOptions.MIC?-70:i==HudOptions.EDIT?-30:-40;
            int dy=i<HudOptions.INFO_COUNT?0:i==HudOptions.MIC?-22:i==HudOptions.EDIT?-45:40;
            int hitX=i<HudOptions.INFO_COUNT?4:8;
            int hitY=i<HudOptions.INFO_COUNT?4:i==HudOptions.METER?18:12;
            drag(context,sx,sy,before.x()+hitX,before.y()+hitY,before.x()+hitX+dx,before.y()+hitY+dy);
            int selected=context.computeOnClient(c->((HudEditorScreen)c.gui.screen()).selectedTarget());
            var moved=context.computeOnClient(c->((HudEditorScreen)c.gui.screen()).box(target));
            if(selected!=i || Math.abs(moved.x()-before.x())<20)
                throw new AssertionError("Could not directly select and drag "+HudOptions.NAMES[i]+" before="+before+" after="+moved+" selected="+selected);
            drag(context,sx,sy,moved.right()-2,moved.bottom()-2,moved.right()+16,moved.bottom()+10);
            var resized=context.computeOnClient(c->((HudEditorScreen)c.gui.screen()).box(target));
            if(resized.scale()<=moved.scale()+0.05)
                throw new AssertionError("Could not resize "+HudOptions.NAMES[i]+" before="+moved+" after="+resized);
        }
        context.runOnClient(c->{
            var screen=(HudEditorScreen)c.gui.screen();
            var buttons=screen.children().stream().filter(w->w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("■")).toList();
            if(buttons.size()!=11)throw new AssertionError("Missing palette colors");
            ((net.minecraft.client.gui.components.Button)buttons.get(5)).onPress(new net.minecraft.client.input.KeyEvent(0,0,0,false));
            if(screen.color(HudOptions.METER)!=5)throw new AssertionError("Palette color not applied");
        });
        var saved=context.computeOnClient(c->{
            var screen=(HudEditorScreen)c.gui.screen();var all=new HudPlacement[HudOptions.TARGETS];
            for(int i=0;i<all.length;i++)all[i]=screen.placement(i);return all;
        });
        context.takeScreenshot("sayit-editor-after-drag");
        context.clickScreenButton("표시 설정");context.waitForScreen(HudSettingsScreen.class);
        context.takeScreenshot("sayit-ingame-settings-popup");
        pressContaining(context,"전체 UI:");pressContaining(context,"인식·삭제 안내");pressContaining(context,"날짜:");context.clickScreenButton("완료");
        context.waitForScreen(HudEditorScreen.class);
        context.runOnClient(c->{
            var screen=(HudEditorScreen)c.gui.screen();
            if(screen.hudEnabled()==originalEnabled || screen.guideEnabled()==originalGuide || screen.infoVisible(0)==originalDate)
                throw new AssertionError("Display toggles were not applied to draft");
            var loaded=new HudOptions();loaded.load();
            for(int i=0;i<persistedBefore.length;i++)if(!persistedBefore[i].equals(loaded.placement[i]))
                throw new AssertionError("Opening display settings saved uncommitted position: "+HudOptions.NAMES[i]);
            if(loaded.enabled!=originalEnabled || loaded.guide!=originalGuide || loaded.visible[0]!=originalDate)
                throw new AssertionError("Opening display settings saved uncommitted display choices");
        });
        context.clickScreenButton("저장");context.waitFor(c->c.gui.screen()==null);
        context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_U);
        context.waitForScreen(HudEditorScreen.class);
        context.runOnClient(c->{var screen=(HudEditorScreen)c.gui.screen();
            for(int i=0;i<saved.length;i++)if(!saved[i].equals(screen.placement(i)))
                throw new AssertionError("HUD placement did not persist: "+HudOptions.NAMES[i]);
            var loaded=new HudOptions();loaded.load();
            for(int i=0;i<saved.length;i++)if(!saved[i].equals(loaded.placement[i]))
                throw new AssertionError("HUD placement did not survive file reload: "+HudOptions.NAMES[i]);
            if(loaded.colors[HudOptions.METER]!=5 || screen.color(HudOptions.METER)!=5)throw new AssertionError("Saved palette color did not persist");
            if(loaded.enabled==originalEnabled || screen.hudEnabled()==originalEnabled || loaded.guide==originalGuide || screen.guideEnabled()==originalGuide || loaded.visible[0]==originalDate || screen.infoVisible(0)==originalDate)
                throw new AssertionError("Saved guide setting did not persist");
        });
        context.clickScreenButton("기본값");
        context.clickScreenButton("표시 설정");context.waitForScreen(HudSettingsScreen.class);
        pressContaining(context,"전체 UI:");pressContaining(context,"인식·삭제 안내");pressContaining(context,"날짜:");context.clickScreenButton("완료");
        context.waitForScreen(HudEditorScreen.class);
        context.clickScreenButton("취소");context.waitFor(c->c.gui.screen()==null);
        context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_U);
        context.waitForScreen(HudEditorScreen.class);
        context.runOnClient(c->{var screen=(HudEditorScreen)c.gui.screen();
            for(int i=0;i<saved.length;i++)if(!saved[i].equals(screen.placement(i)))
                throw new AssertionError("Cancel changed "+HudOptions.NAMES[i]);
            var loaded=new HudOptions();loaded.load();
            if(loaded.colors[HudOptions.METER]!=5 || screen.color(HudOptions.METER)!=5)throw new AssertionError("Saved palette color did not persist");
            if(loaded.enabled==originalEnabled || screen.hudEnabled()==originalEnabled || loaded.guide==originalGuide || screen.guideEnabled()==originalGuide || loaded.visible[0]==originalDate || screen.infoVisible(0)==originalDate)
                throw new AssertionError("Cancel changed guide setting");
        });
        context.clickScreenButton("취소");context.waitFor(c->c.gui.screen()==null);
    }
    private static void assertEffect(net.minecraft.world.entity.LivingEntity p,
                                     net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect,int amplifier){
        var instance=p.getEffect(effect);
        if(instance==null || instance.getAmplifier()!=amplifier || instance.getDuration()!=-1)
            throw new AssertionError("Incorrect test effect: "+effect+" expected amplifier "+amplifier+" actual="+instance);
    }
    public void runTest(ClientGameTestContext context) {
        try (var icon=SayItClientTest.class.getResourceAsStream("/assets/sayit/textures/gui/sprites/hud_move.png")) {
            if(icon==null || javax.imageio.ImageIO.read(icon)==null)
                throw new AssertionError("HUD shortcut icon is missing or invalid");
        } catch(java.io.IOException e) {
            throw new AssertionError("HUD shortcut icon cannot be read",e);
        }
        // Observe the actual Fabric command-registration callbacks, which
        // expose the dispatchers directly in both supported game versions.
        var clientRegistered=new java.util.concurrent.atomic.AtomicBoolean();
        var serverRegistered=new java.util.concurrent.atomic.AtomicBoolean();
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher,access)->
            clientRegistered.set(TestEffects.PRESETS.stream().allMatch(preset->dispatcher.findNode(List.of("test",preset))!=null
                && dispatcher.findNode(List.of("test",preset,"level"))!=null
                && dispatcher.findNode(List.of("test","off",preset))!=null)));
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher,access,environment)->
            serverRegistered.set(TestEffects.PRESETS.stream().allMatch(preset->dispatcher.findNode(List.of("test",preset))!=null
                && dispatcher.findNode(List.of("test",preset,"level"))!=null
                && dispatcher.findNode(List.of("test","off",preset))!=null)));
        try (var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.waitFor(mc->mc.gui.screen() instanceof ChallengeScreen);
            context.waitFor(mc->clientRegistered.get()&&serverRegistered.get());
            // Exercise every preset's server request and inspect actual
            // Minecraft effect instances rather than only the selected options.
            for(String preset:TestEffects.PRESETS){
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    p.removeAllEffects();
                    p.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.NIGHT_VISION,-1,0));
                });
                context.runOnClient(mc->ClientPlayNetworking.send(new Request("!test-"+preset)));
                context.waitTicks(8);
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    var m=net.minecraft.world.effect.MobEffects.HASTE;
                    var c=List.of(net.minecraft.world.effect.MobEffects.STRENGTH,
                        net.minecraft.world.effect.MobEffects.RESISTANCE,net.minecraft.world.effect.MobEffects.REGENERATION);
                    var e=List.of(net.minecraft.world.effect.MobEffects.SPEED,
                        net.minecraft.world.effect.MobEffects.DOLPHINS_GRACE,net.minecraft.world.effect.MobEffects.JUMP_BOOST);
                    boolean mining=preset.equals("mining")||preset.equals("all");
                    boolean combat=preset.equals("combat")||preset.equals("all");
                    boolean explore=preset.equals("explore")||preset.equals("all");
                    if(mining)assertEffect(p,m,255);else if(p.hasEffect(m))throw new AssertionError("Unexpected mining effect");
                    for(var effect:c)if(combat)assertEffect(p,effect,255);else if(p.hasEffect(effect))throw new AssertionError("Unexpected combat effect");
                    for(var effect:e)if(explore)assertEffect(p,effect,4);else if(p.hasEffect(effect))throw new AssertionError("Unexpected explore effect");
                    assertEffect(p,net.minecraft.world.effect.MobEffects.NIGHT_VISION,0);
                });
            }
            // Real command path: lower an existing stronger effect, then verify
            // all three categories can be set and disabled independently.
            for(String command:List.of("test mining 7","test combat 3","test explore 1")){
                context.runOnClient(mc->mc.player.connection.sendCommand(command));
                context.waitTicks(4);
            }
            var miningEffects=List.of(net.minecraft.world.effect.MobEffects.HASTE);
            var combatEffects=List.of(net.minecraft.world.effect.MobEffects.STRENGTH,
                net.minecraft.world.effect.MobEffects.RESISTANCE,net.minecraft.world.effect.MobEffects.REGENERATION);
            var exploreEffects=List.of(net.minecraft.world.effect.MobEffects.SPEED,
                net.minecraft.world.effect.MobEffects.DOLPHINS_GRACE,net.minecraft.world.effect.MobEffects.JUMP_BOOST);
            var groups=List.of(miningEffects,combatEffects,exploreEffects);
            var testPresetNames=List.of("mining","combat","explore");
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                for(var effect:miningEffects)assertEffect(p,effect,6);
                for(var effect:combatEffects)assertEffect(p,effect,2);
                for(var effect:exploreEffects)assertEffect(p,effect,0);
                assertEffect(p,net.minecraft.world.effect.MobEffects.NIGHT_VISION,0);
            });
            // A malicious/out-of-range request must not replace the valid effect.
            context.runOnClient(mc->{
                for(String invalid:List.of("test-mining-0","test-mining-257","test-mining--1","test-mining-nope","test-off-unknown"))
                    ClientPlayNetworking.send(new Request("!"+invalid));
            });
            context.waitTicks(4);
            world.getServer().runOnServer(server->assertEffect(server.getPlayerList().getPlayers().getFirst(),
                net.minecraft.world.effect.MobEffects.HASTE,6));
            // Reproduce the previous remove/add path without modifying the production
            // command: record whether 20 -> 50 synced and changed actual mining progress.
            for(int level:new int[]{20,50}){
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    p.removeEffect(net.minecraft.world.effect.MobEffects.HASTE);
                    p.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.HASTE,-1,level-1,false,false,true));
                });
                context.waitTicks(6);
                context.runOnClient(mc->{
                    var effect=mc.player.getEffect(net.minecraft.world.effect.MobEffects.HASTE);
                    float progress=Blocks.OBSIDIAN.defaultBlockState().getDestroyProgress(mc.player,mc.level,mc.player.blockPosition());
                    System.out.println("SayIt legacy haste probe: requested="+level
                        +" client="+(effect==null?"missing":effect.getAmplifier()+1)+" progress="+progress);
                });
            }
            // New real command path, no off required between consecutive levels.
            // Compare vanilla block damage per tick on obsidian, where both
            // levels remain below the instant-break threshold.
            float[] clientProgress=new float[3],serverProgress=new float[3];
            int[] levels={20,50,20};
            for(int i=0;i<levels.length;i++){
                final int idx=i,level=levels[i];
                context.runOnClient(mc->mc.player.connection.sendCommand("test mining "+level));
                context.waitTicks(6);
                context.runOnClient(mc->{
                    assertEffect(mc.player,net.minecraft.world.effect.MobEffects.HASTE,level-1);
                    clientProgress[idx]=Blocks.OBSIDIAN.defaultBlockState().getDestroyProgress(mc.player,mc.level,mc.player.blockPosition());
                });
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    assertEffect(p,net.minecraft.world.effect.MobEffects.HASTE,level-1);
                    serverProgress[idx]=Blocks.OBSIDIAN.defaultBlockState().getDestroyProgress(p,p.level(),p.blockPosition());
                    assertEffect(p,net.minecraft.world.effect.MobEffects.NIGHT_VISION,0);
                });
            }
            for(float[] progress:List.of(clientProgress,serverProgress)){
                if(!(progress[0]>0 && progress[1]>progress[0]*1.5f
                    && Math.abs(progress[2]-progress[0])<progress[0]*0.05f))
                    throw new AssertionError("Haste 20 -> 50 -> 20 did not immediately change mining progress: "+java.util.Arrays.toString(progress));
            }
            System.out.println("SayIt repeated haste level and mining progress passed: client="
                +java.util.Arrays.toString(clientProgress)+" server="+java.util.Arrays.toString(serverProgress));
            // Restore the earlier fixture for the selective-off tests.
            context.runOnClient(mc->mc.player.connection.sendCommand("test mining 7"));
            context.waitTicks(5);
            for(int i=0;i<testPresetNames.size();i++){
                final int selected=i;
                context.runOnClient(mc->mc.player.connection.sendCommand("test off "+testPresetNames.get(selected)));
                context.waitTicks(5);
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    for(int j=0;j<groups.size();j++)for(var effect:groups.get(j)){
                        if(j<=selected){if(p.hasEffect(effect))throw new AssertionError("Selective off retained "+effect);}
                        else assertEffect(p,effect,j==1?2:0);
                    }
                    assertEffect(p,net.minecraft.world.effect.MobEffects.NIGHT_VISION,0);
                });
            }
            context.runOnClient(mc->mc.player.connection.sendCommand("test all 10"));
            context.waitTicks(5);
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                for(var group:groups)for(var effect:group)assertEffect(p,effect,9);
            });
            context.runOnClient(mc->mc.player.connection.sendCommand("test off all"));
            context.waitTicks(5);
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                for(var group:groups)for(var effect:group)
                    if(p.hasEffect(effect))throw new AssertionError("Off all retained "+effect);
                assertEffect(p,net.minecraft.world.effect.MobEffects.NIGHT_VISION,0);
                p.removeAllEffects();
            });
            System.out.println("SayIt test presets, explicit levels and selective off passed");
            // Test readiness gating in the actual screen without downloading a model in CI.
            context.runOnClient(mc->{
                var welcome=mc.gui.screen();
                var ready=new java.util.concurrent.atomic.AtomicBoolean(false);
                var failed=new java.util.concurrent.atomic.AtomicBoolean(false);
                var sent=new java.util.ArrayList<String>();
                var setup=new ChallengeScreen("menu/SETUP/16/BOTH/false/false/false/true/true",
                        sent::add,"V","B",ready::get,failed::get,()->"음성 인식 테스트");
                mc.gui.setScreen(setup);
                var start=setup.children().stream()
                    .filter(c->c instanceof net.minecraft.client.gui.components.Button b&&b.getMessage().getString().contains("음성 인식 준비 중"))
                    .map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow();
                if(start.active)throw new AssertionError("Start available before voice preflight");
                start.onPress(new net.minecraft.client.input.KeyEvent(0,0,0,false));
                if(!sent.isEmpty())throw new AssertionError("Setup submitted before voice preflight");
                ready.set(true);setup.tick();
                if(!start.active||!start.getMessage().getString().contains("게임 시작"))
                    throw new AssertionError("Prepared start did not become available");
                ready.set(false);failed.set(true);setup.tick();
                if(!start.active||!start.getMessage().getString().contains("마이크 없이"))
                    throw new AssertionError("Voice failure must have explicit fallback");
                mc.gui.setScreen(welcome);
                System.out.println("SayIt preflight setup gating passed");
            });
            for(String label:List.of("게임 시작","모드 설정","아이템","이전","이전")){
                context.runOnClient(mc->{
                    var screen=mc.gui.screen();
                    if(label.equals("아이템") && screen.children().stream().anyMatch(c->
                            c instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().contains("화면 설정")))
                        throw new AssertionError("HUD settings must not appear in pre-game setup");
                    var button=screen.children().stream()
                        .filter(c->c instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().contains(label))
                        .map(c->(net.minecraft.client.gui.components.Button)c).findFirst().orElseThrow();
                    button.onPress(new net.minecraft.client.input.KeyEvent(0,0,0,false));
                });
                context.waitTicks(2);
            }
            context.runOnClient(mc->mc.gui.screen().onClose());
            context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_U);
            context.waitTicks(2);
            context.runOnClient(mc->{if(mc.gui.screen()!=null)throw new AssertionError("U must not open HUD settings before challenge starts");});
            context.runOnClient(mc->{
                var names=new SayItClient().names();
                if(names==null) throw new AssertionError("Official Korean dictionary unavailable");
                var official=names.officialNames();
                int checked=0;
                // Exhaustive comparison against official names for all eligible multi-syllable full labels,
                // and reject generated fragments.
                for(String keyword:new java.util.TreeSet<>(official.values())){
                    if(!keyword.matches("[가-힣]{2,40}") || Names.NO_TARGET_WORDS.contains(keyword)) continue;
                    var match=names.voice(RulesForClient.result(keyword));
                    var actual=new java.util.HashSet<String>(); match.forEach(m->actual.addAll(m.ids()));
                    for(var entry:official.entrySet()) if(expectedSubstring(keyword,entry.getKey(),entry.getValue()) && !actual.contains(entry.getKey()))
                        throw new AssertionError("Missing substring target: "+keyword+" -> "+entry.getKey());
                    checked++;
                }
                if(!names.fragments().isEmpty())throw new AssertionError("Arbitrary fragments still indexed");
                for(String bogus:List.of("호기","몬드","요석"))
                    if(!names.voice(RulesForClient.result(bogus)).isEmpty())throw new AssertionError("Invalid fragment admitted: "+bogus);
                System.out.println("SayIt official names checked="+checked+"; no arbitrary fragments");
                // Ensure a large multi-family selection is never silently discarded at packet boundary.
                var many=new java.util.ArrayList<String>();
                for(int i=0;i<700;i++) many.add("minecraft:fixture_"+i+"_"+"x".repeat(80));
                var packets=VoiceRequest.batches(List.of(new Names.Match("시험",many)));
                var reconstructed=new java.util.ArrayList<String>();
                for(var packet:packets){
                    int bytes=1, ids=0;
                    for(var match:packet.matches()){bytes+=match.packetBytes();ids+=match.ids().size();reconstructed.addAll(match.ids());}
                    if(bytes>Names.MAX_PAYLOAD_BYTES||ids>Names.MAX_IDS||packet.matches().size()>Names.MAX_GROUPS)
                        throw new AssertionError("Oversized batch");
                }
                if(!reconstructed.equals(many)) throw new AssertionError("Large selection lost IDs");
                for(String key:List.of("사암","테라코타","심층","심층암")){
                    var matches=names.voice(RulesForClient.result(key));
                    var actual=new java.util.HashSet<String>(); matches.forEach(m->actual.addAll(m.ids()));
                    for(var entry:official.entrySet()) if(expectedSubstring(key,entry.getKey(),entry.getValue()) && !actual.contains(entry.getKey()))
                        throw new AssertionError("Missing material target: "+key+" -> "+entry.getKey());
                    if(actual.isEmpty()) throw new AssertionError("Empty material selection: "+key);
                }
                for(var mode:Session.Target.values()){
                    var dict=mode==Session.Target.BLOCKS?names:new SayItClient().names(mode);
                    for(String phrase:List.of("블록이 여기 있네","아몬드가 있네","아 몬드"))
                        if(!dict.voice(RulesForClient.result(phrase)).isEmpty())
                            throw new AssertionError("Non-target utterance matched: "+mode+" "+phrase);
                    if(dict.voice(RulesForClient.result("다이아몬드")).isEmpty())
                        throw new AssertionError("Diamond keyword lost: "+mode);
                    for(var match:dict.voice(RulesForClient.result("심층암이 있네")))
                        if(match.ids().stream().anyMatch(id->id.contains("deepslate_") && id.endsWith("_ore")))
                            throw new AssertionError("Deepslate keyword included ore: "+mode);
                }
                var torch=names.voice(RulesForClient.result("횃불"));
                if(torch.isEmpty() || !torch.getFirst().ids().containsAll(List.of("minecraft:torch","minecraft:wall_torch")))
                    throw new AssertionError("Official torch mapping failed: "+torch);
                var grass=names.voice(RulesForClient.result("잔디"));
                if(grass.isEmpty() || !grass.getFirst().ids().containsAll(List.of("minecraft:grass_block","minecraft:tall_grass")))
                    throw new AssertionError("Official grass mapping failed: "+grass);
                for(String alias:List.of("낙엽","나뭇잎","잎")){
                    var leaves=names.voice(RulesForClient.result(alias));
                    if(leaves.isEmpty() || !leaves.getFirst().ids().containsAll(List.of("minecraft:oak_leaves","minecraft:birch_leaves","minecraft:leaf_litter")))
                        throw new AssertionError("Official leaf alias failed: "+alias+" "+leaves);
                }
                var chest=names.voice(RulesForClient.result("상자"));
                if(chest.isEmpty() || !chest.getFirst().ids().contains("minecraft:chest"))
                    throw new AssertionError("Official chest mapping failed: "+chest);
            });
            var at=new AtomicReference<BlockPos>();
            var chat=new java.util.concurrent.CopyOnWriteArrayList<GuideResult>();
            var prompts=new java.util.concurrent.CopyOnWriteArrayList<net.minecraft.network.chat.Component>();
            SayItClient.guideObserver=chat::add;
            ClientReceiveMessageEvents.GAME.register((message,overlay)->{
                if(!overlay && message.getString().startsWith("재시작을 하시겠습니까?"))prompts.add(message);
                if (!overlay && message.getString().startsWith("Say It! ") && message.getString().contains(" 삭제됨"))
                    throw new AssertionError("Deletion notification leaked into chat: "+message.getString());
            });
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                var clocks=server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK);
                server.clockManager().setTotalTicks(clocks.getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD),42000L);
                server.forceGameTimeSynchronization();
                var pos=player.blockPosition().offset(3,4,1);
                at.set(pos);
                player.getInventory().setItem(0,new ItemStack(Items.DIAMOND,5));
                player.getInventory().setItem(1,new ItemStack(Items.IRON_INGOT,9));
                player.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
                player.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.SHIELD));
                player.level().setBlock(pos,Blocks.IRON_ORE.defaultBlockState(),3);
                player.level().setBlock(pos.above(),Blocks.DEEPSLATE_IRON_ORE.defaultBlockState(),3);
                player.level().setBlock(pos.east(),Blocks.IRON_BLOCK.defaultBlockState(),3);
                player.level().setBlock(pos.east().above(),Blocks.COAL_ORE.defaultBlockState(),3);
                player.level().setBlock(new BlockPos(pos.getX(),pos.getY()+11,pos.getZ()),Blocks.IRON_ORE.defaultBlockState(),3);
                player.level().setBlock(player.blockPosition().offset(20,4,1),Blocks.IRON_ORE.defaultBlockState(),3);
            });
            context.waitFor(mc->mc.level.getBlockState(at.get()).getBlock()==Blocks.IRON_ORE);
            context.waitFor(mc->mc.level.getOverworldClockTime()>=42000);
            context.runOnClient(mc->ClientPlayNetworking.send(new Request("minecraft:iron_ore")));
            context.waitTicks(10);
            context.runOnClient(mc->mc.player.connection.sendCommand("sayit session setup"));
            context.runOnClient(mc->mc.player.connection.sendCommand("sayit session 32"));
            context.runOnClient(mc->mc.player.connection.sendCommand("sayit session confirm"));
            context.runOnClient(mc->ClientPlayNetworking.send(new Request("minecraft:iron_ore")));
            context.waitTicks(10);
            context.runOnClient(mc->{if(mc.level.getBlockState(at.get()).isAir()) throw new AssertionError("deleted during countdown");});
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                if(player.getInventory().isEmpty()) throw new AssertionError("inventory cleared before countdown completed");
                if(player.gameMode.getGameModeForPlayer()!=GameType.ADVENTURE)
                    throw new AssertionError("countdown must use adventure mode");
            });
            context.waitTicks(70);
            context.waitFor(mc->mc.level.getOverworldClockTime()<1000);
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                if(player.level().getOverworldClockTime()>1000) throw new AssertionError("world time was not reset at start");
                if(player.gameMode.getGameModeForPlayer()!=GameType.SURVIVAL || !player.getInventory().isEmpty()
                    || !player.getItemBySlot(EquipmentSlot.HEAD).isEmpty() || !player.getItemBySlot(EquipmentSlot.OFFHAND).isEmpty())
                    throw new AssertionError("challenge start must clear inventory and set survival mode");
            });
            context.takeScreenshot("sayit-ingame-ui-shortcut");
            context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_U);
            context.waitForScreen(HudEditorScreen.class);
            exerciseHudEditor(context);
            context.waitFor(mc->mc.gui.screen()==null);
            // The editor persistence test toggles the guide off. Restore it before
            // exercising the actual server result popup, without changing player defaults.
            context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_U);
            context.waitForScreen(HudEditorScreen.class);
            if(!context.computeOnClient(mc->((HudEditorScreen)mc.gui.screen()).guideEnabled() && ((HudEditorScreen)mc.gui.screen()).hudEnabled())){
                context.clickScreenButton("표시 설정");context.waitForScreen(HudSettingsScreen.class);
                if(context.computeOnClient(mc->mc.gui.screen().children().stream().anyMatch(c->c instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("전체 UI: OFF"))))pressContaining(context,"전체 UI:");
                if(context.computeOnClient(mc->mc.gui.screen().children().stream().anyMatch(c->c instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("인식·삭제 안내: OFF"))))pressContaining(context,"인식·삭제 안내");
                context.clickScreenButton("완료");
                context.waitForScreen(HudEditorScreen.class);
            }
            context.clickScreenButton("저장");context.waitFor(mc->mc.gui.screen()==null);
            context.runOnClient(mc->{
                if(mc.level.getBlockState(at.get()).getBlock()!=Blocks.IRON_ORE)
                    throw new AssertionError("deleted before explicit start");
                mc.player.connection.sendCommand("sayit delete 철 광석");
            });
            context.waitFor(mc->mc.level.getBlockState(at.get()).isAir());
            context.waitFor(mc->mc.level.getBlockState(new BlockPos(at.get().getX(),at.get().getY()+11,at.get().getZ())).isAir());
            context.runOnClient(mc->{
                if (mc.level.getBlockState(at.get().above()).getBlock()!=Blocks.DEEPSLATE_IRON_ORE)
                    throw new AssertionError("compound ore was deleted");
                if(mc.level.getBlockState(at.get().offset(17,0,0)).getBlock()!=Blocks.IRON_ORE)
                    throw new AssertionError("32 cube boundary was ignored");
            });
            context.waitTicks(10);
            context.runOnClient(mc->{
                chat.clear();
                ClientPlayNetworking.send(new VoiceRequest(List.of(
                    new Names.Match("철",List.of("minecraft:iron_ore","minecraft:deepslate_iron_ore","minecraft:iron_block")),
                    new Names.Match("유리",List.of("minecraft:glass")))));
            });
            context.waitFor(mc->mc.level.getBlockState(at.get().above()).isAir()
                && mc.level.getBlockState(at.get().east()).isAir());
            context.waitFor(mc->!chat.isEmpty());
            context.runOnClient(mc->{
                if (!mc.level.getBlockState(at.get().above()).isAir() || !mc.level.getBlockState(at.get().east()).isAir())
                    throw new AssertionError("multi-block voice group did not erase both iron blocks");
                if (mc.level.getBlockState(at.get().east().above()).getBlock()!=Blocks.COAL_ORE)
                    throw new AssertionError("non-target coal was erased");
                if(chat.size()!=1) throw new AssertionError("Unexpected chat: "+chat);
                actualReport(chat,0,Blocks.DEEPSLATE_IRON_ORE,Blocks.IRON_BLOCK);
            });
            context.takeScreenshot("sayit-single-line-deletion");
            // Invalid fragments must not erase anything; a real name still deletes matching types.
            var diamond=new AtomicReference<BlockPos>();
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                var pos=player.blockPosition().offset(5,5,3);diamond.set(pos);
                player.level().setBlock(pos,Blocks.DIAMOND_BLOCK.defaultBlockState(),3);
                player.level().setBlock(pos.east(),Blocks.DIAMOND_ORE.defaultBlockState(),3);
            });
            context.waitFor(mc->mc.level.getBlockState(diamond.get()).is(Blocks.DIAMOND_BLOCK)
                && mc.level.getBlockState(diamond.get().east()).is(Blocks.DIAMOND_ORE));
            context.runOnClient(mc->{
                chat.clear();
                var names=new SayItClient().names();
                if(!names.voice(RulesForClient.result("몬드")).isEmpty() || !names.voice(RulesForClient.result("호기")).isEmpty())
                    throw new AssertionError("Invalid fragment fixture matched");
                var selection=names.voice(RulesForClient.result("다이아몬드"));
                if(selection.isEmpty()) throw new AssertionError("Canonical diamond fixture missing");
                for(var request:VoiceRequest.batches(selection)) ClientPlayNetworking.send(request);
            });
            context.waitFor(mc->mc.level.getBlockState(diamond.get()).isAir()
                && mc.level.getBlockState(diamond.get().east()).isAir() && !chat.isEmpty());
            context.runOnClient(mc->{
                if(chat.size()!=1 || !chat.getFirst().words().equals("다이아몬드"))
                    throw new AssertionError("Fragment leaked to report "+chat);
                actualReport(chat,0,Blocks.DIAMOND_BLOCK,Blocks.DIAMOND_ORE);
            });
            // Actual placement, dictionary, request, queue, server deletion and client sync.
            var fixture=new AtomicReference<BlockPos>();
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                var pos=player.blockPosition().offset(-5,4,-5);
                fixture.set(pos);
                var level=player.level();
                level.setBlock(pos,Blocks.GRASS_BLOCK.defaultBlockState(),3);
                level.setBlock(pos.east().below(),Blocks.DIRT.defaultBlockState(),3);
                level.setBlock(pos.east(),Blocks.SHORT_GRASS.defaultBlockState(),3);
                level.setBlock(pos.offset(2,-1,0),Blocks.STONE.defaultBlockState(),3);
                level.setBlock(pos.offset(2,0,0),Blocks.TORCH.defaultBlockState(),3);
                var wall=Blocks.WALL_TORCH.defaultBlockState();
                level.setBlock(pos.offset(3,0,1),Blocks.STONE.defaultBlockState(),3);
                level.setBlock(pos.offset(3,0,0),wall.setValue(net.minecraft.world.level.block.WallTorchBlock.FACING,net.minecraft.core.Direction.NORTH),3);
                level.setBlock(pos.offset(4,0,0),Blocks.CHEST.defaultBlockState(),3);
                level.setBlock(pos.offset(5,0,0),Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT,true),3);
                level.setBlock(pos.offset(6,0,0),Blocks.BIRCH_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT,true),3);
                level.setBlock(pos.offset(7,0,0),Blocks.STONE.defaultBlockState(),3);
            });
            context.waitFor(mc->mc.level.getBlockState(fixture.get()).is(Blocks.GRASS_BLOCK)
                && mc.level.getBlockState(fixture.get().east()).is(Blocks.SHORT_GRASS)
                && mc.level.getBlockState(fixture.get().offset(2,0,0)).is(Blocks.TORCH)
                && mc.level.getBlockState(fixture.get().offset(3,0,0)).is(Blocks.WALL_TORCH)
                && mc.level.getBlockState(fixture.get().offset(4,0,0)).is(Blocks.CHEST)
                && mc.level.getBlockState(fixture.get().offset(5,0,0)).is(Blocks.OAK_LEAVES)
                && mc.level.getBlockState(fixture.get().offset(6,0,0)).is(Blocks.BIRCH_LEAVES));
            context.runOnClient(mc->{
                chat.clear();
                var names=new SayItClient().names();
                for(String keyword:List.of("잔디","횃불","상자","낙엽"))
                    ClientPlayNetworking.send(new VoiceRequest(names.voice(RulesForClient.result(keyword))));
            });
            context.waitFor(mc->{
                for(int i=0;i<=6;i++) if(!mc.level.getBlockState(fixture.get().offset(i,0,0)).isAir()) return false;
                return chat.size()>=4;
            });
            context.runOnClient(mc->{
                if(!mc.level.getBlockState(fixture.get().offset(7,0,0)).is(Blocks.STONE))
                    throw new AssertionError("Unrelated stone was erased");
                if(chat.size()!=4) throw new AssertionError("Unexpected consecutive chat: "+chat);
                actualReport(chat,0,Blocks.GRASS_BLOCK,Blocks.SHORT_GRASS);
                actualReport(chat,1,Blocks.TORCH);
                actualReport(chat,2,Blocks.CHEST);
                actualReport(chat,3,Blocks.OAK_LEAVES,Blocks.BIRCH_LEAVES);
            });
            var materials=new AtomicReference<BlockPos>();
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                var pos=player.blockPosition().offset(-7,6,4); materials.set(pos);
                var blocks=List.of(Blocks.SANDSTONE,Blocks.SMOOTH_SANDSTONE,Blocks.RED_SANDSTONE,Blocks.SANDSTONE_STAIRS,
                    Blocks.TERRACOTTA,materialVariant("blue_terracotta"),materialVariant("blue_glazed_terracotta"),
                    Blocks.DEEPSLATE,Blocks.POLISHED_DEEPSLATE,Blocks.DEEPSLATE_IRON_ORE,Blocks.STONE);
                for(int i=0;i<blocks.size();i++) player.level().setBlock(pos.offset(i,0,0),blocks.get(i).defaultBlockState(),3);
                // Same family at the upper cube edge and clipped lower world edge.
                player.level().setBlock(new BlockPos(pos.getX(),pos.getY()+9,pos.getZ()),Blocks.SMOOTH_SANDSTONE.defaultBlockState(),3);
                player.level().setBlock(new BlockPos(pos.getX(),player.level().getMinY(),pos.getZ()),Blocks.TERRACOTTA.defaultBlockState(),3);
            });
            context.waitFor(mc->mc.level.getBlockState(materials.get()).is(Blocks.SANDSTONE)
                && mc.level.getBlockState(materials.get().offset(9,0,0)).is(Blocks.DEEPSLATE_IRON_ORE));
            context.runOnClient(mc->{
                chat.clear();
                var names=new SayItClient().names();
                for(String keyword:List.of("블록","아몬드","사암","테라코타","심층암"))
                    for(var request:VoiceRequest.batches(names.voice(RulesForClient.result(keyword))))
                        ClientPlayNetworking.send(request);
            });
            context.waitFor(mc->{
                for(int i=0;i<9;i++) if(!mc.level.getBlockState(materials.get().offset(i,0,0)).isAir()) return false;
                var pos=materials.get();
                return mc.level.getBlockState(new BlockPos(pos.getX(),pos.getY()+9,pos.getZ())).isAir()
                    && mc.level.getBlockState(new BlockPos(pos.getX(),mc.level.getMinY(),pos.getZ())).isAir()
                    && chat.size()>=3;
            });
            context.runOnClient(mc->{
                if(!mc.level.getBlockState(materials.get().offset(9,0,0)).is(Blocks.DEEPSLATE_IRON_ORE))
                    throw new AssertionError("Deepslate ore must survive the stone keyword");
                if(!mc.level.getBlockState(materials.get().offset(10,0,0)).is(Blocks.STONE)) throw new AssertionError("Non-target stone erased");
                if(chat.size()!=3) throw new AssertionError("Unexpected material chat "+chat);
                actualReport(chat,0,Blocks.SANDSTONE,Blocks.SMOOTH_SANDSTONE,Blocks.RED_SANDSTONE,Blocks.SANDSTONE_STAIRS);
                actualReport(chat,1,Blocks.TERRACOTTA,materialVariant("blue_terracotta"),materialVariant("blue_glazed_terracotta"));
                actualReport(chat,2,Blocks.DEEPSLATE,Blocks.POLISHED_DEEPSLATE);
            });
            var noisy=new AtomicReference<BlockPos>();
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                var pos=p.blockPosition().offset(-4,7,-3); noisy.set(pos);
                p.level().setBlock(pos,Blocks.ANDESITE.defaultBlockState(),3);
                p.level().setBlock(pos.east(),Blocks.POLISHED_ANDESITE.defaultBlockState(),3);
                p.level().setBlock(pos.east().east(),Blocks.STONE.defaultBlockState(),3);
            });
            context.waitFor(mc->mc.level.getBlockState(noisy.get()).is(Blocks.ANDESITE)
                && mc.level.getBlockState(noisy.get().east()).is(Blocks.POLISHED_ANDESITE));
            context.runOnClient(mc->{
                chat.clear();
                var names=new SayItClient().names();
                String json="{\"text\":\"안산암 버시 뭐\",\"result\":[{\"word\":\"안산암\",\"conf\":0.15},{\"word\":\"버시\",\"conf\":0.1},{\"word\":\"뭐\",\"conf\":0.1}]}";
                var selected=names.voice(json);
                if(selected.isEmpty()) throw new AssertionError("Noisy transcript dropped");
                for(var request:VoiceRequest.batches(selected)) ClientPlayNetworking.send(request);
            });
            context.waitFor(mc->mc.level.getBlockState(noisy.get()).isAir()
                && mc.level.getBlockState(noisy.get().east()).isAir() && !chat.isEmpty());
            context.runOnClient(mc->{
                if(!mc.level.getBlockState(noisy.get().east().east()).is(Blocks.STONE))
                    throw new AssertionError("Unrelated stone erased");
                if(chat.size()!=1) throw new AssertionError("Noisy transcript chat "+chat);
                actualReport(chat,0,Blocks.ANDESITE,Blocks.POLISHED_ANDESITE);
            });
            // User report: recognized 흑, not the written block name 흙.
            var soil=new AtomicReference<BlockPos>();
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                var pos=p.blockPosition().offset(-3,8,-4); soil.set(pos);
                p.level().setBlock(pos,Blocks.DIRT.defaultBlockState(),3);
                p.level().setBlock(pos.east(),Blocks.COARSE_DIRT.defaultBlockState(),3);
                p.level().setBlock(pos.east().east(),Blocks.OBSIDIAN.defaultBlockState(),3);
            });
            context.waitFor(mc->mc.level.getBlockState(soil.get()).is(Blocks.DIRT)
                && mc.level.getBlockState(soil.get().east()).is(Blocks.COARSE_DIRT));
            context.runOnClient(mc->{
                chat.clear();
                var names=new SayItClient().names();
                if(!names.words().contains("흑")) throw new AssertionError("Pronunciation alias absent from grammar");
                var selected=names.voice("{\"text\":\"흑\"}");
                if(selected.size()!=1 || !selected.getFirst().label().equals("흙") ||
                    !selected.getFirst().ids().containsAll(List.of("minecraft:dirt","minecraft:coarse_dirt")))
                    throw new AssertionError("Official soil pronunciation alias failed: "+selected);
                for(var request:VoiceRequest.batches(selected)) ClientPlayNetworking.send(request);
            });
            context.waitFor(mc->mc.level.getBlockState(soil.get()).isAir()
                && mc.level.getBlockState(soil.get().east()).isAir() && !chat.isEmpty());
            context.runOnClient(mc->{
                if(!mc.level.getBlockState(soil.get().east().east()).is(Blocks.OBSIDIAN))
                    throw new AssertionError("흑 incorrectly erased 흑요석");
                if(chat.size()!=1 || !chat.getFirst().words().equals("흙")) throw new AssertionError("Soil alias chat "+chat);
                actualReport(chat,0,Blocks.DIRT,Blocks.COARSE_DIRT);
            });
            // Use a player-loaded chunk and query after the entity tracker has ticked.
            var support=at.get().offset(0,5,0);
            var area=new net.minecraft.world.phys.AABB(support.above()).inflate(3);
            for(boolean silent:new boolean[]{true,false}){
                world.getServer().runOnServer(server->{
                    var w=server.getPlayerList().getPlayers().getFirst().level();
                    w.setBlock(support.below(),Blocks.STONE.defaultBlockState(),2);
                    w.setBlock(support,Blocks.STONE.defaultBlockState(),2);
                    w.setBlock(support.above(),Blocks.TORCH.defaultBlockState(),2);
                    DropScope.replace(w,support,Blocks.AIR.defaultBlockState(),silent);
                    if(!w.getBlockState(support.above()).isAir() || DropScope.active())
                        throw new AssertionError("Support update failed");
                });
                context.waitTicks(3);
                world.getServer().runOnServer(server->{
                    var w=server.getPlayerList().getPlayers().getFirst().level();
                    int drops=w.getEntities((net.minecraft.world.entity.Entity)null,area,
                        e->e instanceof net.minecraft.world.entity.item.ItemEntity item && item.getItem().getItem()==Items.TORCH).size();
                    System.out.println("SayIt torch cascade silent="+silent+" drops="+drops);
                    if(silent?drops!=0:drops<1) throw new AssertionError("Unexpected torch cascade count "+drops+" silent="+silent);
                });
            }
            // Actual voice packet with drops enabled, alongside ordinary vanilla drops.
            context.runOnClient(mc->{
                for(String key:List.of("stop","setup","blocks","16","drops-on","clear-off","time-off","confirm"))
                    ClientPlayNetworking.send(new Request("!"+key));
            });
            context.waitTicks(75);
            var voiceBlock=new AtomicReference<BlockPos>();
            var ordinaryDrop=new AtomicReference<net.minecraft.world.entity.item.ItemEntity>();
            var voiceDrop=new AtomicReference<net.minecraft.world.entity.item.ItemEntity>();
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                var w=p.level();
                var pos=p.blockPosition().offset(5,5,0);
                voiceBlock.set(pos);
                w.setBlock(pos,Blocks.LAPIS_BLOCK.defaultBlockState(),3);
                w.setBlock(pos.east(),Blocks.LAPIS_BLOCK.defaultBlockState(),3);
                w.destroyBlock(pos.east(),true);
            });
            context.waitTicks(3);
            world.getServer().runOnServer(server->{
                var w=server.getPlayerList().getPlayers().getFirst().level();
                var pos=voiceBlock.get();
                var items=w.getEntities((net.minecraft.world.entity.Entity)null,
                    new net.minecraft.world.phys.AABB(pos).inflate(4),
                    e->e instanceof net.minecraft.world.entity.item.ItemEntity item && item.getItem().is(Items.LAPIS_BLOCK));
                if(items.size()!=1)throw new AssertionError("Expected one ordinary block drop: "+items.size());
                var item=(net.minecraft.world.entity.item.ItemEntity)items.getFirst();
                if(DropScope.isVoiceDrop(item))throw new AssertionError("Ordinary drop marked as voice");
                item.setNoGravity(true);item.setPos(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5);item.setDeltaMovement(0,0,0);
                ordinaryDrop.set(item);
            });
            context.runOnClient(mc->ClientPlayNetworking.send(new VoiceRequest(List.of(new Names.Match("청금석 블록",List.of("minecraft:lapis_block"))))));
            context.waitFor(mc->mc.level.getBlockState(voiceBlock.get()).isAir());
            context.waitTicks(3);
            world.getServer().runOnServer(server->{
                var w=server.getPlayerList().getPlayers().getFirst().level();
                var pos=voiceBlock.get();
                var items=w.getEntities((net.minecraft.world.entity.Entity)null,
                    new net.minecraft.world.phys.AABB(pos).inflate(4),
                    e->e instanceof net.minecraft.world.entity.item.ItemEntity item && item.getItem().is(Items.LAPIS_BLOCK));
                if(items.size()!=2)throw new AssertionError("Voice and ordinary drops merged or missing: "+items.size());
                var item=(net.minecraft.world.entity.item.ItemEntity)items.stream().filter(e->DropScope.isVoiceDrop((net.minecraft.world.entity.item.ItemEntity)e)).findFirst().orElseThrow();
                int age=((com.darkkyoung.sayit.mixin.VoiceDropAge)item).sayit$getAge();
                if(age<DropScope.VOICE_DROP_AGE || age>=DropScope.VOICE_DROP_AGE+80 || DropScope.voiceDrop())
                    throw new AssertionError("Voice drop age or scope incorrect: "+age);
                item.setNoGravity(true);item.setPos(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5);item.setDeltaMovement(0,0,0);
                voiceDrop.set(item);
            });
            // Do not simulate the expiry: let vanilla tick the entities.
            context.waitTicks(100);
            world.getServer().runOnServer(server->{
                if(voiceDrop.get().isRemoved() || ordinaryDrop.get().isRemoved()
                        || ordinaryDrop.get().getItem().getCount()!=1)
                    throw new AssertionError("Early despawn or mixed lifetime merge");
            });
            for(int i=0;i<40;i++){
                context.waitTicks(10);
                if(voiceDrop.get().isRemoved())break;
            }
            world.getServer().runOnServer(server->{
                if(!voiceDrop.get().isRemoved() || ordinaryDrop.get().isRemoved()
                        || ordinaryDrop.get().getItem().getCount()!=1)
                    throw new AssertionError("15 second voice-only expiry failed");
                System.out.println("SayIt voice drop lifetime passed: ordinary drop retained");
            });
            for(String mode:List.of("items","both")){
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    var clocks=server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK);
                    server.clockManager().setTotalTicks(clocks.getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD),42000L);
                    p.getInventory().setItem(2,new ItemStack(Items.DIAMOND,7));
                    p.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.DIAMOND_HELMET));
                });
                context.runOnClient(mc->{
                    for(String key:List.of("stop","setup",mode,"drops-off","clear-off","time-off","confirm"))
                        ClientPlayNetworking.send(new Request("!"+key));
                });
                context.waitTicks(75);
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    if(p.level().getOverworldClockTime()<42000) throw new AssertionError("time-off must preserve the world time");
                    if(p.getInventory().getItem(2).getCount()!=7 || !p.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET))
                        throw new AssertionError("clear-off must keep inventory and armor");
                    p.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,12));
                    p.getInventory().setItem(1,new ItemStack(Items.DIAMOND,3));
                    p.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
                    p.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.IRON_SWORD));
                    p.level().setBlock(at.get(),Blocks.IRON_ORE.defaultBlockState(),3);
                });
                context.waitFor(mc->mc.player.getInventory().getItem(0).getCount()==12 && mc.level.getBlockState(at.get()).is(Blocks.IRON_ORE));
                context.runOnClient(mc->{
                    chat.clear();
                    var dict=new SayItClient().names(mode.equals("both")?Session.Target.BOTH:Session.Target.ITEMS);
                    var selection=dict.voice(RulesForClient.result("철이 있네"));
                    for(var request:VoiceRequest.batches(selection)) ClientPlayNetworking.send(request);
                    if(mode.equals("items")) ClientPlayNetworking.send(new Request("minecraft:iron_ore"));
                });
                context.waitFor(mc->!chat.isEmpty() && mc.player.getInventory().getItem(0).isEmpty());
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    if(!p.getItemBySlot(EquipmentSlot.HEAD).isEmpty() || !p.getItemBySlot(EquipmentSlot.OFFHAND).isEmpty()
                        || p.getInventory().getItem(1).getCount()!=3 || p.level().getBlockState(at.get()).isAir()!=mode.equals("both")
                        || chat.size()!=1) throw new AssertionError("Target mode "+mode+" "+chat);
                });
                context.runOnClient(mc->{
                    actualItemReport(chat,Items.IRON_INGOT,Items.IRON_HELMET,Items.IRON_SWORD);
                    if(mode.equals("both")) actualReport(chat,0,Blocks.IRON_ORE);
                });
            }
            // Drive the actual menu, not a test-only relocation path. The final
            // challenge above has time-off and clear-off.
            var origin=new AtomicReference<BlockPos>();
            world.getServer().runOnServer(server->origin.set(server.getPlayerList().getPlayers().getFirst().blockPosition()));
            context.runOnClient(mc->ClientPlayNetworking.send(new Request("!menu")));
            context.waitForScreen(ChallengeScreen.class);
            pressContaining(context,"재시작");
            context.takeScreenshot("sayit-restart-confirm");
            pressContaining(context,"이전");
            pressContaining(context,"재시작");
            pressContaining(context,"재시작 (3초)");
            context.waitTicks(10);
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                if(p.gameMode.getGameModeForPlayer()!=GameType.ADVENTURE)
                    throw new AssertionError("Restart countdown not active");
            });
            context.runOnClient(mc->ClientPlayNetworking.send(new Request("!cancel")));
            context.waitTicks(5);
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                if(p.gameMode.getGameModeForPlayer()!=GameType.SURVIVAL
                    || SpawnDistance.valid(origin.get().getX(),origin.get().getZ(),p.getX(),p.getZ()))
                    throw new AssertionError("Cancel relocated player");
                if(p.getInventory().getItem(1).getCount()!=3) throw new AssertionError("Cancel removed inventory");
                origin.set(p.blockPosition());
            });
            // The voice command sends only the prompt request; the chat click uses the
            // normal client command path. A cancelled old link must be harmless.
            context.runOnClient(mc->ClientPlayNetworking.send(new Request("!restart-prompt")));
            context.waitFor(mc->prompts.size()==1);
            String no=clickCommand(prompts.getFirst(),"[아니오]");
            String staleYes=clickCommand(prompts.getFirst(),"[예]");
            context.runOnClient(mc->mc.player.connection.sendCommand(no.substring(1)));
            context.waitTicks(4);
            context.runOnClient(mc->mc.player.connection.sendCommand(staleYes.substring(1)));
            context.waitTicks(4);
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                if(p.gameMode.getGameModeForPlayer()!=GameType.SURVIVAL)
                    throw new AssertionError("Unconfirmed/stale prompt restarted");
            });
            context.runOnClient(mc->ClientPlayNetworking.send(new Request("!restart-prompt")));
            context.waitFor(mc->prompts.size()==2);
            String yes=clickCommand(prompts.getLast(),"[예]");
            context.runOnClient(mc->mc.player.connection.sendCommand(yes.substring(1)));
            var moved=new AtomicReference<BlockPos>();
            for(int i=0;i<75 && moved.get()==null;i++){
                context.waitTicks(10);
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    var config=p.getRespawnConfig();
                    if(config!=null && SpawnDistance.valid(origin.get().getX()+.5,origin.get().getZ()+.5,p.getX(),p.getZ())){
                        var spawn=config.respawnData().pos();
                        if(!config.forced()||!config.respawnData().dimension().equals(p.level().dimension())
                            || !SpawnDistance.valid(origin.get().getX()+.5,origin.get().getZ()+.5,spawn.getX()+.5,spawn.getZ()+.5)
                            || p.blockPosition().distSqr(spawn)>4)
                            throw new AssertionError("Invalid restart landing: config="+config+" player="+p.blockPosition());
                        if(p.getInventory().getItem(1).getCount()!=3 || p.level().getOverworldClockTime()<42000)
                            throw new AssertionError("Relocation prematurely changed items or world time");
                        moved.set(spawn);
                    }
                });
            }
            if(moved.get()==null) throw new AssertionError("Restart did not reach a safe position");
            world.getConnection().waitForChunksRender();
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                var spawn=moved.get();
                if(!SafeSpawn.safe(p.level(),spawn))
                    throw new AssertionError("New spawn unsafe after chunk render: spawn="+spawn+" player="+p.blockPosition()
                        +" floor="+p.level().getBlockState(spawn.below())+" feet="+p.level().getBlockState(spawn)
                        +" head="+p.level().getBlockState(spawn.above()));
            });
            // Relocation must return to page one, not resume deletion. Attempt
            // a real inventory deletion while the setup screen is open.
            context.waitForScreen(ChallengeScreen.class);
            context.takeScreenshot("sayit-restart-welcome");
            context.runOnClient(mc->ClientPlayNetworking.send(new VoiceRequest(List.of(
                new Names.Match("다이아몬드",List.of(Names.ITEM+"minecraft:diamond"))))));
            context.waitTicks(8);
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                if(p.getInventory().getItem(1).getCount()!=3)
                    throw new AssertionError("Deletion resumed before confirming new challenge");
            });
            pressContaining(context,"게임 시작");
            pressContaining(context,"모드 설정");
            // The CI machine may fail to prepare a real microphone/model; both
            // start labels contain this substring.
            context.waitFor(mc->mc.gui.screen() instanceof ChallengeScreen screen
                && screen.children().stream().anyMatch(w->w instanceof net.minecraft.client.gui.components.Button b
                    && b.active && b.getMessage().getString().contains("시작 (3초)")));
            pressContaining(context,"시작 (3초)");
            context.waitTicks(75);
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                if(p.gameMode.getGameModeForPlayer()!=GameType.SURVIVAL
                    || p.getInventory().getItem(1).getCount()!=3 || p.level().getOverworldClockTime()<42000
                    || p.getRespawnConfig()==null || !p.getRespawnConfig().respawnData().pos().equals(moved.get()))
                    throw new AssertionError("New challenge did not preserve setup and new spawn");
            });
            // Destroy the respawn spot before death. Recovery must not leave the
            // player inside a solid block or use the old remote world spawn.
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                var spawn=moved.get();
                p.level().setBlock(spawn,Blocks.STONE.defaultBlockState(),3);
                p.level().setBlock(spawn.above(),Blocks.STONE.defaultBlockState(),3);
                p.kill(p.level());
            });
            context.waitFor(mc->mc.player.isDeadOrDying());
            context.runOnClient(mc->mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundClientCommandPacket(
                net.minecraft.network.protocol.game.ServerboundClientCommandPacket.Action.PERFORM_RESPAWN)));
            var recovered=new AtomicReference<BlockPos>();
            for(int i=0;i<75 && recovered.get()==null;i++){
                context.waitTicks(10);
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    var config=p.getRespawnConfig();
                    if(p.isAlive()&&config!=null&&!config.respawnData().pos().equals(moved.get())
                        && SafeSpawn.safe(p.level(),config.respawnData().pos())){
                        if(Math.hypot(p.getX()-moved.get().getX(),p.getZ()-moved.get().getZ())>32)
                            throw new AssertionError("Recovery skipped nearby safe terrain");
                        recovered.set(config.respawnData().pos());
                    }
                });
            }
            if(recovered.get()==null) throw new AssertionError("Unsafe spawn was not recovered");
            System.out.println("SayIt safe restart and respawn passed");
            // Send a burst through the actual client network. Requests are deliberately
            // invalid targets so they stress admission without deleting unrelated terrain.
            context.runOnClient(mc->{
                for(int i=0;i<64;i++) ClientPlayNetworking.send(new VoiceRequest(List.of(
                    new Names.Match("시험",List.of("minecraft:missing_block")))));
            });
            context.waitTicks(60); // refill the per-session token bucket
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                p.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,7));
            });
            context.waitFor(mc->mc.player.getInventory().getItem(0).getCount()==7);
            context.runOnClient(mc->ClientPlayNetworking.send(new VoiceRequest(List.of(
                new Names.Match("철",List.of(Names.ITEM+"minecraft:iron_ingot"))))));
            context.waitFor(mc->mc.player.getInventory().getItem(0).isEmpty());
            // A stopped countdown must not later start a new challenge.
            context.runOnClient(mc->{
                for(String key:List.of("stop","setup","clear-off","time-off","confirm","stop"))
                    ClientPlayNetworking.send(new Request("!"+key));
            });
            context.waitTicks(75);
            context.waitForScreen(ChallengeScreen.class);
            world.getServer().runOnServer(server->{
                var p=server.getPlayerList().getPlayers().getFirst();
                if(p.gameMode.getGameModeForPlayer()==GameType.ADVENTURE)
                    throw new AssertionError("Countdown cancellation left adventure mode");
                p.getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,3));
            });
            context.runOnClient(mc->ClientPlayNetworking.send(new VoiceRequest(List.of(
                new Names.Match("철",List.of(Names.ITEM+"minecraft:iron_ingot"))))));
            context.waitTicks(8);
            world.getServer().runOnServer(server->{
                if(server.getPlayerList().getPlayers().getFirst().getInventory().getItem(0).getCount()!=3)
                    throw new AssertionError("Stopped session accepted deletion");
            });
            System.out.println("SayIt burst recovery and countdown cancellation passed");
            System.out.println("SayIt Korean client roundtrip passed");
        }
    }
}

final class RulesForClient {
    static String result(String word) {
        var root=new com.google.gson.JsonObject();
        root.addProperty("text",word);
        var token=new com.google.gson.JsonObject(); token.addProperty("word",word);token.addProperty("conf",0.99);
        var list=new com.google.gson.JsonArray();list.add(token);root.add("result",list);
        return root.toString();
    }
}
