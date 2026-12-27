package com.darkkyoung.sayit.mixin;

import com.darkkyoung.sayit.DropScope;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Block.class)
abstract class CascadeDrops {
    @Inject(method="spawnDestroyParticles", at=@At("HEAD"), cancellable=true)
    private void sayit$skipParticles(CallbackInfo ci){
        if(DropScope.suppressParticles()) ci.cancel();
    }

    @Inject(method="popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V",
            at=@At("HEAD"),cancellable=true)
    private static void sayit$batchVoiceLoot(Level level,BlockPos pos,ItemStack stack,CallbackInfo ci){
        if(DropScope.collect(level,pos,stack))ci.cancel();
    }

    // Skip loot calculation before stacks and item entities are created.
    @Inject(method="dropResources(Lnet/minecraft/world/level/block/state/BlockState;"
            +"Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
            +"Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/Entity;"
            +"Lnet/minecraft/world/item/ItemStack;)V", at=@At("HEAD"), cancellable=true)
    private static void sayit$skipCascade(CallbackInfo ci){
        if(DropScope.active()) ci.cancel();
    }
}
