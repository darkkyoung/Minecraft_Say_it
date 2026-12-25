package com.darkkyoung.filamenthub.mixin;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Switch the actual vanilla save source, not a filtered world list. */
@Mixin(Minecraft.class)
public interface StorageAccess {
    @Accessor("levelSource") LevelStorageSource filament$storage();
    @Accessor("levelSource") @Mutable void filament$storage(LevelStorageSource value);
}
