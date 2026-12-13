package com.darkkyoung.sayit;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Server thread only. No positions are retained between ticks except the fixed bounds and cursor. */
final class Sweep {
    final ServerLevel level;
    private final Predicate<BlockState> matches;
    final Set<Block> removedKinds=new HashSet<>();
    final ServerPlayer owner;
    private final ArrayDeque<Cube.Part> parts;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int index;
    int removed, skipped;
    private final boolean drops, protect;

    Sweep(ServerLevel level, BlockPos origin, Block target, ServerPlayer owner) {
        this(level,origin,target,owner,48,false,true);
    }
    Sweep(ServerLevel level, BlockPos origin, Block target, ServerPlayer owner,int size,boolean drops,boolean protect) {
        this(level,origin,Set.of(target),owner,size,drops,protect);
    }
    Sweep(ServerLevel level, BlockPos origin, Set<Block> targets, ServerPlayer owner,int size,boolean drops,boolean protect) {
        this.drops=drops; this.protect=protect;
        this.level=level;
        matches=state->targets.contains(state.getBlock());
        this.owner=owner;
        parts=Cube.split(origin.getX(),origin.getY(),origin.getZ(),level.getMinY(),level.getMaxY(),size);
    }

    boolean step(long deadline) {
        int writes=0, reads=0;
        while (!parts.isEmpty()) {
            if (System.nanoTime() - deadline >= 0 || reads >= 16384 || writes >= 2048) return false;
            var p=parts.getFirst();
            var chunk=level.getChunkSource().getChunkNow(p.x0()>>4, p.z0()>>4);
            if (chunk==null) {
                skipped+=p.volume()-index;
            } else {
                var section=chunk.getSection(level.getSectionIndex(p.y0()));
                if (section.maybeHas(matches)) {
                    while (index < p.volume()) {
                        if (writes>=2048 || reads>=16384 || (reads%32==0 && System.nanoTime()-deadline>=0)) return false;
                        int i=index++;
                        reads++;
                        pos.set(p.x(i),p.y(i),p.z(i));
                        var state=section.getBlockState(pos.getX()&15,pos.getY()&15,pos.getZ()&15);
                        if (!matches.test(state) || state.isAir()) continue;
                        if ((protect && state.hasBlockEntity()) || !level.getWorldBorder().isWithinBounds(pos)
                                || (owner!=null && !level.mayInteract(owner,pos))) {
                            skipped++;
                            continue;
                        }
                        // Use vanilla updates for lighting, fluids, gravity and client synchronization.
                        if (drops ? level.destroyBlock(pos.immutable(),true) :
                            level.setBlock(pos.immutable(),Blocks.AIR.defaultBlockState(),
                                Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS)) {
                            removedKinds.add(state.getBlock());
                            removed++;
                            writes++;
                        }
                    }
                }
            }
            index=0;
            parts.removeFirst();
        }
        return true;
    }
}
