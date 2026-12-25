// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.pokabi11.osxshader.shaders.chunk.FaceOrder;
import io.github.pokabi11.osxshader.shaders.chunk.PackChunks;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The game writes down one draw for each section and layer. */
@Mixin(LevelRenderer.class)
public abstract class DrawsMixin {
	@Inject(method = "prepareChunkRendersIndirect", at = @At("HEAD"))
	private void osxshader$begin(CallbackInfoReturnable<?> call) {
		FaceOrder.begin();
	}

	@Redirect(method = "extractSectionDrawGroups", at = @At(value = "NEW", target = "net/minecraft/client/renderer/DynamicGpuData$IndexedDraw"))
	private DynamicGpuData.IndexedDraw osxshader$shorter(int indices, int times, int first, int corner, int number, @Local SectionMesh mesh, @Local BlockPos origin,
		@Local ChunkSectionLayer layer, @Local SectionRenderDispatcher.RenderSectionBufferSlice place) {
		// (the game counts in its own notes, a pack in corners)
		if (PackChunks.current() != null) corner = (int) (place.vertexBufferOffset() / PackChunks.SIZE);
		return first == 0 && times == 1 ? FaceOrder.draw(mesh, origin, layer, indices, corner, number)
			: new DynamicGpuData.IndexedDraw(indices, times, first, corner, number);
	}
}
