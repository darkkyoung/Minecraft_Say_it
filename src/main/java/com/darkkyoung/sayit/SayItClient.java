package com.darkkyoung.sayit;

import com.google.gson.JsonParser;
import net.minecraft.commands.arguments.IntegerArgument;
import java.io.*;
import java.nio.charset.StandardCharsets;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import com.mojang.blaze3d.platform.InputConstants;

public final class SayItClient implements ClientModInitializer {
    static java.util.function.Consumer<GuideResult> guideObserver = result -> {};
    private final Microphone mic=new Microphone();
    private final java.util.EnumMap<Session.Target,Names> dictionaries=new java.util.EnumMap<>(Session.Target.class);
    private Session.Target target=Session.Target.BLOCKS;
    private String pendingScreen;
    private boolean running, hold, wantAssist, relocating, relocationMuted, prewarmRequested;
    private final HudOptions hudOptions=new HudOptions();
    private final VoiceHud voiceHud=new VoiceHud(mic,hudOptions);
    private final InfoHud infoHud=new InfoHud(hudOptions);

    private java.nio.file.Path voiceConfig() { return FabricLoader.getInstance().getConfigDir().resolve("sayit"); }

    public void onInitializeClient() {
        hudOptions.load();
        wantAssist=VoicePreference.load(voiceConfig(),SenseVoiceAssist.supported());
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
            Identifier.fromNamespaceAndPath("sayit","voice"),voiceHud::render);
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
            Identifier.fromNamespaceAndPath("sayit","info"),infoHud::render);
        var toggle=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.sayit.mic",InputConstants.KEY_V,KeyMapping.Category.MISC));
        var push=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.sayit.push",InputConstants.KEY_B,KeyMapping.Category.MISC));
        var editor=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.sayit.editor",InputConstants.KEY_U,KeyMapping.Category.MISC));
        voiceHud.toggle=toggle;
        voiceHud.editor=editor;
        ClientPlayNetworking.registerGlobalReceiver(GuideResult.TYPE,(payload,ctx)->{if(hudOptions.enabled&&hudOptions.guide)voiceHud.guide(payload.words(),payload.blocks(),payload.items());guideObserver.accept(payload);});
        ClientPlayNetworking.registerGlobalReceiver(SessionState.TYPE,(payload,ctx)->{
            String state=payload.state();
            if(state.startsWith("menu/")){
                pendingScreen=state;
                if(!running&&!relocating && (mic.mode()==Microphone.Mode.TEST || (mic.mode()==Microphone.Mode.OFF&&!mic.preparationFailed())))
                    prewarmRequested=true;
                return;
            }
            boolean wasRunning=running,wasRelocating=relocating;
            relocating=state.equals("relocating")||state.equals("recovering");
            boolean resumed=state.startsWith("resume-");
            running=state.startsWith("running-")||resumed;
            if(relocating&&!wasRelocating) relocationMuted=mic.muted()||mic.mode()!=Microphone.Mode.LIVE;
            if(running){
                if(resumed) infoHud.running=true;
                else if(!wasRunning) infoHud.begin();
            }else if(relocating) infoHud.running=false;
            else infoHud.stop();
            voiceHud.running=running;
            hold=state.startsWith("running-hold")||state.startsWith("resume-hold");
            boolean restartWelcome=state.startsWith("restart-welcome/");
            if(relocating || restartWelcome){voiceHud.clearGuide();mic.pause(true);}
            if(restartWelcome){
                // Keep the expensive prepared decoder and existing microphone worker paused.
                // A deliberate new start will activate the selected dictionary again.
                if(mic.mode()!=Microphone.Mode.LIVE && mic.mode()!=Microphone.Mode.PREPARE && !mic.preparationFailed())
                    prewarmRequested=true;
                if(mic.mode()==Microphone.Mode.LIVE)mic.mute(false);
                relocationMuted=false;
            }else if(state.equals("inactive")){
                mic.stop();voiceHud.clearGuide();prewarmRequested=false;
                if(ctx.client().gui.screen() instanceof ChallengeScreen)ctx.client().gui.setScreen(null);
            }else if(state.equals("welcome")){
                // First welcome starts loading immediately on the next world tick.
                // Returning to setup releases a live microphone and rebuilds the warm model.
                if(mic.mode()!=Microphone.Mode.PREPARE){mic.stop();prewarmRequested=true;}
            }
            pendingScreen=state.equals("welcome")||restartWelcome?state:null;
            if(state.startsWith("countdown") || running || relocating) {
                if(ctx.client().gui.screen() instanceof ChallengeScreen) ctx.client().gui.setScreen(null);
            }
            if(state.startsWith("countdown")){
                if(state.contains("/"))target=Session.Target.valueOf(state.split("/")[1]);
                mic.pause(true);
                activatePrepared();
            }
            if(running){
                target=state.contains("/")?Session.Target.valueOf(state.split("/")[1]):Session.Target.BLOCKS;
                activatePrepared();
                if(wasRelocating&&relocationMuted) mic.mute(true);
            }
        });
        // The development game can have a vanilla /test root with an OP-only
        // predicate. Use the same server-authorized request as /sayit for a
        // local world owner, including singleplayer worlds with cheats disabled.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher,context)->{
            var root=literal("test");
            var off=literal("off");
            for(String preset:TestEffects.PRESETS){
                root.then(literal(preset).executes(c->session("test-"+preset))
                    .then(argument("level",IntegerArgument.integer(TestEffects.MIN_LEVEL,TestEffects.MAX_LEVEL))
                        .executes(c->session("test-"+preset+"-"+IntegerArgument.getInteger(c,"level")))));
                off.then(literal(preset).executes(c->session("test-off-"+preset)));
            }
            dispatcher.register(root.then(off));
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher,context)->
            dispatcher.register(literal("sayit")
                .executes(c->session("menu"))
                .then(literal("session").then(argument("action",StringArgument.word())
                    .executes(c->session(StringArgument.getString(c,"action")))))
                .then(literal("mic")
                    .executes(c->help())
                    .then(literal("test").executes(c->change(Microphone.Mode.TEST)))
                    .then(literal("lab").executes(c->testLab()))
                    .then(literal("shortlab").executes(c->testShortLab()))
                    .then(literal("on").executes(c->change(Microphone.Mode.LIVE)))
                    .then(literal("off").executes(c->change(Microphone.Mode.OFF)))
                    .then(literal("model")
                        .then(literal("vosk").executes(c->selectVoice(false)))
                        .then(literal("hybrid").executes(c->selectVoice(true)))))
                .then(literal("delete").then(argument("block",StringArgument.greedyString())
                    .executes(c->erase(StringArgument.getString(c,"block")))))));
        ClientPlayConnectionEvents.DISCONNECT.register((listener,game)->{mic.stop(); dictionaries.clear(); prewarmRequested=false; pendingScreen=null; target=Session.Target.BLOCKS; voiceHud.running=false; infoHud.stop(); running=false; hold=false; relocating=false; relocationMuted=false;});
        ClientTickEvents.END_CLIENT_TICK.register(game->{
            if (game.player==null || game.level==null) {
                if (mic.mode()!=Microphone.Mode.OFF) mic.stop();
                return;
            }
            if(prewarmRequested){
                prewarmRequested=false;
                if(!running&&!relocating)prepareVoice();
            }
            if(pendingScreen!=null && (game.gui.screen()==null || game.gui.screen() instanceof ChallengeScreen
                    || (pendingScreen.startsWith("restart-welcome/") && game.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen))){
                String screenState=pendingScreen.startsWith("restart-welcome/")
                    ?"menu/WELCOME/"+pendingScreen.substring("restart-welcome/".length()):pendingScreen;
                game.gui.setScreen(new ChallengeScreen(screenState,this::session,
                        toggle.getTranslatedKeyMessage().getString(),push.getTranslatedKeyMessage().getString(),
                        mic::prepared,mic::preparationFailed,mic::preparationStatus));
                pendingScreen=null;
            }
            while(editor.consumeClick()) {
                if(running && game.gui.screen()==null)
                    game.gui.setScreen(new HudEditorScreen(null,hudOptions,infoHud,voiceHud));
            }
            voiceHud.guideEnabled=hudOptions.guide;
            infoHud.tick(game.isPaused());
            boolean personal=running && target.items() && game.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen;
            boolean pause=relocating || (!running&&mic.mode()==Microphone.Mode.LIVE) || game.isPaused() || !game.isWindowActive() || (game.gui.screen()!=null && !personal);
            boolean held=push.isDown();
            if(personal && hold && !pause){
                var key=KeyMappingHelper.getBoundKeyOf(push);
                if(key.getType()==InputConstants.Type.KEYBOARD && key.getValue()>0)
                    held=InputConstants.isKeyDown(key.getValue());
            }
            mic.pause(pause || (hold && mic.mode()==Microphone.Mode.LIVE && !held));
            while (toggle.consumeClick()) {
                if (!pause) {
                    if(mic.mode()==Microphone.Mode.PREPARE&&!running){message("먼저 /sayit 에서 게임을 시작하세요.");continue;}
                    if(mic.mode()==Microphone.Mode.LIVE) mic.mute(!mic.muted());
                    else change(mic.mode()==Microphone.Mode.OFF ? Microphone.Mode.LIVE : Microphone.Mode.OFF);
                }
            }

        });
    }

    private int session(String action) {
        if(!supported()) return 0;
        if(action.equals("confirm")&&!mic.prepared()&&!mic.preparationFailed()){
            message("음성 인식 모델 준비가 끝나면 시작할 수 있습니다.");
            return 0;
        }
        ClientPlayNetworking.send(new Request("!"+action));
        return 1;
    }
    private int help() {
        message("마이크 "+mic.label()+"  ·  /sayit mic test | lab | shortlab | on | off  ·  model vosk | hybrid");
        return 1;
    }
    private int selectVoice(boolean hybrid) {
        if (hybrid && !SenseVoiceAssist.supported()) {
            message("보조 모델은 Windows·Linux x64에서 지원합니다.");
            return 0;
        }
        wantAssist=hybrid;
        try { VoicePreference.save(voiceConfig(),hybrid); }
        catch(IOException e) { org.slf4j.LoggerFactory.getLogger("SayIt").warn("Could not save voice model preference",e); }
        message(hybrid?"보조 모델 테스트 · 첫 실행에 약 239 MB 다운로드 · 삭제 없음":"Vosk 테스트 · 삭제 없음");
        return change(Microphone.Mode.TEST);
    }
    Names names() { return names(target); }
    Names names(Session.Target target) {
        if(dictionaries.containsKey(target))return dictionaries.get(target);
        var result=new Names();
        var game=Minecraft.getInstance();
        var file=game.getVanillaPackResources().fullResources().getResource(PackType.CLIENT_RESOURCES,
                Identifier.withDefaultNamespace("lang/ko_kr.json"));
        if (file==null) { message("공식 한국어 언어 파일을 찾지 못했습니다."); return null; }
        try (Reader reader=new InputStreamReader(file.get(),StandardCharsets.UTF_8)) {
            var lang=JsonParser.parseReader(reader).getAsJsonObject();
            if(target.blocks()) for (var block:BuiltInRegistries.BLOCK) {
                var id=BuiltInRegistries.BLOCK.getKey(block);
                if (id==null || SayIt.resolve(id.toString(),false)==null) continue;
                var label=lang.get(block.getDescriptionId());
                if (label==null) label=lang.get("block.minecraft."+id.getPath());
                // Wall-mounted blocks may share an item name or have no independent translation.
                String path=id.getPath();
                if (path.contains("wall_torch")) {
                    var shared=lang.get("block.minecraft."+path.replace("wall_torch","torch"));
                    if(shared!=null) label=shared;
                }
                result.add(id.toString(),label==null?"":label.getAsString());
            }
            if(target.items()) for(var item:BuiltInRegistries.ITEM){
                var id=BuiltInRegistries.ITEM.getKey(item);
                if(id==null || !id.getNamespace().equals("minecraft") || item==net.minecraft.world.item.Items.AIR) continue;
                var label=lang.get(item.getDescriptionId());
                if(label==null) label=lang.get("item.minecraft."+id.getPath());
                if(label==null) label=lang.get("block.minecraft."+id.getPath());
                if(label!=null) result.add(Names.ITEM+id,label.getAsString());
            }
            dictionaries.put(target,result);
            return result;
        } catch (IOException | RuntimeException e) { message("블록 사전 로드 실패 "+e.getMessage()); return null; }
    }
    private int testShortLab() {
        Names dict=names();
        if(dict==null)return 0;
        message("단음절 테스트 · 삭제 없음 · 기존 인식 / 단음절 후보 (처리시간)");
        mic.startShortLab(voiceConfig(),dict,Minecraft.getInstance()::execute);
        return 1;
    }
    private int testLab() {
        if(!SenseVoiceAssist.supported()){message("음성 Lab은 Windows·Linux x64에서 지원합니다.");return 0;}
        Names dict=names();
        if(dict==null)return 0;
        message("Lab 테스트 · 삭제 없음 · 단음절 보조 인식 후보");
        mic.start(Microphone.Mode.TEST,voiceConfig(),dict,true,true,Minecraft.getInstance()::execute,matches->{});
        return 1;
    }
    private void submitVoice(java.util.List<Names.Match> matches){
        if(running && !relocating && ClientPlayNetworking.canSend(VoiceRequest.TYPE))
            for(var request:VoiceRequest.batches(matches))ClientPlayNetworking.send(request);
    }
    private void prepareVoice(){
        if(mic.mode()==Microphone.Mode.PREPARE || mic.mode()==Microphone.Mode.LIVE)return;
        Names grammar=names(Session.Target.BOTH);
        if(grammar==null){mic.dictionaryFailure();return;}
        mic.onRestart(()->{if(running&&!relocating&&ClientPlayNetworking.canSend(Request.TYPE))
            ClientPlayNetworking.send(new Request("!restart-prompt"));});
        mic.prepareLive(voiceConfig(),grammar,wantAssist,Minecraft.getInstance()::execute,this::submitVoice);
    }
    private void activatePrepared(){
        if(!ClientPlayNetworking.canSend(VoiceRequest.TYPE)||mic.preparationFailed())return;
        if(mic.mode()!=Microphone.Mode.PREPARE&&mic.mode()!=Microphone.Mode.LIVE)prepareVoice();
        Names dict=names();
        if(dict!=null)mic.activateLive(dict);
    }
    private int change(Microphone.Mode mode) {
        if (mode==Microphone.Mode.OFF) {
            if(mic.mode()==Microphone.Mode.LIVE) mic.mute(true); else mic.stop();
            return 1;
        }
        if (mode==Microphone.Mode.LIVE) {
            if (!running) {message("먼저 /sayit 에서 게임을 시작하세요.");return 0;}
            if (!ClientPlayNetworking.canSend(VoiceRequest.TYPE)) {message("서버의 Say It! 모드를 업데이트하세요.");return 0;}
        }
        if(mode==Microphone.Mode.LIVE && (mic.mode()==Microphone.Mode.LIVE||mic.mode()==Microphone.Mode.PREPARE)){
            activatePrepared();mic.mute(false);return 1;
        }
        if(mode==Microphone.Mode.LIVE) {
            // Explicit retry after a missing model/device error.
            mic.stop();prepareVoice();activatePrepared();return 1;
        }
        Names dict=names();
        if (dict==null) return 0;
        mic.start(mode,voiceConfig(),dict,wantAssist,
                Minecraft.getInstance()::execute,this::submitVoice);
        return 1;
    }
    private boolean supported() {
        if (ClientPlayNetworking.canSend(Request.TYPE)) return true;
        message("이 서버에는 Say It! 모드가 필요합니다.");
        return false;
    }
    private int erase(String input) {
        if(!running){message("먼저 /sayit 에서 게임을 시작하세요.");return 0;}
        Names dict=names();
        if (dict==null) return 0;
        if(!target.blocks()){message("아이템 모드에서는 음성을 사용하세요.");return 0;}
        String id=dict.text(input);
        if (id.isEmpty()) { message("지원하는 블록 이름을 정확히 입력해 주세요."); return 0; }
        send(id);
        return 1;
    }
    private void send(String id) {
        if (supported()) ClientPlayNetworking.send(new Request(id));
    }
    private void message(String msg) {
        var player=Minecraft.getInstance().player;
        if (player!=null) player.sendOverlayMessage(Component.literal(msg));
    }
}
