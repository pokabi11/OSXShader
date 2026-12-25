// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import io.github.pokabi11.osxshader.shaders.chunk.BuildNotes;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ClientLevel.class)
public abstract class BiomesMixin {
	@Redirect(method = "calculateBlockTint", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/multiplayer/ClientLevel;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"))
	private Holder<Biome> osxshader$noted(ClientLevel world, BlockPos at) {
		BuildNotes notes = BuildNotes.current();
		return notes == null ? world.getBiome(at) : notes.biome(world, at);
	}
}
