package com.darkkyoung.sayit;

import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

public class SayItClientTest implements FabricClientGameTest {
    public void runTest(ClientGameTestContext context) {
        try (var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var at=new AtomicReference<BlockPos>();
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                var pos=player.blockPosition().offset(3,4,1);
                at.set(pos);
                player.level().setBlock(pos,Blocks.IRON_ORE.defaultBlockState(),3);
                player.level().setBlock(pos.above(),Blocks.DEEPSLATE_IRON_ORE.defaultBlockState(),3);
            });
            context.waitFor(mc->mc.level.getBlockState(at.get()).getBlock()==Blocks.IRON_ORE);
            context.runOnClient(mc->mc.player.connection.sendCommand("sayit delete 철 광석"));
            context.runOnClient(mc->mc.player.connection.sendCommand("sayit session setup"));
            context.runOnClient(mc->mc.player.connection.sendCommand("sayit session 32"));
            context.runOnClient(mc->mc.player.connection.sendCommand("sayit session confirm"));
            context.waitTicks(70);
            context.runOnClient(mc->{
                if(mc.level.getBlockState(at.get()).getBlock()!=Blocks.IRON_ORE)
                    throw new AssertionError("deleted before explicit start");
                mc.player.connection.sendCommand("sayit delete 철 광석");
            });
            context.waitFor(mc->mc.level.getBlockState(at.get()).isAir());
            context.runOnClient(mc->{
                if (mc.level.getBlockState(at.get().above()).getBlock()!=Blocks.DEEPSLATE_IRON_ORE)
                    throw new AssertionError("compound ore was deleted");
            });
            System.out.println("SayIt Korean client roundtrip passed");
        }
    }
}
