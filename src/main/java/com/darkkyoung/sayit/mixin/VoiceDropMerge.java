package com.darkkyoung.sayit.mixin;

import com.darkkyoung.sayit.DropScope;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class VoiceDropMerge {
    // Vanilla merging resets the surviving age to the younger age. Do not let
    // voice drops shorten or extend the lifetime of an ordinary item (or vice versa).
    @Inject(method="tryToMerge",at=@At("HEAD"),cancellable=true)
    private void sayit$isolateLifetime(ItemEntity other,CallbackInfo ci){
        ItemEntity self=(ItemEntity)(Object)this;
        boolean voice=DropScope.isVoiceDrop(self);
        if(voice!=DropScope.isVoiceDrop(other)
                || (voice && ((VoiceDropAge)self).sayit$getAge()!=((VoiceDropAge)other).sayit$getAge()))ci.cancel();
    }
}
