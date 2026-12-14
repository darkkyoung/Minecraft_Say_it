package com.darkkyoung.sayit.mixin;

import com.darkkyoung.sayit.DropScope;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Block.class)
abstract class CascadeDrops {
    @Inject(method="spawnDestroyParticles", at=@At("HEAD"), cancellable=true)
    private void sayit$skipParticles(CallbackInfo ci){
        if(DropScope.active()) ci.cancel();
    }

    // Skip loot calculation before stacks and item entities are created.
    @Inject(method="dropResources", at=@At("HEAD"), cancellable=true)
    private static void sayit$skipCascade(CallbackInfo ci){
        if(DropScope.active()) ci.cancel();
    }
}
