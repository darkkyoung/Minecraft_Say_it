package com.darkkyoung.sayit;

import java.util.ArrayDeque;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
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
    private final Set<Block> targets;
    private final Predicate<BlockState> matches;
    final Set<Block> removedKinds=new HashSet<>();
    final ServerPlayer owner;
    private final ArrayDeque<Cube.Part> parts;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int index;
    int removed, skipped;
    private final boolean drops, protect, water, voice;
    private int cap;
    private static boolean wet(BlockState state){
        return state.getFluidState().is(FluidTags.WATER) &&
            (state.hasProperty(BlockStateProperties.WATERLOGGED) || state.is(Blocks.SEAGRASS)
            || state.is(Blocks.TALL_SEAGRASS) || state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT)
            || state.is(Blocks.BUBBLE_COLUMN) || state.is(Blocks.WATER));
    }

    Sweep(ServerLevel level, BlockPos origin, Block target, ServerPlayer owner) {
        this(level,origin,target,owner,48,false,true);
    }
    Sweep(ServerLevel level, BlockPos origin, Block target, ServerPlayer owner,int size,boolean drops,boolean protect) {
        this(level,origin,Set.of(target),owner,size,drops,protect);
    }
    Sweep(ServerLevel level, BlockPos origin, Set<Block> targets, ServerPlayer owner,int size,boolean drops,boolean protect) {
        this(level,origin,targets,owner,size,drops,protect,false);
    }
    Sweep(ServerLevel level, BlockPos origin, Set<Block> targets, ServerPlayer owner,int size,boolean drops,boolean protect,boolean voice) {
        this.targets=targets; this.drops=drops; this.protect=protect; this.voice=voice;
        this.level=level;
        water=targets.contains(Blocks.WATER);
        cap=drops?128:1024;
        matches=state->targets.contains(state.getBlock()) || (water && wet(state));
        this.owner=owner;
        parts=Cube.split(origin.getX(),origin.getY(),origin.getZ(),level.getMinY(),level.getMaxY(),size);
    }

    boolean step(long deadline) {
        long start=System.nanoTime();
        int before=removed;
        boolean done;
        try(var batch=DropScope.batch(level,drops&&voice)){
            done=advance(deadline);
        }
        long elapsed=System.nanoTime()-start;
        if(removed>before){
            if(elapsed>=3_000_000L) cap=Math.max(drops?32:256,cap/2);
            else if(elapsed<1_750_000L) cap=Math.min(drops?128:1024,cap+cap/4);
        }
        return done;
    }

    private boolean advance(long deadline){
        int writes=0, reads=0;
        while (!parts.isEmpty()) {
            if (System.nanoTime() - deadline >= 0 || reads >= 16384 || writes >= cap) return false;
            var p=parts.getFirst();
            var chunk=level.getChunkSource().getChunkNow(p.x0()>>4, p.z0()>>4);
            if (chunk==null) {
                skipped+=p.volume()-index;
            } else {
                var section=chunk.getSection(level.getSectionIndex(p.y0()));
                if (section.maybeHas(matches)) {
                    while (index < p.volume()) {
                        if (writes>=cap || reads>=16384 || (reads%16==0 && System.nanoTime()-deadline>=0)) return false;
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
                        boolean drain=water && wet(state);
                        boolean keep=drain && state.hasProperty(BlockStateProperties.WATERLOGGED)
                                && !targets.contains(state.getBlock());
                        var next=keep ? state.setValue(BlockStateProperties.WATERLOGGED,false)
                                      : Blocks.AIR.defaultBlockState();
                        // destroyBlock restores the contained fluid, so drain via setBlock.
                        if (drops && !drain ? DropScope.destroy(level,pos.immutable(),voice)
                                : DropScope.replace(level,pos.immutable(),next,!drops,voice&&drops)) {
                            if(drain) removedKinds.add(Blocks.WATER);
                            if(!keep) removedKinds.add(state.getBlock());
                            removed++;
                            writes++;
                            // Neighbor updates and drops may be costly. Yield immediately once
                            // a mutation consumed the remaining shared time budget.
                            if(System.nanoTime()-deadline>=0)return false;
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
