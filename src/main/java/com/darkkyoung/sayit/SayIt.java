package com.darkkyoung.sayit;

import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import static net.minecraft.commands.Commands.literal;
import static net.minecraft.commands.Commands.argument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.dimension.DimensionType;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.GameType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.Blocks;

public final class SayIt implements ModInitializer {
    private final Map<UUID,Session> sessions=new HashMap<>();
    private record RestartPrompt(String token,long expires){}
    private final Map<UUID,RestartPrompt> restartPrompts=new HashMap<>();
    private record Job(Sweep sweep,List<String> words,Set<Item> removedItems) {}
    private final LinkedHashMap<UUID,Job> jobs = new LinkedHashMap<>();
    private final RequestBudget globalEraseBudget=new RequestBudget(32,1);
    private final Map<UUID,ArrayDeque<Job>> pending=new HashMap<>();
    private final Map<UUID,GameType> previousMode=new HashMap<>();
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger("SayIt");
    private static final int MAX_PENDING=8;
    private record Relocation(ServerPlayer player,SafeSpawn.Search search,boolean restart,GameType mode,int created) {}
    private final LinkedHashMap<UUID,Relocation> relocations=new LinkedHashMap<>();

    public void onInitialize() {
        SafeSpawn.register();
        CommandRegistrationCallback.EVENT.register((dispatcher,registryAccess,environment)->{
            // 26.4 serializes command predicates and rejects arbitrary lambdas.
            // Check the player and owner/admin permission at execution instead.
            var root=literal("test");
            var off=literal("off");
            for(String preset:TestEffects.PRESETS){
                root.then(literal(preset)
                    .executes(ctx->TestEffects.apply(ctx.getSource().getPlayerOrException(),preset))
                    .then(argument("level",IntegerArgument.integer(TestEffects.MIN_LEVEL,TestEffects.MAX_LEVEL))
                        .executes(ctx->TestEffects.apply(ctx.getSource().getPlayerOrException(),preset,
                                IntegerArgument.getInteger(ctx,"level")))));
                off.then(literal(preset).executes(ctx->TestEffects.remove(ctx.getSource().getPlayerOrException(),preset)));
            }
            dispatcher.register(root.then(off));
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((old,p,alive)->{if(!alive) recover(old,p);});
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity,source,amount)->{
            if(!(entity instanceof ServerPlayer p)) return true;
            var move=relocations.get(p.getUUID());
            return move==null || move.restart || move.player!=p;
        });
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
            closeMove(handler.player.getUUID());
            sessions.remove(handler.player.getUUID());
            restartPrompts.remove(handler.player.getUUID());
            jobs.remove(handler.player.getUUID());
            pending.remove(handler.player.getUUID());
            restoreMode(handler.player);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server->{
            for(var id:List.copyOf(relocations.keySet())) closeMove(id);
            for(var p:server.getPlayerList().getPlayers()) restoreMode(p);
            jobs.clear();pending.clear();restartPrompts.clear();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server->{ jobs.clear(); pending.clear(); previousMode.clear(); sessions.clear(); restartPrompts.clear(); globalEraseBudget.reset(); });
    }

    static boolean allowed(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && authorized(p);
    }

    private static boolean authorized(ServerPlayer p) {
        var server=p.level().getServer();
        return server.isSingleplayerOwner(p.nameAndId())
                || p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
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
        if (!allowed(p) || session==null || !session.running()
                || !ServerPlayNetworking.canSend(p,SessionState.TYPE)) return null;
        int tick=p.level().getServer().getTickCount();
        // Even item-only or invalid requests have a cost. Reject before resolving IDs.
        if(!session.eraseBudget.tryAcquire(tick) || !globalEraseBudget.tryAcquire(tick)) return null;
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
        if (block!=null) start(p,s,Set.of(block),List.of(),Set.of(),false);
    }

