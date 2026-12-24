package com.darkkyoung.filamenthub;
import java.nio.file.Files;
import java.nio.file.Path;
import com.darkkyoung.filamenthub.mixin.StorageAccess;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.world.level.storage.LevelStorageSource;

public final class HubClient implements ClientModInitializer {
    static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger("FILAMENT");
    private static Path storagePath;
    private static boolean restored;
    @Override public void onInitializeClient(){
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            if(mc.gui.screen() instanceof TitleScreen && isIdle(mc)){
                ModeGate.clear();
                HubKeys.drain();
                if(!restored){restored=true;HotReload.restore();}
                mc.gui.setScreen(new HubScreen());
            }
        });
    }
    static boolean isIdle(Minecraft mc){
        return mc.level==null && mc.player==null && mc.getSingleplayerServer()==null;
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
            Path folder=path(mode);
            Files.createDirectories(folder);
            // No regular saves directory is read, moved or scanned.
            var storage=LevelStorageSource.createDefault(folder);
            ((StorageAccess)mc).filament$storage(storage);
            storagePath=folder;
            HubKeys.drain();
            ModeGate.select(mode);
            mc.gui.setScreen(new SelectWorldScreen(screen));
            LOG.info("FILAMENT selected {}: {}",mode.id,folder);
        }catch(Exception ex){
            ModeGate.clear();
            LOG.error("FILAMENT mode selection failed",ex);
            screen.error("전용 월드 폴더를 열 수 없습니다.");
        }
    }
}
