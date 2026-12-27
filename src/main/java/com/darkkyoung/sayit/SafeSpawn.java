package com.darkkyoung.sayit;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelData;

/** Server-thread-only validation over loaded chunks. Generation uses vanilla async chunk tasks. */
final class SafeSpawn {
    static final int SEARCH_TICKS=600, CHUNK_TICKS=160, RANDOM_TRIES=12;
    private static TicketType ticket;
    static void register() {
        ticket=Registry.register(BuiltInRegistries.TICKET_TYPE,Identifier.fromNamespaceAndPath("sayit","safe_spawn_search"),
            new TicketType(40,TicketType.FLAG_LOADING));
    }
    static LevelData.RespawnData anchor(ServerPlayer p) {
        var config=p.getRespawnConfig();
        return config==null?p.level().getServer().overworld().getRespawnData():config.respawnData();
    }
    static void setSpawn(ServerPlayer p,ServerLevel level,BlockPos at) {
        p.setRespawnPosition(new ServerPlayer.RespawnConfig(
            LevelData.RespawnData.of(level.dimension(),at,p.getYRot(),0),true),false);
    }
    static boolean safe(ServerLevel level,BlockPos feet) {
        var chunk=level.getChunkSource().getChunkNow(feet.getX()>>4,feet.getZ()>>4);
        return chunk!=null && standable(level,chunk,feet);
    }
    private static boolean hazard(BlockState state) {
        return state.is(Blocks.MAGMA_BLOCK)||state.is(Blocks.CACTUS)||state.is(Blocks.CAMPFIRE)
            ||state.is(Blocks.SOUL_CAMPFIRE)||state.is(Blocks.POWDER_SNOW)||state.is(Blocks.POINTED_DRIPSTONE)
            ||state.is(Blocks.FIRE)||state.is(Blocks.SOUL_FIRE)||state.is(Blocks.SWEET_BERRY_BUSH)
            ||state.is(Blocks.WITHER_ROSE)||state.is(Blocks.NETHER_PORTAL)||state.is(Blocks.END_PORTAL);
    }
    private static boolean clear(BlockState state) {
        // Only harmless no-collision vegetation is accepted in addition to air.
        return state.getFluidState().isEmpty() && (state.isAir()||state.is(Blocks.SHORT_GRASS)
            ||state.is(Blocks.TALL_GRASS)||state.is(Blocks.FERN)||state.is(Blocks.LARGE_FERN));
    }
    static boolean standable(ServerLevel level,LevelChunk chunk,BlockPos feet) {
        if(!chunk.getPos().contains(feet) || !level.isInWorldBounds(feet.below())
            || !level.isInWorldBounds(feet.above())
            || level.getWorldBorder().getDistanceToBorder(feet.getX()+.5,feet.getZ()+.5)<1) return false;
        BlockPos floor=feet.below();
        var ground=chunk.getBlockState(floor);
        if(!ground.getFluidState().isEmpty() || hazard(ground) || ground.is(BlockTags.LEAVES)
            || !ground.isFaceSturdy(chunk,floor,Direction.UP)
            || !clear(chunk.getBlockState(feet)) || !clear(chunk.getBlockState(feet.above()))) return false;
        if(ground.getBlock() instanceof FallingBlock && !chunk.getBlockState(floor.below()).isFaceSturdy(chunk,floor.below(),Direction.UP))
            return false;
        // Reject neighboring hazards without querying or loading another chunk.
        for(Direction side:Direction.Plane.HORIZONTAL) {
            var near=feet.relative(side);
            if(chunk.getPos().contains(near) && (hazard(chunk.getBlockState(near))
                || hazard(chunk.getBlockState(near.below())) || hazard(chunk.getBlockState(near.above())))) return false;
        }
        return true;
    }

