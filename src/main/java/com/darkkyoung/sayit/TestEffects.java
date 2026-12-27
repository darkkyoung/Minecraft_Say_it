package com.darkkyoung.sayit;

import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/** Opt-in developer shortcuts. Effects are applied once, never refreshed each tick. */
final class TestEffects {
    static final List<String> PRESETS=List.of("mining","combat","explore","all");
    static final int MIN_LEVEL=1, MAX_LEVEL=256;
    private static final int EXPLORE_LEVEL=5, INFINITE=-1;

    private TestEffects() {}

    // Keep the old packet format (test-mining), plus explicit levels and selective off.
    static int request(ServerPlayer player,String request){
        if(request.startsWith("off-"))return remove(player,request.substring(4));
        int separator=request.indexOf('-');
        if(separator<0)return apply(player,request);
        String preset=request.substring(0,separator);
        try{return apply(player,preset,Integer.parseInt(request.substring(separator+1)));}
        catch(NumberFormatException ignored){return 0;}
    }

    static int apply(ServerPlayer player,String preset){return change(player,preset,0,false);}

    static int apply(ServerPlayer player,String preset,int level){
        if(level<MIN_LEVEL||level>MAX_LEVEL)return 0;
        return change(player,preset,level,false);
    }

    static int remove(ServerPlayer player,String preset){return change(player,preset,0,true);}

    private static int change(ServerPlayer player,String preset,int level,boolean off){
        if(!SayIt.allowed(player)){
            player.sendSystemMessage(Component.literal("월드 소유자 또는 게임 관리자만 사용할 수 있습니다."));
            return 0;
        }
        if(!PRESETS.contains(preset))return 0;
        int standard=(level==0?MAX_LEVEL:level)-1;
        int explore=(level==0?EXPLORE_LEVEL:level)-1;
        if(preset.equals("mining")||preset.equals("all"))
            set(player,MobEffects.HASTE,standard,off);
        if(preset.equals("combat")||preset.equals("all")){
            set(player,MobEffects.STRENGTH,standard,off);
            set(player,MobEffects.RESISTANCE,standard,off);
            set(player,MobEffects.REGENERATION,standard,off);
        }
        if(preset.equals("explore")||preset.equals("all")){
            set(player,MobEffects.SPEED,explore,off);
            set(player,MobEffects.DOLPHINS_GRACE,explore,off);
            set(player,MobEffects.JUMP_BOOST,explore,off);
        }
        String message=off?"테스트 효과 해제: "+preset:
                "테스트 효과 적용: "+preset+(level>0?" Lv."+level:" (기본 레벨)")+" (무한)";
        player.sendSystemMessage(Component.literal("§aSay It! §f"+message));
        return 1;
    }

    private static void set(ServerPlayer player,Holder<MobEffect> effect,int amplifier,boolean off){
        // The vanilla force-replace path updates the instance, attribute modifiers,
        // and client packet together, without a separate removal packet or a hidden
        // previous effect. This also handles a lower level after a higher one.
        if(off)player.removeEffect(effect);
        else player.forceAddEffect(new MobEffectInstance(effect,INFINITE,amplifier,false,false,true),null);
    }
}
