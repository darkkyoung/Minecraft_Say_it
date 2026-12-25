package com.darkkyoung.filamenthub.mixin;

import java.util.Set;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.RepositorySource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PackRepository.class)
public interface PackRepositoryAccess {
    @Accessor("sources") Set<RepositorySource> filament$sources();
    @Accessor("sources") @Mutable void filament$sources(Set<RepositorySource> sources);
}
