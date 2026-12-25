package com.darkkyoung.filamenthub;

import java.nio.file.Files;
import java.nio.file.Path;
import com.darkkyoung.filamenthub.mixin.StorageAccess;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelStorageSource;

public final class HubClient implements ClientModInitializer {
    static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger("FILAMENT");
    static final String MENU_LABEL="FILAMENT 2.0 · 모드 선택";
    private static Path storagePath;
    private static LevelStorageSource vanillaStorage;
    private static TitleScreen lastTitle;
    @Override public void onInitializeClient(){
        ScreenEvents.AFTER_INIT.register((mc,screen,width,height)->{
            if(!(screen instanceof TitleScreen title))return;
            // The original title widgets, panorama, clicks and captions stay
            // untouched. Use the free space below the vanilla menu.
            int w=Math.min(200,width-12),x=(width-w)/2,y=height-36;
            var buttons=Screens.getWidgets(screen);
            boolean overlap=false;
            for(AbstractWidget button:buttons)
                if(x<button.getX()+button.getWidth()&&x+w>button.getX()&&y<button.getY()+button.getHeight()&&y+20>button.getY())overlap=true;
            if(overlap){w=Math.min(112,width/3);x=6;y=6;}
            buttons.add(Button.builder(Component.literal(MENU_LABEL),b->{
                if(!isIdle(mc))return;
                resetVanilla(mc);
                mc.gui.setScreen(new HubScreen(title));
            }).bounds(x,y,w,20).build());
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            if(mc.gui.screen() instanceof TitleScreen title && isIdle(mc)){
                if(lastTitle!=title){
                    lastTitle=title;
                    resetVanilla(mc);
                    HubUpdates.checkAsync();
                }
            }else lastTitle=null;
        });
    }
    static boolean isIdle(Minecraft mc){
        return mc.level==null && mc.player==null && mc.getSingleplayerServer()==null;
    }
    static void resetVanilla(Minecraft mc){
        if(!isIdle(mc))return;
        var access=(StorageAccess)mc;
        if(vanillaStorage==null)vanillaStorage=access.filament$storage();
        if(storagePath!=null)access.filament$storage(vanillaStorage);
        storagePath=null;
        ModeGate.clear();HubKeys.drain();
    }
    static String checkPack(){
        for(var mode:ModeGate.Mode.values()){
            var mod=FabricLoader.getInstance().getModContainer(mode.id);
            if(mod.isEmpty())return mode.title+" 테스트 JAR 없음";
            if(!mod.orElseThrow().getMetadata().getVersion().getFriendlyString().contains("-hub.1"))
                return mode.title+" 일반 JAR 대신 통합 테스트 JAR 필요";
        }
        return "";
    }
    static String displayVersion(ModeGate.Mode mode){
        if(HotReload.active!=null)return HotReload.active.versions().get(mode.id);
        return FabricLoader.getInstance().getModContainer(mode.id)
            .map(m->m.getMetadata().getVersion().getFriendlyString().replaceFirst("-hub\\.1(?=\\+|$)",""))
            .orElse("미설치");
    }
    static Path path(ModeGate.Mode mode){
        return FabricLoader.getInstance().getGameDir().resolve("filament-worlds").resolve(mode.id).resolve("saves").toAbsolutePath().normalize();
    }
    static Path selectedStorage(){return storagePath;}
    static void select(Minecraft mc,HubScreen screen,ModeGate.Mode mode){
        if(HubUpdates.status().state()==HubUpdates.State.APPLYING)return;
        if(!isIdle(mc)){screen.error("기존 월드 종료를 기다려 주세요.");return;}
        String missing=checkPack();
        if(!missing.isEmpty()){screen.error(missing);return;}
        try{
            var access=(StorageAccess)mc;
            if(vanillaStorage==null)vanillaStorage=access.filament$storage();
            Path folder=path(mode);
            Files.createDirectories(folder);
            access.filament$storage(LevelStorageSource.createDefault(folder));
            storagePath=folder;
            HubKeys.drain();
            ModeGate.select(mode);
            mc.gui.setScreen(new SelectWorldScreen(screen));
            LOG.info("FILAMENT selected {}: {}",mode.id,folder);
        }catch(Exception ex){
            resetVanilla(mc);
            LOG.error("FILAMENT mode selection failed",ex);
            screen.error("전용 월드 폴더를 열 수 없습니다.");
        }
    }
}
