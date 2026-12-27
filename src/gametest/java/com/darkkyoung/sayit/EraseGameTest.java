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
        var first=new BlockPos(center.getX()-24,center.getY()-24,center.getZ()-24);
        var last=new BlockPos(center.getX()+23,center.getY()+23,center.getZ()+23);
        var outside=center.offset(24,0,0);
        var before=center.offset(-25,0,0);
        var high=center.offset(0,24,0);
        var low=center.offset(0,-25,0);
        for (var at:new BlockPos[]{first,last,outside,before,center,high,low}) {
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
                    && w.getBlockState(high).is(Blocks.DIAMOND_BLOCK) && w.getBlockState(low).is(Blocks.DIAMOND_BLOCK)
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

    /** Two server-side players in a real server world. No physical clients required. */
    @GameTest(maxTicks=400,dimension="minecraft:overworld")
    public void playerIsolation(GameTestHelper h){
        var first=h.makeMockServerPlayerInLevel();
        var second=h.makeMockServerPlayerInLevel();
        var iron=net.minecraft.world.item.Items.IRON_INGOT;
        var diamond=net.minecraft.world.item.Items.DIAMOND;
        h.assertTrue(!first.getUUID().equals(second.getUUID()),"distinct player identities");
        first.getInventory().setItem(0,new net.minecraft.world.item.ItemStack(iron,16));
        first.getInventory().setItem(1,new net.minecraft.world.item.ItemStack(diamond,4));
        second.getInventory().setItem(0,new net.minecraft.world.item.ItemStack(iron,32));
        var removed=SayIt.eraseItems(first,java.util.Set.of(iron));
        h.assertTrue(removed.equals(java.util.Set.of(iron)) && first.getInventory().getItem(0).isEmpty()
                && first.getInventory().getItem(1).getCount()==4 && second.getInventory().getItem(0).getCount()==32,
                "only requesting player's matching items removed");
        h.assertTrue(SayIt.eraseItems(second,java.util.Set.of(diamond)).isEmpty()
                && second.getInventory().getItem(0).getCount()==32,"nonmatching items unchanged");
        var a=new Session();var b=new Session();
        a.stage=Session.Stage.SETUP;a.change("64");a.change("drops-on");a.confirm();
        b.stage=Session.Stage.SETUP;b.change("items");
        for(int i=0;i<60;i++)a.tick();
        h.assertTrue(a.running()&&!b.running()&&b.size==16&&!b.drops&&b.target==Session.Target.ITEMS,
                "challenge state is independent");
        a.beginRestart();a.finishRestart();
        h.assertTrue(b.stage==Session.Stage.SETUP && b.target==Session.Target.ITEMS,"restart is player-local");
        // Virtual clients are distinct, but this is not a two-socket network test.
        first.discard();second.discard();
        System.out.println("SayIt two server-player inventory/session isolation passed");
        // Independently located sweeps in the same real level. Both jobs share the
        // same 4ms slice and alternate first choice, as the production scheduler does.
        var level=h.getLevel();
        var left=h.absolutePos(new BlockPos(7,64,7));
        var right=left.offset(32,0,0);
        for(var center:java.util.List.of(left,right)){
            var min=center.offset(-8,-8,-8);var max=center.offset(7,7,7);
            for(int x=min.getX()>>4;x<=max.getX()>>4;x++)
                for(int z=min.getZ()>>4;z<=max.getZ()>>4;z++)level.setChunkForced(x,z,true);
            for(var pos:BlockPos.betweenClosed(min,max))
                level.setBlock(pos.immutable(),Blocks.GOLD_BLOCK.defaultBlockState(),2);
        }
        level.setBlock(left.offset(8,0,0),Blocks.GOLD_BLOCK.defaultBlockState(),2);
        level.setBlock(right.offset(-9,0,0),Blocks.GOLD_BLOCK.defaultBlockState(),2);
        var l=new Sweep(level,left,Blocks.GOLD_BLOCK,null,16,false,true);
        var r=new Sweep(level,right,Blocks.GOLD_BLOCK,null,16,false,true);
        boolean[] done={false,false};int[] slices={0};long[] time={0,0};
        h.succeedWhen(()->{
            long start=System.nanoTime(), deadline=start+4_000_000L;
            int aIndex=slices[0]++%2, bIndex=1-aIndex;
            var sweeps=java.util.List.of(l,r);
            if(!done[aIndex])done[aIndex]=sweeps.get(aIndex).step(deadline);
            if(!done[bIndex]&&System.nanoTime()-deadline<0)done[bIndex]=sweeps.get(bIndex).step(deadline);
            long elapsed=System.nanoTime()-start;time[0]+=elapsed;time[1]=Math.max(time[1],elapsed);
            h.assertTrue(done[0]&&done[1],"wait for both jobs");
            h.assertTrue(l.removed==4096&&r.removed==4096,"both independent sweeps completed");
            h.assertTrue(level.getBlockState(left.offset(8,0,0)).is(Blocks.GOLD_BLOCK)
                    && level.getBlockState(right.offset(-9,0,0)).is(Blocks.GOLD_BLOCK),"outside both cubes remains intact");
            System.out.printf(java.util.Locale.ROOT,"SayIt concurrent sweeps: removed=%d slices=%d meanSliceMs=%.3f maxSliceMs=%.3f%n",
                l.removed+r.removed,slices[0],time[0]/1e6/slices[0],time[1]/1e6);
        });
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
