package com.cyberday1.neoorigins.mixin;

import net.minecraft.server.packs.FilePackResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.zip.ZipFile;

/** Observe an already opened ZIP without opening, replacing or closing it. */
@Mixin(FilePackResources.SharedZipFileAccess.class)
public interface SharedZipFileAccessAccessor {
    @Accessor("zipFile")
    ZipFile neoorigins$openZip();
}
