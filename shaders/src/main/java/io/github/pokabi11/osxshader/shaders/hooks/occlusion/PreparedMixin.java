// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.occlusion;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.pokabi11.osxshader.shaders.chunk.FaceOrder;
import io.github.pokabi11.osxshader.shaders.occlusion.Occlusion;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Tells Occlusion which prepared terrain is the camera's and which the shadow's. */
@Mixin(LevelRenderer.class)
abstract class PreparedMixin {
	@ModifyReturnValue(method = "prepareChunkRendersIndirect", at = @At("RETURN"))
	private ChunkSectionsToRender osxshader$prepared(ChunkSectionsToRender terrain) {
		Occlusion.prepared(terrain, FaceOrder.forShadows());
		return terrain;
	}
}
