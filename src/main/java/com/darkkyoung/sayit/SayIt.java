package com.darkkyoung.sayit;

import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public final class SayIt implements ModInitializer {
    private final Map<UUID,Session> sessions=new HashMap<>();
    private final Map<UUID,Sweep> jobs = new LinkedHashMap<>();
    private final Map<UUID,Integer> last = new HashMap<>();

    public void onInitialize() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SessionState.TYPE,SessionState.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,ctx)->{
            if(request.id().startsWith("!")) action(ctx.player(),request.id().substring(1));
            else submit(ctx.player(),request.id());
        });
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->server.execute(()->{
            if(!handler.player.isRemoved()) {
                var s=new Session(); sessions.put(handler.player.getUUID(),s);
                if(allowed(handler.player) && ServerPlayNetworking.canSend(handler.player,SessionState.TYPE)) {
                    state(handler.player,"welcome"); ChallengeMenu.show(handler.player,s);
                }
            }
        }));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            sessions.remove(handler.player.getUUID());
            jobs.remove(handler.player.getUUID());
            last.remove(handler.player.getUUID());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{ jobs.clear(); last.clear(); sessions.clear(); });
    }

    static boolean allowed(ServerPlayer p) {
        var server=p.level().getServer();
        return p.isAlive() && !p.isSpectator() && (server.isSingleplayerOwner(p.nameAndId())
                || p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));
    }

    static Block resolve(String raw) {
        return resolve(raw,true);
    }
    static Block resolve(String raw,boolean protect) {
        var id=Identifier.tryParse(raw);
        if (id==null || !id.getNamespace().equals("minecraft") || !BuiltInRegistries.BLOCK.containsKey(id)) return null;
        Block b=BuiltInRegistries.BLOCK.getValue(id);
        if (b==null || b.defaultBlockState().isAir() || (protect && b.defaultBlockState().hasBlockEntity())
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
        Session s=sessions.get(user);
        if(s==null || !s.running()) {tell(p,"먼저 /sayit 에서 게임을 시작하세요."); return;}
        Block block=resolve(key,s.protect);
        if (block==null) { tell(p,"보호되거나 지원하지 않는 블록입니다."); return; }
        if (jobs.containsKey(user) || jobs.size()>=8) { tell(p,"삭제 작업 진행 중 · 완료 후 다시 시도하세요."); return; }
        jobs.put(user,new Sweep(p.level(),p.blockPosition(),block,p,s.size,s.drops,s.protect));
    }

    private void tick(MinecraftServer server) {
        for(var p:server.getPlayerList().getPlayers()){
            var s=sessions.get(p.getUUID());
            if(s==null || s.stage!=Session.Stage.COUNTDOWN) continue;
            if(!allowed(p)){s.reset();state(p,"welcome");continue;}
            if(s.tick()){
                state(p,s.hold?"running-hold":"running-always");
                title(p,"§a§l시작!");
                tell(p,"게임 시작! "+s.size+"³ · V로 마이크 켜기/끄기");
            }else if(s.remaining%20==0) title(p,"§e§l"+(s.remaining/20));
        }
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
                p.connection.send(new ClientboundSetActionBarTextPacket(Component.literal("§b").append(job.target.getName()).append(" §f"+job.removed+"개 삭제")));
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
    private static void title(ServerPlayer p,String text) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(0,20,0));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(text)));
    }
    private static void state(ServerPlayer p,String value) {
        if(ServerPlayNetworking.canSend(p,SessionState.TYPE)) ServerPlayNetworking.send(p,new SessionState(value));
    }
    private void action(ServerPlayer p,String key) {
        if(!allowed(p)) {tell(p,"월드 소유자 또는 게임 관리자만 사용할 수 있습니다.");return;}
        if(!ServerPlayNetworking.canSend(p,SessionState.TYPE)) {tell(p,"Say It! 모드를 동일 버전으로 업데이트하세요.");return;}
        var s=sessions.computeIfAbsent(p.getUUID(),id->new Session());
        switch(key){
            case "menu" -> ChallengeMenu.show(p,s);
            case "setup" -> {if(s.stage==Session.Stage.WELCOME){s.stage=Session.Stage.SETUP;ChallengeMenu.show(p,s);}}
            case "cancel" -> {if(!s.running()){s.reset();state(p,"welcome");ChallengeMenu.show(p,s);}}
            case "confirm" -> {if(s.confirm()){state(p,"countdown");title(p,"§e§l3");}}
            case "stop" -> {if(s.running()){jobs.remove(p.getUUID());s.reset();state(p,"welcome");ChallengeMenu.show(p,s);}}
            default -> {if(s.change(key)) ChallengeMenu.show(p,s);}
        }
    }
    private static void tell(ServerPlayer p,String message) {
        p.sendSystemMessage(Component.literal("§bSay It! §f"+message));
    }
}