    private void submitVoice(ServerPlayer p,List<Names.Match> matches) {
        Session s=permit(p);
        if (s==null) return;
        var blocks=new HashSet<Block>();
        var items=new HashSet<Item>();
        var words=new LinkedHashSet<String>();
        // Collect all registry targets first. Scan the player's inventory at most once per packet,
        // regardless of the number of matched words or overlapping item groups.
        for (var match:matches) {
            boolean valid=false;
            for (String id:match.ids()) {
                if(id.startsWith(Names.ITEM)){
                    if(!s.target.items()) continue;
                    var key=Identifier.tryParse(id.substring(Names.ITEM.length()));
                    if(key!=null && key.getNamespace().equals("minecraft") && BuiltInRegistries.ITEM.containsKey(key)){
                        items.add(BuiltInRegistries.ITEM.getValue(key));valid=true;
                    }
                } else if(s.target.blocks()){
                    Block block=resolve(id,s.protect);
                    if (block!=null){blocks.add(block);valid=true;}
                }
            }
            if(valid&&!match.label().isBlank()) words.add(match.label());
        }
        if(blocks.isEmpty() && items.isEmpty())return;
        Set<Item> removedItems=items.isEmpty()?Set.of():eraseItems(p,items);
        if(!removedItems.isEmpty()) p.inventoryMenu.broadcastChanges();
        start(p,s,blocks,List.copyOf(words),removedItems,true);
    }

