package com.darkkyoung.sayit;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class DropScope {
    public static final int VOICE_DROP_LIFETIME=15*20;
    public static final int VOICE_DROP_AGE=6000-VOICE_DROP_LIFETIME;
    private static final String VOICE_TAG="sayit_voice_drop";
    private static final ThreadLocal<Boolean> SILENT=new ThreadLocal<>();
    private static final ThreadLocal<Boolean> VOICE=new ThreadLocal<>();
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
