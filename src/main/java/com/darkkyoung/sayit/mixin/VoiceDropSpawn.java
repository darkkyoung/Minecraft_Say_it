package com.darkkyoung.sayit.mixin;

import com.darkkyoung.sayit.DropScope;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
abstract class VoiceDropSpawn {
    @Inject(method="addFreshEntity",at=@At("HEAD"))
    private void sayit$shortLivedDrops(Entity entity,CallbackInfoReturnable<Boolean> cir){
        if(DropScope.voiceDrop() && entity instanceof ItemEntity item && DropScope.markVoiceDrop(item))
            ((VoiceDropAge)item).sayit$setAge(DropScope.VOICE_DROP_AGE);
    }
}
