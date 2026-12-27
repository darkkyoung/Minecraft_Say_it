package com.darkkyoung.sayit.mixin;

import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemEntity.class)
public interface VoiceDropAge {
    @Accessor("age") int sayit$getAge();
    @Accessor("age") void sayit$setAge(int age);
}
