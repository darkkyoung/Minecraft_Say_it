package com.darkkyoung.sayit;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class DropScope {
    private static final ThreadLocal<Boolean> SILENT=new ThreadLocal<>();
    public static boolean active(){return Boolean.TRUE.equals(SILENT.get());}

    // Only on the calling thread, only during this synchronous neighbor update chain.
    static boolean replace(ServerLevel level,BlockPos pos,BlockState next,boolean silent){
        boolean enter=silent && !active();
        if(enter) SILENT.set(true);
        try {
            return level.setBlock(pos,next,Block.UPDATE_ALL | (silent?Block.UPDATE_SUPPRESS_DROPS:0));
        } finally {
            if(enter) SILENT.remove();
        }
    }
}
