// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import io.github.pokabi11.osxshader.shaders.chunk.FaceOrder;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A section is built, but not yet in the graphics memory. */
@Mixin(CompiledSectionMesh.class)
public abstract class SortedMeshMixin implements FaceOrder.Sorted {
	@Unique private int[] osxshader$faces;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void osxshader$sort(TranslucencyPointOfView eyes, SectionCompiler.Results built, long began, CallbackInfo call) {
		this.osxshader$faces = FaceOrder.sort(built.renderedLayers);
	}

	@Override
	public int[] osxshader$faces() {
		return this.osxshader$faces;
	}
}
