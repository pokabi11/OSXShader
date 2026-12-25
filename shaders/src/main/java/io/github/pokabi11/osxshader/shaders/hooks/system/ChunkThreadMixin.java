// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.system;

import io.github.pokabi11.osxshader.shaders.system.Threads;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The threads that build chunks belong to a pool for all kinds of work: each is told when it builds its first. */
@Mixin(SectionCompiler.class)
abstract class ChunkThreadMixin {
	@Inject(method = "compile", at = @At("HEAD"))
	private void osxshader$builds(CallbackInfoReturnable<?> info) {
		Threads.building();
	}
}
