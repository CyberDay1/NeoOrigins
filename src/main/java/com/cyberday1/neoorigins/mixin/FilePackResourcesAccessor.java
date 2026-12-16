package com.cyberday1.neoorigins.mixin;

import net.minecraft.server.packs.FilePackResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Locate the open archive used by the vanilla pack, including its overlay prefix. */
@Mixin(FilePackResources.class)
public interface FilePackResourcesAccessor {
    @Accessor("zipFileAccess")
    FilePackResources.SharedZipFileAccess neoorigins$zipAccess();

    @Accessor("prefix")
    String neoorigins$zipPrefix();
}
