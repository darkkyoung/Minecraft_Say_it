package com.darkkyoung.sayit;

import java.util.ArrayList;
import java.util.HashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class DropScope {
    public static final int VOICE_DROP_LIFETIME=15*20;
    public static final int VOICE_DROP_AGE=6000-VOICE_DROP_LIFETIME;
    private static final String VOICE_TAG="sayit_voice_drop";
    private static final ThreadLocal<Boolean> SILENT=new ThreadLocal<>();
    private static final ThreadLocal<Boolean> VOICE=new ThreadLocal<>();
    private static final ThreadLocal<Batch> BATCH=new ThreadLocal<>();

    // One sweep step only: no deferred loot across ticks, worlds, or players.
    // Preserve stack components and quantities; use the first drop position in
    // each small cell, rather than registering an entity for every block.
    private record Cell(int x,int y,int z,Item item){}
    private record Loot(BlockPos pos,ItemStack stack){}
    static final class Batch implements AutoCloseable {
        private final ServerLevel level;
        private final HashMap<Cell,ArrayList<Loot>> cells=new HashMap<>();
        private final ArrayList<Loot> ordered=new ArrayList<>();
        private Batch(ServerLevel level){this.level=level;}
        private void add(BlockPos pos,ItemStack original){
            var key=new Cell(pos.getX()>>2,pos.getY()>>1,pos.getZ()>>2,original.getItem());
            var bucket=cells.computeIfAbsent(key,k->new ArrayList<>());
            int remaining=original.getCount();
            for(var loot:bucket){
                var stack=loot.stack();
                if(!ItemStack.isSameItemSameComponents(stack,original))continue;
                int moved=Math.min(remaining,Math.max(0,stack.getMaxStackSize()-stack.getCount()));
                stack.grow(moved);
                remaining-=moved;
                if(remaining==0)return;
            }
            while(remaining>0){
                int count=Math.min(remaining,original.getMaxStackSize());
                var loot=new Loot(pos.immutable(),original.copyWithCount(count));
                bucket.add(loot);
                ordered.add(loot);
                remaining-=count;
            }
        }
        @Override public void close(){
            BATCH.remove(); // The real spawn must go through vanilla, not re-enter this collector.
            boolean enter=!voiceDrop();
            if(enter)VOICE.set(true);
            try {
                for(var loot:ordered)Block.popResource(level,loot.pos(),loot.stack());
            } finally {
                if(enter)VOICE.remove();
            }
        }
    }
    static Batch batch(ServerLevel level,boolean enabled){
        if(!enabled || BATCH.get()!=null)return null;
        var batch=new Batch(level);
        BATCH.set(batch);
        return batch;
    }
    public static boolean collect(Level level,BlockPos pos,ItemStack stack){
        if(!voiceDrop() || stack.isEmpty() || stack.getMaxStackSize()<=1)return false;
        var batch=BATCH.get();
        if(batch==null || batch.level!=level)return false;
        batch.add(pos,stack);
        return true;
    }

    public static boolean active(){return Boolean.TRUE.equals(SILENT.get());}
    public static boolean voiceDrop(){return Boolean.TRUE.equals(VOICE.get());}
    public static boolean suppressParticles(){return active()||voiceDrop();}
    public static boolean isVoiceDrop(ItemEntity item){return item.entityTags().contains(VOICE_TAG);}
    public static boolean markVoiceDrop(ItemEntity item){return item.addTag(VOICE_TAG);}

    // Only on the calling thread, only during this synchronous neighbor update chain.
    static boolean destroy(ServerLevel level,BlockPos pos,boolean voice){
        boolean enter=voice&&!voiceDrop();
        if(enter)VOICE.set(true);
        try{return level.destroyBlock(pos,true);}
        finally{if(enter)VOICE.remove();}
    }
    static boolean replace(ServerLevel level,BlockPos pos,BlockState next,boolean silent){
        return replace(level,pos,next,silent,false);
    }
    static boolean replace(ServerLevel level,BlockPos pos,BlockState next,boolean silent,boolean voice){
        boolean enter=silent && !active(), enterVoice=voice&&!voiceDrop();
        if(enter) SILENT.set(true);
        if(enterVoice) VOICE.set(true);
        try {
            return level.setBlock(pos,next,Block.UPDATE_ALL | (silent?Block.UPDATE_SUPPRESS_DROPS:0));
        } finally {
            if(enter) SILENT.remove();
            if(enterVoice) VOICE.remove();
        }
    }
}
