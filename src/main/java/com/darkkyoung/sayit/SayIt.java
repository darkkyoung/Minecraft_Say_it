package com.darkkyoung.sayit;

import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public final class SayIt implements ModInitializer {
    private final Map<UUID,Sweep> jobs = new LinkedHashMap<>();
    private final Map<UUID,Integer> last = new HashMap<>();

    public void onInitialize() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,ctx)->submit(ctx.player(),request.id()));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            jobs.remove(handler.player.getUUID());
            last.remove(handler.player.getUUID());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{ jobs.clear(); last.clear(); });
    }

    static boolean allowed(ServerPlayer p) {
        var server=p.level().getServer();
        return p.isAlive() && !p.isSpectator() && (server.isSingleplayerOwner(p.nameAndId())
                || p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));
    }

    static Block resolve(String raw) {
        var id=Identifier.tryParse(raw);
        if (id==null || !id.getNamespace().equals("minecraft") || !BuiltInRegistries.BLOCK.containsKey(id)) return null;
        Block b=BuiltInRegistries.BLOCK.getValue(id);
        if (b==null || b.defaultBlockState().isAir() || b.defaultBlockState().hasBlockEntity()
                || b==Blocks.BARRIER || b==Blocks.STRUCTURE_VOID || b==Blocks.END_PORTAL_FRAME
                || b==Blocks.NETHER_PORTAL || b==Blocks.LIGHT) return null;
        return b;
    }

    private void submit(ServerPlayer p,String key) {
        int tick=p.level().getServer().getTickCount();
        UUID user=p.getUUID();
        if (last.containsKey(user) && tick-last.get(user)<5) return;
        last.put(user,tick);
        if (!allowed(p)) { tell(p,"월드 소유자 또는 게임 관리자만 사용할 수 있습니다."); return; }
        Block block=resolve(key);
        if (block==null) { tell(p,"보호되거나 지원하지 않는 블록입니다."); return; }
        if (jobs.containsKey(user) || jobs.size()>=8) { tell(p,"삭제 작업 진행 중 · 완료 후 다시 시도하세요."); return; }
        jobs.put(user,new Sweep(p.level(),p.blockPosition(),block,p));
    }

    private void tick(MinecraftServer server) {
        long end=System.nanoTime()+4_000_000L;
        for (var entry:List.copyOf(jobs.entrySet())) {
            var job=entry.getValue();
            var p=job.owner;
            if (p.level()!=job.level || server.getPlayerList().getPlayer(entry.getKey())!=p || !allowed(p)) {
                jobs.remove(entry.getKey());
                continue;
            }
            if (job.step(end)) {
                jobs.remove(entry.getKey());
                p.sendSystemMessage(Component.literal("§bSay It! §f").append(job.target.getName())
                    .append("  ·  "+job.removed+"개 삭제"+(job.skipped>0?"  ·  제외 위치 "+job.skipped:"")));
            } else {
                // Rotate expensive work to avoid starving another player.
                jobs.remove(entry.getKey());
                jobs.put(entry.getKey(),job);
            }
            if (System.nanoTime()-end>=0) break;
        }
    }
    private static void tell(ServerPlayer p,String message) {
        p.sendSystemMessage(Component.literal("§bSay It! §f"+message));
    }
}
