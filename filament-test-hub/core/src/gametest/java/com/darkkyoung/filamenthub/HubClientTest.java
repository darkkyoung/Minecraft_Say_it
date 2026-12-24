package com.darkkyoung.filamenthub;

import java.util.HashSet;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;

/** One JVM: title -> world -> disconnect -> next world. No hardware microphone required. */
public final class HubClientTest implements FabricClientGameTest {
    private static void check(boolean pass,String failure){if(!pass)throw new AssertionError(failure);}
    @Override public void runTest(ClientGameTestContext c){
        var folders=new HashSet<Path>();
        for(var mode:new ModeGate.Mode[]{ModeGate.Mode.BOUNTY,ModeGate.Mode.BED,ModeGate.Mode.SAY,ModeGate.Mode.BOUNTY}){
            c.waitFor(HubClient::isIdle,400);
            c.runOnClient(mc->mc.gui.setScreen(new TitleScreen()));
            c.waitForScreen(HubScreen.class);
            check(ModeGate.selected()==null,"Hub did not clear previous active mode");
            c.takeScreenshot("filament-hub-"+mode.id);
            c.clickScreenButton(mode.title+"  ·  "+mode.korean);
            c.waitForScreen(SelectWorldScreen.class);
            check(ModeGate.selected()==mode,"Wrong selected mode");
            check(HubClient.selectedStorage().equals(HubClient.path(mode)),"Wrong storage folder");
            folders.add(HubClient.selectedStorage());
            for(var other:ModeGate.Mode.values())check(ModeGate.active(other.id)==(other==mode),"Multiple active adapters");
            try(var world=c.worldBuilder().create()){
                world.getConnection().waitForChunksRender();
                String screen=switch(mode){case BOUNTY->"LobbyScreen";case BED->"BedDefenseScreen";case SAY->"ChallengeScreen";};
                c.waitFor(mc->mc.gui.screen()!=null&&mc.gui.screen().getClass().getSimpleName().equals(screen),400);
                c.takeScreenshot("filament-play-"+mode.id);
                world.getServer().runOnServer(server->{
                    var root=server.getCommands().getDispatcher().getRoot();
                    check((root.getChild("bountyhunter")!=null)==(mode==ModeGate.Mode.BOUNTY),"Bounty command leaked");
                    check((root.getChild("beddefense")!=null)==(mode==ModeGate.Mode.BED),"Bed command leaked");
                });
                c.waitTicks(10);
                c.runOnClient(mc->check(mc.gui.screen()!=null && mc.gui.screen().getClass().getSimpleName().equals(screen),"Inactive popup stole focus"));
            }
        }
        check(folders.size()==3,"Mode save roots are not isolated");
        System.out.println("FILAMENT switch BOUNTY -> BED -> SAY -> BOUNTY passed");
    }
}