    /** A single ticket at a time. No getChunkAt/getChunkFuture (which can block the server thread). */
    static final class Search implements AutoCloseable {
        final ServerLevel level;
        final boolean restart;
        final double x,z;
        private final ArrayDeque<ChunkPos> nearby=new ArrayDeque<>();
        private final Set<ChunkPos> tried=new HashSet<>();
        private final BlockPos anchor;
        private ChunkPos candidate;
        private CompletableFuture<?> future;
        private int elapsed,waited,randomTries;
        private boolean finished,ticketHeld;
        private BlockPos result;
        Search(ServerLevel level,double x,double z,BlockPos anchor,boolean restart) {
            this.level=level;this.x=x;this.z=z;this.anchor=anchor;this.restart=restart;
            if(!restart) {
                var center=ChunkPos.containing(anchor);
                // First the former spawn chunk, then one ring (9 candidates total).
                for(int ring=0;ring<=1;ring++) for(int dx=-ring;dx<=ring;dx++) for(int dz=-ring;dz<=ring;dz++)
                    if(Math.max(Math.abs(dx),Math.abs(dz))==ring) nearby.add(new ChunkPos(center.x()+dx,center.z()+dz));
            }
        }
        boolean finished(){return finished;}
        BlockPos result(){return result;}
        private ChunkPos next() {
            while(!nearby.isEmpty()){
                var pos=nearby.removeFirst();
                if(tried.add(pos)&&inside(pos)) return pos;
            }
            while(randomTries++<RANDOM_TRIES) {
                var at=SpawnDistance.sample(x,z,ThreadLocalRandom.current());
                var pos=new ChunkPos(at.x()>>4,at.z()>>4);
                if(tried.add(pos)&&inside(pos)) return pos;
            }
            return null;
        }
        private boolean inside(ChunkPos pos) {
            return level.getWorldBorder().getDistanceToBorder(pos.getMiddleBlockX()+.5,pos.getMiddleBlockZ()+.5)>12;
        }
        void tick() {
            if(finished) return;
            if(++elapsed>SEARCH_TICKS){finish(null);return;}
            if(candidate==null){
                candidate=next();
                if(candidate==null){finish(null);return;}
                waited=0;
                var existing=level.getChunkSource().getChunkNow(candidate.x(),candidate.z());
                if(existing!=null){check(existing);return;}
                // The returned future is polled, never joined/blocked. Radius zero
                // only requests a FULL candidate chunk (+ vanilla generation dependencies).
                ticketHeld=true;
                future=level.getChunkSource().addTicketAndLoadWithRadius(ticket,candidate,0);
                return;
            }
            if(++waited>CHUNK_TICKS || future.isCompletedExceptionally() || future.isCancelled()){
                release();return;
            }
            if(!future.isDone()) return;
            var chunk=level.getChunkSource().getChunkNow(candidate.x(),candidate.z());
            if(chunk!=null) check(chunk);
        }
        private boolean inRange(BlockPos at) {
            // Nearby recovery may remain near the anchor; every random restart
            // landing is independently checked against the original coordinates.
            return !restart || SpawnDistance.valid(x,z,at.getX()+.5,at.getZ()+.5);
        }
        private void check(LevelChunk chunk) {
            if(!restart && chunk.getPos().contains(anchor) && standable(level,chunk,anchor)){
                finish(anchor);return;
            }
            // Limit to interior columns; never inspect an unloaded neighbor.
            // For recovery, prefer the closest sampled point to the original spawn.
            BlockPos best=null;double bestDistance=Double.POSITIVE_INFINITY;
            for(int dx=1;dx<=13;dx+=2) for(int dz=1;dz<=13;dz+=2) {
                int px=chunk.getPos().getBlockX(dx),pz=chunk.getPos().getBlockZ(dz);
                int py=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,px,pz)+1;
                var feet=new BlockPos(px,py,pz);
                if(!inRange(feet)||!standable(level,chunk,feet)) continue;
                // Avoid a one-block pillar: at least two adjacent safe ground tiles.
                int neighbors=0;
                for(Direction direction:Direction.Plane.HORIZONTAL)
                    if(standable(level,chunk,feet.relative(direction))) neighbors++;
                if(neighbors<2) continue;
                double distance=feet.distSqr(anchor);
                if(restart || distance<bestDistance){best=feet;bestDistance=distance;}
                if(restart){finish(best);return;}
            }
            if(best!=null) finish(best);
            else release();
        }
        private void release(){
            if(candidate!=null && ticketHeld) level.getChunkSource().removeTicketWithRadius(ticket,candidate,0);
            candidate=null;future=null;ticketHeld=false;
        }
        private void finish(BlockPos at){result=at;finished=true;}
        @Override public void close(){release();finished=true;}
    }
    private SafeSpawn(){}
}
