package com.darkkyoung.sayit;

import java.util.*;
import net.minecraft.ChatFormatting;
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
import net.minecraft.world.level.GameType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.Blocks;

public final class SayIt implements ModInitializer {
    private final Map<UUID,Session> sessions=new HashMap<>();
    private record Group(String label,Set<Block> blocks,Set<Item> removedItems) {}
    private record Job(Sweep sweep,List<Group> groups) {}
    private final Map<UUID,Job> jobs = new LinkedHashMap<>();
    private final Map<UUID,ArrayDeque<Job>> pending=new HashMap<>();
    private final Map<UUID,GameType> previousMode=new HashMap<>();
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger("SayIt");
    private static final int MAX_PENDING=8;

    public void onInitialize() {
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE,Request.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(VoiceRequest.TYPE,VoiceRequest.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SessionState.TYPE,SessionState.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(GuideResult.TYPE,GuideResult.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,ctx)->{
            if(request.id().startsWith("!")) action(ctx.player(),request.id().substring(1));
            else submit(ctx.player(),request.id());
        });
        ServerPlayNetworking.registerGlobalReceiver(VoiceRequest.TYPE,(request,ctx)->submitVoice(ctx.player(),request.matches()));
        ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->server.execute(()->{
            if(!handler.player.isRemoved()) {
                var s=new Session(); sessions.put(handler.player.getUUID(),s);
                if(allowed(handler.player) && ServerPlayNetworking.canSend(handler.player,SessionState.TYPE)) {
                    state(handler.player,"welcome");
                }
            }
        }));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler,server)->{
            sessions.remove(handler.player.getUUID());
            jobs.remove(handler.player.getUUID());
            pending.remove(handler.player.getUUID());
            restoreMode(handler.player);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{ jobs.clear(); pending.clear(); previousMode.clear(); sessions.clear(); });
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

    private Session permit(ServerPlayer p) {
        UUID user=p.getUUID();
        Session session=sessions.get(user);
        if (!allowed(p) || session==null || !session.running()) return null;
        if (jobs.containsKey(user)) {
            var queue=pending.get(user);
            if(queue!=null && queue.size()>=MAX_PENDING) { LOG.debug("Voice queue full"); return null; }
        } else if(jobs.size()>=8) { LOG.debug("Server erase capacity reached"); return null; }
        return session;
    }

    private void submit(ServerPlayer p,String key) {
        Session s=permit(p);
        if (s==null || !s.target.blocks()) return;
        Block block=resolve(key,s.protect);
        if (block!=null) start(p,s,List.of(new Group("",Set.of(block),Set.of())));
    }

    private void submitVoice(ServerPlayer p,List<Names.Match> matches) {
        Session s=permit(p);
        if (s==null) return;
        var groups=new ArrayList<Group>();
        for (var match:matches) {
            var blocks=new HashSet<Block>();
            var items=new HashSet<net.minecraft.world.item.Item>();
            for (String id:match.ids()) {
                if(id.startsWith(Names.ITEM)){
                    if(!s.target.items()) continue;
                    var key=Identifier.tryParse(id.substring(Names.ITEM.length()));
                    if(key!=null && key.getNamespace().equals("minecraft") && BuiltInRegistries.ITEM.containsKey(key))
                        items.add(BuiltInRegistries.ITEM.getValue(key));
                } else if(s.target.blocks()){
                    Block block=resolve(id,s.protect);
                    if (block!=null) blocks.add(block);
                }
            }
            Set<Item> removedItems=items.isEmpty()?Set.of():eraseItems(p,items);
            if (!items.isEmpty() || !blocks.isEmpty()) groups.add(new Group(match.label(),blocks,removedItems));
        }
        if (groups.stream().anyMatch(g->!g.removedItems().isEmpty())) p.inventoryMenu.broadcastChanges();
        if (!groups.isEmpty()) start(p,s,groups);
    }

    private static Set<Item> eraseItems(ServerPlayer p,Set<Item> items){
        if(p.containerMenu!=p.inventoryMenu) return Set.of();
        var inventory=p.getInventory();
        var removed=new HashSet<Item>();
        for(int i=0;i<inventory.getContainerSize();i++){
            var stack=inventory.getItem(i);
            if(!stack.isEmpty() && items.contains(stack.getItem())){
                removed.add(stack.getItem());
                inventory.setItem(i,ItemStack.EMPTY);
            }
        }
        var carried=p.inventoryMenu.getCarried();
        if(!carried.isEmpty() && items.contains(carried.getItem())){
            removed.add(carried.getItem());
            p.inventoryMenu.setCarried(ItemStack.EMPTY);
        }
        if(!removed.isEmpty()) inventory.setChanged();
        return Set.copyOf(removed);
    }

    // Report actual removed registry types, never the spoken fragment or unremoved candidates.
    // Translation keys also deduplicate a placed block and its corresponding inventory item.
    static String reportKey(Block block){
        var id=BuiltInRegistries.BLOCK.getKey(block);
        if(id!=null && id.getPath().contains("wall_torch")){
            var standing=Identifier.fromNamespaceAndPath(id.getNamespace(),id.getPath().replace("wall_torch","torch"));
            if(BuiltInRegistries.BLOCK.containsKey(standing))
                return BuiltInRegistries.BLOCK.getValue(standing).getDescriptionId();
        }
        return block.getDescriptionId();
    }
    private void report(ServerPlayer p,List<Group> groups,Set<Block> removed){
        var blockKeys=new TreeSet<String>(); var itemKeys=new TreeSet<String>();
        for(Block block:removed) blockKeys.add(reportKey(block));
        for(var group:groups) for(Item item:group.removedItems()) itemKeys.add(item.getDescriptionId());
        var keys=new TreeSet<String>(blockKeys);keys.addAll(itemKeys);
        if(!keys.isEmpty()) {
            var message=Component.empty().append(Component.literal("Say It! ").withStyle(ChatFormatting.AQUA));
            boolean first=true;
            for(String key:keys){
                if(!first) message.append(", ");
                message.append(Component.translatable(key));
                first=false;
            }
            p.sendSystemMessage(message.append(" 삭제됨"));
        }
        if(ServerPlayNetworking.canSend(p,GuideResult.TYPE)) {
            var words=groups.stream().map(Group::label).filter(v->!v.isBlank()).distinct().limit(8).toList();
            if(!words.isEmpty()) {
                String recognized=String.join(", ",words);
                String blocks=String.join("\n",blockKeys.stream().limit(40).toList());
                String items=String.join("\n",itemKeys.stream().limit(40).toList());
                if(recognized.length()>1024) recognized=recognized.substring(0,1024);
                if(blocks.length()>4096) blocks=blocks.substring(0,4096);
                if(items.length()>4096) items=items.substring(0,4096);
                ServerPlayNetworking.send(p,new GuideResult(recognized,blocks,items));
            }
        }
    }

    private void start(ServerPlayer p,Session s,List<Group> groups) {
        var blocks=new HashSet<Block>();
        for (var group:groups) blocks.addAll(group.blocks);
        if(blocks.isEmpty()){report(p,groups,Set.of());return;}
        UUID user=p.getUUID();
        var job=new Job(new Sweep(p.level(),p.blockPosition(),blocks,p,s.size,s.drops,s.protect),groups);
        if(jobs.containsKey(user)) pending.computeIfAbsent(user,k->new ArrayDeque<>()).addLast(job);
        else jobs.put(user,job);
    }

    private void tick(MinecraftServer server) {
        for(var p:server.getPlayerList().getPlayers()){
            var s=sessions.get(p.getUUID());
            if(s==null || s.stage!=Session.Stage.COUNTDOWN) continue;
            if(!allowed(p)){restoreMode(p);s.reset();state(p,"welcome");continue;}
            if(s.tick()){
                p.closeContainer();
                if(s.clearInventory){
                p.getInventory().clearContent();
                for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET,EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND))
                    p.setItemSlot(slot,ItemStack.EMPTY);
                p.containerMenu.setCarried(ItemStack.EMPTY);
                p.inventoryMenu.setCarried(ItemStack.EMPTY);
                p.inventoryMenu.broadcastChanges();
                }
                if(s.resetTime) resetWorldClock(server);
                p.setGameMode(GameType.SURVIVAL);
                state(p,(s.hold?"running-hold":"running-always")+"/"+s.target);
                title(p,"§a§l시작!");

            }else if(s.remaining%20==0) title(p,"§e§l"+(s.remaining/20));
        }
        long end=System.nanoTime()+4_000_000L;
        for (var entry:List.copyOf(jobs.entrySet())) {
            var job=entry.getValue();
            var sweep=job.sweep;
            var p=sweep.owner;
            if (p.level()!=sweep.level || server.getPlayerList().getPlayer(entry.getKey())!=p || !allowed(p)) {
                jobs.remove(entry.getKey());
                pending.remove(entry.getKey());
                continue;
            }
            if (sweep.step(end)) {
                jobs.remove(entry.getKey());
                LOG.debug("Erase finished: removed={}, skipped={}, kinds={}",sweep.removed,sweep.skipped,sweep.removedKinds.size());
                report(p,job.groups,sweep.removedKinds);
                var queue=pending.get(entry.getKey());
                if(queue!=null){
                    var next=queue.pollFirst();
                    if(next!=null) jobs.put(entry.getKey(),next);
                    if(queue.isEmpty()) pending.remove(entry.getKey());
                }
            } else {
                // Rotate expensive work to avoid starving another player.
                jobs.remove(entry.getKey());
                jobs.put(entry.getKey(),job);
            }
            if (System.nanoTime()-end>=0) break;
        }
    }
    static void resetWorldClock(MinecraftServer server) {
        var clocks=server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK);
        server.clockManager().setTotalTicks(clocks.getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD),0L);
        server.forceGameTimeSynchronization();
    }
    private void restoreMode(ServerPlayer p) {
        var prior=previousMode.remove(p.getUUID());
        if(prior!=null) p.setGameMode(prior);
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
            case "menu" -> state(p,"menu/"+s.stage+"/"+s.size+"/"+s.target+"/"+s.hold+"/"+s.drops+"/"+s.protect+"/"+s.clearInventory+"/"+s.resetTime);
            case "setup" -> {if(s.stage==Session.Stage.WELCOME){s.stage=Session.Stage.SETUP;}}
            case "cancel" -> {if(!s.running()){restoreMode(p);s.reset();state(p,"welcome");}}
            case "confirm" -> {if(s.confirm()){
                previousMode.put(p.getUUID(),p.gameMode.getGameModeForPlayer());
                p.setGameMode(GameType.ADVENTURE);
                state(p,"countdown");title(p,"§e§l3");
            }}
            case "stop" -> {if(s.running()){
                jobs.remove(p.getUUID());pending.remove(p.getUUID());
                restoreMode(p);
                s.reset();state(p,"welcome");
            }}
            default -> s.change(key);
        }
    }
    private static void tell(ServerPlayer p,String message) {
        p.connection.send(new ClientboundSetActionBarTextPacket(Component.literal(message)));
    }
}
