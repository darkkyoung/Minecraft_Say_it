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
    private static final int MAX_AMPLIFIER=255, EXPLORE_AMPLIFIER=4, INFINITE=-1;

    private TestEffects() {}

    static int apply(ServerPlayer player,String preset){
        if(!SayIt.allowed(player)){
            player.sendSystemMessage(Component.literal("월드 소유자 또는 게임 관리자만 사용할 수 있습니다."));
            return 0;
        }
        if(!PRESETS.contains(preset))return 0;
        if(preset.equals("mining")||preset.equals("all"))
            give(player,MobEffects.HASTE,MAX_AMPLIFIER);
        if(preset.equals("combat")||preset.equals("all")){
            give(player,MobEffects.STRENGTH,MAX_AMPLIFIER);
            give(player,MobEffects.RESISTANCE,MAX_AMPLIFIER);
            give(player,MobEffects.REGENERATION,MAX_AMPLIFIER);
        }
        if(preset.equals("explore")||preset.equals("all")){
            give(player,MobEffects.SPEED,EXPLORE_AMPLIFIER);
            give(player,MobEffects.DOLPHINS_GRACE,EXPLORE_AMPLIFIER);
            give(player,MobEffects.JUMP_BOOST,EXPLORE_AMPLIFIER);
        }
        player.sendSystemMessage(Component.literal("§aSay It! §f테스트 효과 적용: "+preset+" (무한)"));
        return 1;
    }

    private static void give(ServerPlayer player,Holder<MobEffect> effect,int amplifier){
        // Replace this effect only, so explore is exactly level V even when
        // an earlier stronger effect existed. Do not alter unrelated effects.
        player.removeEffect(effect);
        player.addEffect(new MobEffectInstance(effect,INFINITE,amplifier,false,false,true));
    }
}
