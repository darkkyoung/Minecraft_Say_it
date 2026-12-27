package com.darkkyoung.sayit;

import java.util.List;
import java.util.Properties;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

/** Actual client packets over a dedicated-server connection, not the integrated server. */
public final class DedicatedClientTest implements FabricClientGameTest {
    private static ServerPlayer player(MinecraftServer server){
        return server.getPlayerList().getPlayers().getFirst();
    }
    private static void actions(ClientGameTestContext context,String... keys){
        context.runOnClient(mc->{for(String key:keys)ClientPlayNetworking.send(new Request("!"+key));});
    }
    private static void iron(ClientGameTestContext context){
        context.runOnClient(mc->ClientPlayNetworking.send(new VoiceRequest(List.of(
            new Names.Match("철",List.of(Names.ITEM+"minecraft:iron_ingot"))))));
    }
    @Override public void runTest(ClientGameTestContext context){
        var properties=new Properties();
        // Only the disposable localhost server in this test uses offline mode.
        properties.setProperty("online-mode","false");
        properties.setProperty("spawn-protection","0");
        properties.setProperty("op-permission-level","2");
        try(var server=context.worldBuilder().createServer(properties)){
            String name;
            try(var connection=server.connect()){
                connection.waitForChunksDownload();
                name=server.computeOnServer(s->player(s).getName().getString());
                server.runOnServer(s->{
                    if(SayIt.allowed(player(s)))throw new AssertionError("New non-admin unexpectedly authorized");
                    player(s).getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,9));
                });
                actions(context,"setup","items","clear-off","time-off","confirm");
                iron(context);connection.waitForServerboundPackets();
                server.runOnServer(s->{
                    if(player(s).getInventory().getItem(0).getCount()!=9)
                        throw new AssertionError("Non-admin deleted inventory");
                });
                server.runCommand("op "+name);
                server.waitFor(s->SayIt.allowed(player(s)));
                actions(context,"menu","setup","items","clear-off","time-off","confirm");
                server.waitFor(s->player(s).gameMode.getGameModeForPlayer()==GameType.ADVENTURE);
                server.waitFor(s->player(s).gameMode.getGameModeForPlayer()==GameType.SURVIVAL);
                iron(context);
                server.waitFor(s->player(s).getInventory().getItem(0).isEmpty());
                server.runCommand("deop "+name);
                server.waitFor(s->!SayIt.allowed(player(s)));
                context.waitTicks(10);
                server.runOnServer(s->player(s).getInventory().setItem(0,new ItemStack(Items.IRON_INGOT,5)));
                iron(context);connection.waitForServerboundPackets();
                server.runOnServer(s->{
                    if(player(s).getInventory().getItem(0).getCount()!=5)
                        throw new AssertionError("Deopped client deleted inventory");
                });
                server.runCommand("op "+name);
                server.waitFor(s->SayIt.allowed(player(s)));
                iron(context);connection.waitForServerboundPackets();
                server.runOnServer(s->{
                    if(player(s).getInventory().getItem(0).getCount()!=5)
                        throw new AssertionError("Old running session revived after re-op");
                    player(s).setGameMode(GameType.CREATIVE);
                });
                actions(context,"setup","items","clear-off","time-off","confirm");
                server.waitFor(s->player(s).gameMode.getGameModeForPlayer()==GameType.ADVENTURE);
                // Disconnect mid-countdown: the reconnect must not reuse that challenge.
            }
            server.waitFor(s->s.getPlayerList().getPlayers().isEmpty());
            try(var connection=server.connect()){
                connection.waitForChunksDownload();
                context.waitForScreen(ChallengeScreen.class);
                iron(context);connection.waitForServerboundPackets();
                server.runOnServer(s->{
                    if(player(s).gameMode.getGameModeForPlayer()==GameType.ADVENTURE)
                        throw new AssertionError("Countdown mode leaked across disconnect");
                    if(player(s).getInventory().getItem(0).getCount()!=5)
                        throw new AssertionError("Reconnected player inherited an active session");
                });
            }
        }
        System.out.println("SayIt dedicated server permission, revocation and reconnect passed");
    }
}
