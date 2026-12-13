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
    public void runTest(ClientGameTestContext context) {
        try (var world=context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.runOnClient(mc->{
                var names=new SayItClient().names();
                if(names==null) throw new AssertionError("Official Korean dictionary unavailable");
                var torch=names.voice(RulesForClient.result("횃불"));
                if(torch.isEmpty() || !torch.getFirst().ids().containsAll(List.of("minecraft:torch","minecraft:wall_torch")))
                    throw new AssertionError("Official torch mapping failed: "+torch);
                var grass=names.voice(RulesForClient.result("잔디"));
                if(grass.isEmpty() || !grass.getFirst().ids().containsAll(List.of("minecraft:grass_block","minecraft:tall_grass")))
                    throw new AssertionError("Official grass mapping failed: "+grass);
                var chest=names.voice(RulesForClient.result("상자"));
                if(chest.isEmpty() || !chest.getFirst().ids().contains("minecraft:chest"))
                    throw new AssertionError("Official chest mapping failed: "+chest);
            });
            var at=new AtomicReference<BlockPos>();
            var chat=new java.util.concurrent.CopyOnWriteArrayList<String>();
            ClientReceiveMessageEvents.GAME.register((message,overlay)->{
                if (!overlay && message.getString().contains(" 삭제됨")) chat.add(message.getString());
            });
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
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
                player.level().setBlock(new BlockPos(pos.getX(),player.level().getMaxY(),pos.getZ()),Blocks.IRON_ORE.defaultBlockState(),3);
                player.level().setBlock(player.blockPosition().offset(20,4,1),Blocks.IRON_ORE.defaultBlockState(),3);
            });
            context.waitFor(mc->mc.level.getBlockState(at.get()).getBlock()==Blocks.IRON_ORE);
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
            });
            context.waitTicks(70);
            world.getServer().runOnServer(server->{
                var player=server.getPlayerList().getPlayers().getFirst();
                if(player.gameMode.getGameModeForPlayer()!=GameType.ADVENTURE || !player.getInventory().isEmpty()
                    || !player.getItemBySlot(EquipmentSlot.HEAD).isEmpty() || !player.getItemBySlot(EquipmentSlot.OFFHAND).isEmpty())
                    throw new AssertionError("challenge start must clear inventory and set adventure mode");
            });
            context.runOnClient(mc->{
                if(mc.level.getBlockState(at.get()).getBlock()!=Blocks.IRON_ORE)
                    throw new AssertionError("deleted before explicit start");
                mc.player.connection.sendCommand("sayit delete 철 광석");
            });
            context.waitFor(mc->mc.level.getBlockState(at.get()).isAir());
            context.waitFor(mc->mc.level.getBlockState(new BlockPos(at.get().getX(),mc.level.getMaxY(),at.get().getZ())).isAir());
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
                if (!chat.equals(List.of("Say It! 철 삭제됨")))
                    throw new AssertionError("Unexpected chat: "+chat);
            });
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
