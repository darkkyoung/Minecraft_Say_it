package com.darkkyoung.filamenthub;

import java.util.HashSet;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;

/** One JVM: title -> world -> disconnect -> next world. No hardware microphone required. */
public final class HubClientTest implements FabricClientGameTest {
    private static void check(boolean pass,String failure){if(!pass)throw new AssertionError(failure);}
    private static boolean available(net.minecraft.client.multiplayer.ClientPacketListener connection,String command){
        var result=connection.commandSuggestions().parse(command,connection.getSuggestionsProvider()).parseResults();
        return !result.getReader().canRead() && result.getContext().getCommand()!=null;
    }
    @Override public void runTest(ClientGameTestContext c){
        var folders=new HashSet<Path>();
        int visit=0;
        for(var mode:new ModeGate.Mode[]{ModeGate.Mode.BOUNTY,ModeGate.Mode.BED,ModeGate.Mode.SAY,ModeGate.Mode.BOUNTY}){
            c.waitFor(HubClient::isIdle,400);
            c.runOnClient(mc->mc.gui.setScreen(new TitleScreen()));
            c.waitForScreen(HubScreen.class);
            check(ModeGate.selected()==null,"Hub did not clear previous active mode");
            visit++;
            c.takeScreenshot("filament-hub-"+visit+"-"+mode.id);
            c.clickScreenButton(mode.title+"  ·  "+mode.korean);
            // An empty vanilla save root jumps straight to the creation screen.
            c.waitFor(mc->mc.gui.screen() instanceof SelectWorldScreen || mc.gui.screen() instanceof CreateWorldScreen,400);
            c.runOnClient(mc->System.out.println("FILAMENT world navigation "+mc.gui.screen().getClass().getName()));
            c.takeScreenshot("filament-world-"+visit+"-"+mode.id);
            check(ModeGate.selected()==mode,"Wrong selected mode");
            check(HubClient.selectedStorage().equals(HubClient.path(mode)),"Wrong storage folder");
            folders.add(HubClient.selectedStorage());
            for(var other:ModeGate.Mode.values())check(ModeGate.active(other.id)==(other==mode),"Multiple active adapters");
            try(var world=c.worldBuilder().create()){
                world.getConnection().waitForChunksRender();
                String screen=switch(mode){case BOUNTY->"LobbyScreen";case BED->"BedDefenseScreen";case SAY->"ChallengeScreen";};
                c.waitFor(mc->mc.gui.screen()!=null&&mc.gui.screen().getClass().getSimpleName().equals(screen),400);
                c.takeScreenshot("filament-play-"+visit+"-"+mode.id);
                world.getServer().runOnServer(server->System.out.println("FILAMENT actual test world "+server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)));
                c.runOnClient(mc->{
                    check(available(mc.player.connection,"bountyhunter")== (mode==ModeGate.Mode.BOUNTY),"Bounty command leaked or missing");
                    check(available(mc.player.connection,"beddefense")== (mode==ModeGate.Mode.BED),"Bed command leaked or missing");
                });
                c.waitTicks(10);
                c.runOnClient(mc->check(mc.gui.screen()!=null && mc.gui.screen().getClass().getSimpleName().equals(screen),"Inactive popup stole focus"));
            }
        }
        check(folders.size()==3,"Mode save roots are not isolated");
        System.out.println("FILAMENT switch BOUNTY -> BED -> SAY -> BOUNTY passed");
    }
}
