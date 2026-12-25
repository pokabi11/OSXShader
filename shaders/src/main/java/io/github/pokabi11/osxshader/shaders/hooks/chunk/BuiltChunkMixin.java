// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game remembers each section's last build job, and with it the job's copy of 27 sections: 160 MB after a long flight. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask")
public abstract class BuiltChunkMixin {
	@Shadow @Final @Mutable private RenderSectionRegion region;

	@Inject(method = "doTask", at = @At("RETURN"))
	private void osxshader$done(CallbackInfoReturnable<?> call) {
		this.region = null;
	}
}
