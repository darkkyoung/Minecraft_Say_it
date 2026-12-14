package com.darkkyoung.sayit;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

public class EraseGameTest {
    @GameTest(maxTicks=400,dimension="minecraft:overworld")
    public void actualLevel(GameTestHelper h) {
        var w=h.getLevel();
        var center=h.absolutePos(new BlockPos(7,60,7));
        var first=new BlockPos(center.getX()-24,w.getMinY(),center.getZ()-24);
        var last=new BlockPos(center.getX()+23,w.getMaxY(),center.getZ()+23);
        var outside=center.offset(24,0,0);
        var before=center.offset(-25,0,0);
        for (var at:new BlockPos[]{first,last,outside,before,center}) {
            w.getChunkAt(at);
            w.setBlock(at,Blocks.DIAMOND_BLOCK.defaultBlockState(),2);
        }
        w.setBlock(center.above(),Blocks.COBBLESTONE.defaultBlockState(),2);
        h.assertTrue(SayIt.resolve("minecraft:stone")==Blocks.STONE,"valid registry id");
        h.assertTrue(SayIt.resolve("minecraft:chest")==null && SayIt.resolve("minecraft:air")==null
                && SayIt.resolve("minecraft:missing_block")==null,"protected and invalid ids");
        var scan=new Sweep(w,center,Blocks.DIAMOND_BLOCK,null);
        h.assertTrue(!scan.step(System.nanoTime()-1) && scan.removed==0,"expired budget yields");
        h.succeedWhen(()->{
            h.assertTrue(scan.step(System.nanoTime()+4_000_000L),"wait for deletion");
            h.assertTrue(scan.removed==3 && w.getBlockState(first).isAir() && w.getBlockState(last).isAir()
                    && w.getBlockState(center).isAir(),"both inclusive edges and center");
            h.assertTrue(w.getBlockState(outside).getBlock()==Blocks.DIAMOND_BLOCK
                    && w.getBlockState(before).getBlock()==Blocks.DIAMOND_BLOCK
                    && w.getBlockState(center.above()).getBlock()==Blocks.COBBLESTONE,"non-targets unchanged");
        });
    }

    @GameTest(maxTicks=400,dimension="minecraft:overworld")
    public void drain(GameTestHelper h){
        var w=h.getLevel();
        var at=h.absolutePos(new BlockPos(6,55,6));
        var wet=net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
        w.setBlock(at,Blocks.OAK_FENCE.defaultBlockState().setValue(wet,true),2);
        w.setBlock(at.east().below(),Blocks.STONE.defaultBlockState(),2);
        w.setBlock(at.east(),Blocks.SEAGRASS.defaultBlockState(),2);
        w.setBlock(at.west(),Blocks.WATER.defaultBlockState(),2);
        var scan=new Sweep(w,at,Blocks.WATER,null,16,false,true);
        h.succeedWhen(()->{
            h.assertTrue(scan.step(System.nanoTime()+4_000_000L),"wait for drain");
            h.assertTrue(w.getBlockState(at).is(Blocks.OAK_FENCE) && !w.getBlockState(at).getValue(wet),"dry intact fence");
            h.assertTrue(w.getBlockState(at.east()).isAir() && w.getBlockState(at.west()).isAir(),"water and seagrass");
            h.assertTrue(scan.removedKinds.contains(Blocks.WATER) && !DropScope.active(),"scope restored");
        });
    }

    @GameTest(maxTicks=200,dimension="minecraft:overworld")
    public void cascade(GameTestHelper h){
        var w=h.getLevel();
        var at=h.absolutePos(new BlockPos(7,45,7));
        var area=new net.minecraft.world.phys.AABB(at.above()).inflate(2);
        java.util.function.IntSupplier count=()->w.getEntities((net.minecraft.world.entity.Entity)null,area,
                e->e instanceof net.minecraft.world.entity.item.ItemEntity item && item.getItem().getItem()==net.minecraft.world.item.Items.TORCH).size();
        for(boolean silent:new boolean[]{true,false}){
            w.setBlock(at,Blocks.STONE.defaultBlockState(),2);
            w.setBlock(at.above(),Blocks.TORCH.defaultBlockState(),2);
            DropScope.replace(w,at,Blocks.AIR.defaultBlockState(),silent);
            h.assertTrue(w.getBlockState(at.above()).isAir() && !DropScope.active(),"support removed, scope restored");
            h.assertTrue(silent?count.getAsInt()==0:count.getAsInt()>0,"check cascading torch drops");
        }
        h.succeed();
    }

    @GameTest(maxTicks=1000,dimension="minecraft:overworld")
    public void denseCube(GameTestHelper h) {
        var w=h.getLevel();
        var center=h.absolutePos(new BlockPos(96,80,96));
        var min=center.offset(-24,-24,-24);
        var max=center.offset(23,23,23);
        for (int x=min.getX()>>4;x<=max.getX()>>4;x++)
            for (int z=min.getZ()>>4;z<=max.getZ()>>4;z++)
                w.setChunkForced(x,z,true);
        for (var at:BlockPos.betweenClosed(min,max))
            w.setBlock(at.immutable(),Blocks.DIAMOND_BLOCK.defaultBlockState(),2);
        var scan=new Sweep(w,center,Blocks.DIAMOND_BLOCK,null);
        int[] count={0};
        h.succeedWhen(()->{
            int before=scan.removed;
            count[0]++;
            boolean done=scan.step(System.nanoTime()+4_000_000L);
            if (scan.removed-before>1024) throw new AssertionError("write budget exceeded");
            h.assertTrue(done,"still working");
            h.assertTrue(scan.removed==110592 && scan.skipped==0,"entire dense cube removed");
            for (var at:BlockPos.betweenClosed(min,max))
                if (!w.getBlockState(at).isAir()) throw new AssertionError("missed position");
            System.out.println("SayIt dense cube: removed="+scan.removed+" slices="+count[0]);
        });
    }
}
