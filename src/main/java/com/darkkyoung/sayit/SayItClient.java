package com.darkkyoung.sayit;

import com.google.gson.JsonParser;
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
    private final Microphone mic=new Microphone();
    private Names names;
    private int ticks;

    public void onInitializeClient() {
        var toggle=KeyMappingHelper.registerKeyMapping(new KeyMapping("key.sayit.mic",InputConstants.KEY_V,KeyMapping.Category.MISC));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher,context)->
            dispatcher.register(literal("sayit")
                .executes(c->help())
                .then(literal("mic")
                    .executes(c->help())
                    .then(literal("test").executes(c->change(Microphone.Mode.TEST)))
                    .then(literal("on").executes(c->change(Microphone.Mode.LIVE)))
                    .then(literal("off").executes(c->change(Microphone.Mode.OFF))))
                .then(literal("delete").then(argument("block",StringArgument.greedyString())
                    .executes(c->erase(StringArgument.getString(c,"block")))))));
        ClientPlayConnectionEvents.DISCONNECT.register((listener,game)->{mic.stop(); names=null;});
        ClientTickEvents.END_CLIENT_TICK.register(game->{
            if (game.player==null || game.level==null) {
                if (mic.mode()!=Microphone.Mode.OFF) mic.stop();
                return;
            }
            boolean pause=game.isPaused() || !game.isWindowActive() || game.gui.screen()!=null;
            mic.pause(pause);
            while (toggle.consumeClick()) {
                if (!pause) change(mic.mode()==Microphone.Mode.OFF ? Microphone.Mode.LIVE : Microphone.Mode.OFF);
            }
            if (mic.mode()!=Microphone.Mode.OFF && ++ticks%30==0)
                game.player.sendOverlayMessage(Component.literal("§bSay It! §f 마이크 "+mic.label()+"  §7[V] 끄기"));
        });
    }

    private int help() {
        message("마이크 "+mic.label()+"  ·  /sayit mic test | on | off  ·  /sayit delete 철 광석");
        message("V를 누르면 음성 삭제가 켜지거나 꺼집니다. 반경 약 24칸의 블록을 영구 삭제합니다.");
        return 1;
    }
    private Names names() {
        if (names!=null) return names;
        var result=new Names();
        var game=Minecraft.getInstance();
        var file=game.getVanillaPackResources().fullResources().getResource(PackType.CLIENT_RESOURCES,
                Identifier.withDefaultNamespace("lang/ko_kr.json"));
        if (file==null) { message("공식 한국어 언어 파일을 찾지 못했습니다."); return null; }
        try (Reader reader=new InputStreamReader(file.get(),StandardCharsets.UTF_8)) {
            var lang=JsonParser.parseReader(reader).getAsJsonObject();
            for (var block:BuiltInRegistries.BLOCK) {
                var id=BuiltInRegistries.BLOCK.getKey(block);
                if (id==null || SayIt.resolve(id.toString())==null) continue;
                var label=lang.get(block.getDescriptionId());
                if (label==null) label=lang.get("block.minecraft."+id.getPath());
                result.add(id.toString(),label==null?"":label.getAsString());
            }
            names=result;
            return names;
        } catch (IOException | RuntimeException e) { message("블록 사전 로드 실패 "+e.getMessage()); return null; }
    }
    private int change(Microphone.Mode mode) {
        if (mode==Microphone.Mode.OFF) { mic.stop(); message("마이크 꺼짐"); return 1; }
        if (mode==Microphone.Mode.LIVE && !supported()) return 0;
        Names dict=names();
        if (dict==null) return 0;
        mic.start(mode,FabricLoader.getInstance().getConfigDir().resolve("sayit"),dict,
                Minecraft.getInstance()::execute,this::message,this::send);
        message("한국어 모델을 여는 중입니다. 첫 실행은 압축을 풉니다.");
        return 1;
    }
    private boolean supported() {
        if (ClientPlayNetworking.canSend(Request.TYPE)) return true;
        message("이 서버에는 Say It! 모드가 필요합니다.");
        return false;
    }
    private int erase(String input) {
        Names dict=names();
        if (dict==null) return 0;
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
        if (player!=null) player.sendSystemMessage(Component.literal("§bSay It! §f"+msg));
    }
}