    static Set<Item> eraseItems(ServerPlayer p,Set<Item> items){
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
    private void report(ServerPlayer p,List<String> words,Set<Block> removed,Set<Item> removedItems){
        var blockKeys=new TreeSet<String>(); var itemKeys=new TreeSet<String>();
        for(Block block:removed) blockKeys.add(reportKey(block));
        for(Item item:removedItems) itemKeys.add(item.getDescriptionId());
        if(ServerPlayNetworking.canSend(p,GuideResult.TYPE)) {
            if(!words.isEmpty() || !blockKeys.isEmpty() || !itemKeys.isEmpty()) {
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

    private void start(ServerPlayer p,Session s,Set<Block> blocks,List<String> words,Set<Item> removedItems,boolean voice) {
        if(blocks.isEmpty()){report(p,words,Set.of(),removedItems);return;}
        UUID user=p.getUUID();
        var job=new Job(new Sweep(p.level(),p.blockPosition(),blocks,p,s.size,s.drops,s.protect,voice),words,removedItems);
        if(jobs.containsKey(user)) pending.computeIfAbsent(user,k->new ArrayDeque<>()).addLast(job);
        else jobs.put(user,job);
    }

    private void clearJobs(UUID id){jobs.remove(id);pending.remove(id);}
    private void closeMove(UUID id){
        var move=relocations.remove(id);
        if(move!=null){
            move.search.close();
            if(move.restart && !move.player.isRemoved()) move.player.setGameMode(move.mode);
        }
    }
    private void runState(ServerPlayer p,Session s,boolean fresh){
        state(p,(fresh?"running-":"resume-")+(s.hold?"hold":"always")+"/"+s.target);
    }
    private void beginGame(ServerPlayer p,Session s){
        p.closeContainer();
        if(s.clearInventory){
            p.getInventory().clearContent();
            for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET,EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND))
                p.setItemSlot(slot,ItemStack.EMPTY);
            p.containerMenu.setCarried(ItemStack.EMPTY);
            p.inventoryMenu.setCarried(ItemStack.EMPTY);
            p.inventoryMenu.broadcastChanges();
        }
        if(s.resetTime) resetWorldClock(p.level().getServer());
        p.setGameMode(GameType.SURVIVAL);
        s.anchor=SafeSpawn.anchor(p);
        runState(p,s,true);
        title(p,"§a§l시작!");
    }
    private void offerRestart(ServerPlayer p,Session s){
        if(!s.running())return;
        var id=p.getUUID();
        long now=System.nanoTime();
        var old=restartPrompts.get(id);
        if(old!=null && now-old.expires()<0)return;
        String token=UUID.randomUUID().toString();
        restartPrompts.put(id,new RestartPrompt(token,now+30_000_000_000L));
        p.sendSystemMessage(Component.literal("재시작을 하시겠습니까? ")
            .append(Component.literal("[예]").withStyle(style->style.withColor(0x79FFCC)
                .withClickEvent(new ClickEvent.RunCommand("/sayit session restart-yes-"+token))))
            .append(Component.literal("  "))
            .append(Component.literal("[아니오]").withStyle(style->style.withColor(0xFF7777)
                .withClickEvent(new ClickEvent.RunCommand("/sayit session restart-no-"+token)))));
    }
    private void answerRestart(ServerPlayer p,Session s,String token,boolean yes){
        var prompt=restartPrompts.get(p.getUUID());
        if(prompt==null || !prompt.token().equals(token))return;
        restartPrompts.remove(p.getUUID());
        if(!s.running() || System.nanoTime()-prompt.expires()>=0){tell(p,"재시작 확인 시간이 지났습니다.");return;}
        if(yes)restart(p,s);
        else p.sendSystemMessage(Component.literal("재시작을 취소했습니다."));
    }
    private void restart(ServerPlayer p,Session s){
        restartPrompts.remove(p.getUUID());
        if(!s.running()) return;
        if(relocations.values().stream().anyMatch(m->m.player.isAlive())){tell(p,"다른 안전 위치 탐색이 진행 중입니다. 잠시 후 다시 시도하세요.");return;}
        var level=p.level().getServer().overworld();
        double scale=DimensionType.getTeleportationScale(p.level().dimensionType(),level.dimensionType());
        double x=p.getX()*scale,z=p.getZ()*scale;
        var search=new SafeSpawn.Search(level,x,z,BlockPos.containing(x,0,z),true);
        clearJobs(p.getUUID());
        s.beginRestart();
        relocations.put(p.getUUID(),new Relocation(p,search,true,p.gameMode.getGameModeForPlayer(),p.level().getServer().getTickCount()));
        p.closeContainer();
        p.setGameMode(GameType.ADVENTURE);
        state(p,"relocating");title(p,"§e§l3");
    }
    private void recover(ServerPlayer old,ServerPlayer p){
        UUID id=p.getUUID();
        restartPrompts.remove(id);
        var s=sessions.get(id);
        if(s==null)return;
        if(s.stage==Session.Stage.COUNTDOWN){endSession(p,s,authorized(p)?"welcome":"inactive");return;}
        if(!(s.running()||s.stage==Session.Stage.RELOCATING||s.stage==Session.Stage.RECOVERING)) return;
        boolean interrupted=!s.running();
        var prior=relocations.get(id);
        closeMove(id);clearJobs(id);
        if(prior!=null&&prior.restart) p.setGameMode(prior.mode);
        s.resume();
        if(!allowed(p)){endSession(p,s,"inactive");return;}
        var saved=s.anchor!=null?s.anchor:SafeSpawn.anchor(old);
        var at=p.blockPosition();
        boolean near=p.level().dimension().equals(saved.dimension()) &&
            Math.hypot((double)at.getX()-saved.pos().getX(),(double)at.getZ()-saved.pos().getZ())<=32;
        if(near && SafeSpawn.safe(p.level(),at)){
            if(p.getRespawnConfig()==null && !at.equals(saved.pos())) SafeSpawn.setSpawn(p,p.level(),at);
            s.anchor=SafeSpawn.anchor(p);
            if(interrupted) runState(p,s,false);
            return;
        }
        // Preserve valid vanilla bed/anchor respawns in other dimensions.
        var level=p.level().getServer().overworld();
        var anchor=saved.dimension().equals(level.dimension())?saved.pos():level.getRespawnData().pos();
        if(relocations.size()>=8){runState(p,s,false);tell(p,"안전 위치 탐색이 혼잡합니다. 기존 리스폰 위치를 유지합니다.");return;}
        s.stage=Session.Stage.RECOVERING;
        relocations.put(id,new Relocation(p,new SafeSpawn.Search(level,anchor.getX()+.5,anchor.getZ()+.5,anchor,false),false,p.gameMode.getGameModeForPlayer(),p.level().getServer().getTickCount()));
        state(p,"recovering");tell(p,"안전한 리스폰 위치 탐색 중");
    }
    private void failMove(ServerPlayer p,Session s,String message){
        closeMove(p.getUUID());s.resume();runState(p,s,false);tell(p,message);
    }
    private void tickMove(MinecraftServer server){
        if(relocations.isEmpty())return;
        // Only one candidate ticket active globally. Recovery waits are bounded by
        // skipping stale/disconnected players; no synchronous generation.
        for(var queued:List.copyOf(relocations.entrySet())){
            var m=queued.getValue(); var player=m.player;var session=sessions.get(queued.getKey());
            if(session==null||server.getPlayerList().getPlayer(queued.getKey())!=player){
                closeMove(queued.getKey()); continue;
            }
            // A dead player may stay on the death screen indefinitely. Release their ticket
            // immediately without discarding the saved game mode needed by AFTER_RESPAWN.
            if(!player.isAlive()){m.search.close();continue;}
            if(server.getTickCount()-m.created>SafeSpawn.SEARCH_TICKS+60)
                failMove(player,session,"안전한 위치 탐색 시간이 초과되었습니다. 기존 도전을 계속합니다.");
        }
        var entry=relocations.entrySet().stream().filter(e->e.getValue().player.isAlive()).findFirst().orElse(null);
        if(entry==null)return;
        var move=entry.getValue();var p=move.player;var s=sessions.get(entry.getKey());
        if(s==null || server.getPlayerList().getPlayer(entry.getKey())!=p){closeMove(entry.getKey());return;}
        if(!p.isAlive()) {move.search.close();return;} // AFTER_RESPAWN/disconnect cleans up.
        if(!allowed(p)){endSession(p,s,"inactive");return;}
        if(move.restart && s.remaining>0){
            if(--s.remaining==0) tell(p,"안전한 위치 탐색 중");
            else if(s.remaining%20==0) title(p,"§e§l"+(s.remaining/20));
            return;
        }
        try{
            move.search.tick();
            if(!move.search.finished())return;
            var at=move.search.result();var level=move.search.level;
            if(at==null||!SafeSpawn.safe(level,at)){
                failMove(p,s,"안전한 위치를 찾지 못했습니다. 기존 위치와 설정을 유지합니다.");return;
            }
            // Hand off to vanilla's short-lived player-spawn ticket before
            // dropping our search ticket, so the full chunk cannot unload
            // between teleport and the next player-tracking tick.
            level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SPAWN,ChunkPos.containing(at),0);
            p.stopRiding();
            if(!p.teleportTo(level,at.getX()+.5,at.getY(),at.getZ()+.5,Set.of(),p.getYRot(),0,true)){
                failMove(p,s,"이동에 실패했습니다. 기존 도전을 계속합니다.");return;
            }
            p.setDeltaMovement(0,0,0);p.resetFallDistance();
            SafeSpawn.setSpawn(p,level,at);
            LOG.debug("Safe {} landing: player={}, spawn={}",move.restart?"restart":"respawn",p.blockPosition(),at);
            closeMove(p.getUUID());s.anchor=SafeSpawn.anchor(p);
            if(move.restart){
                // Relocation is not confirmation of a new challenge. Preserve the selected
                // options and new personal spawn, but do not reset items/time or activate deletion.
                s.finishRestart();
                restoreMode(p);
                state(p,"restart-welcome/"+menuOptions(s));
                tell(p,"§a새 스폰포인트 설정 완료 · 시작 화면에서 새 도전을 시작하세요.");
            }else {s.resume();runState(p,s,false);tell(p,"§a안전한 위치로 리스폰했습니다.");}
        }catch(RuntimeException ex){
            LOG.warn("Safe position search failed",ex);
            failMove(p,s,"안전한 위치 탐색에 실패했습니다. 기존 도전을 계속합니다.");
        }
    }
    private void tick(MinecraftServer server) {
        for(var p:server.getPlayerList().getPlayers()){
            var s=sessions.get(p.getUUID());
            if(s==null)continue;
            if(s.stage!=Session.Stage.WELCOME && (!authorized(p)||p.isSpectator())){
                endSession(p,s,"inactive");continue;
            }
            if(s.running()&&p.isAlive()&&p.getRespawnConfig()!=null) {
                s.anchor=p.getRespawnConfig().respawnData();
            }
            if(s.stage!=Session.Stage.COUNTDOWN) continue;
            // A dead player is reset by AFTER_RESPAWN on the replacement player entity.
            if(!p.isAlive())continue;
            if(s.tick()) beginGame(p,s);
            else if(s.remaining%20==0) title(p,"§e§l"+(s.remaining/20));
        }
        tickMove(server);
        if(jobs.isEmpty())return;
        long end=System.nanoTime()+4_000_000L;
        int count=jobs.size();
        for(int i=0;i<count && System.nanoTime()-end<0;i++){
            var entry=jobs.pollFirstEntry();
            if(entry==null)break;
            var job=entry.getValue();
            var sweep=job.sweep;
            var p=sweep.owner;
            if (p.level()!=sweep.level || server.getPlayerList().getPlayer(entry.getKey())!=p || !allowed(p) || !sessions.containsKey(entry.getKey()) || !sessions.get(entry.getKey()).running()) {
                pending.remove(entry.getKey());
                continue;
            }
            if (sweep.step(end)) {
                LOG.debug("Erase finished: removed={}, skipped={}, kinds={}",sweep.removed,sweep.skipped,sweep.removedKinds.size());
                report(p,job.words,sweep.removedKinds,job.removedItems);
                var queue=pending.get(entry.getKey());
                if(queue!=null){
                    var next=queue.pollFirst();
                    if(next!=null) jobs.put(entry.getKey(),next);
                    if(queue.isEmpty()) pending.remove(entry.getKey());
                }
            } else {
                // Rotate expensive work to avoid starving another player.
                jobs.put(entry.getKey(),job);
            }
        }
    }
    static void resetWorldClock(MinecraftServer server) {
        var clocks=server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK);
        server.clockManager().setTotalTicks(clocks.getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD),0L);
        server.forceGameTimeSynchronization();
    }
    private void endSession(ServerPlayer p,Session s,String status){
        UUID id=p.getUUID();
        var mode=p.gameMode.getGameModeForPlayer();
        boolean inactive=status.equals("inactive");
        boolean temporaryAdventure=s.stage==Session.Stage.COUNTDOWN||s.stage==Session.Stage.RELOCATING;
        closeMove(id);clearJobs(id);restartPrompts.remove(id);
        if(inactive){
            // Do not restore former creative privileges after an admin revoked permissions,
            // or undo a spectator switch. Only undo adventure mode that we imposed.
            previousMode.remove(id);
            p.setGameMode(temporaryAdventure&&mode==GameType.ADVENTURE?GameType.SURVIVAL:mode);
        }else restoreMode(p);
        s.reset();state(p,status);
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
    private static String menuOptions(Session s){
        return s.size+"/"+s.target+"/"+s.hold+"/"+s.drops+"/"+s.protect+"/"+s.clearInventory+"/"+s.resetTime;
    }
    private void action(ServerPlayer p,String key) {
        if(!allowed(p)) {tell(p,"월드 소유자 또는 게임 관리자만 사용할 수 있습니다.");return;}
        if(!ServerPlayNetworking.canSend(p,SessionState.TYPE)) {tell(p,"Say It! 모드를 동일 버전으로 업데이트하세요.");return;}
        if(key.startsWith("test-")){TestEffects.request(p,key.substring("test-".length()));return;}
        var s=sessions.computeIfAbsent(p.getUUID(),id->new Session());
        if(key.startsWith("restart-yes-")){answerRestart(p,s,key.substring("restart-yes-".length()),true);return;}
        if(key.startsWith("restart-no-")){answerRestart(p,s,key.substring("restart-no-".length()),false);return;}
        switch(key){
            case "restart-prompt" -> offerRestart(p,s);
            case "menu" -> state(p,"menu/"+s.stage+"/"+menuOptions(s));
            case "setup" -> {if(s.stage==Session.Stage.WELCOME){s.stage=Session.Stage.SETUP;}}
            case "cancel" -> {
                if(s.stage==Session.Stage.RELOCATING) failMove(p,s,"재시작을 취소했습니다.");
                else if(!s.running()&&s.stage!=Session.Stage.RECOVERING){restoreMode(p);s.reset();state(p,"welcome");}
            }
            case "restart" -> restart(p,s);
            case "confirm" -> {if(s.confirm()){
                previousMode.put(p.getUUID(),p.gameMode.getGameModeForPlayer());
                p.setGameMode(GameType.ADVENTURE);
                state(p,"countdown/"+s.target);title(p,"§e§l3");
            }}
            case "stop" -> {if(s.running()||s.stage==Session.Stage.COUNTDOWN||s.stage==Session.Stage.RELOCATING||s.stage==Session.Stage.RECOVERING){
                endSession(p,s,"welcome");
            }}
            default -> s.change(key);
        }
    }
    private static void tell(ServerPlayer p,String message) {
        p.connection.send(new ClientboundSetActionBarTextPacket(Component.literal(message)));
    }
}
