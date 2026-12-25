// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Future;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mends a bug of the game. Another thread searches for the chunk sections that can be seen. It gets a copy of what is known when the
 * search is ordered, and changes from its real start on. While all threads are busy those are not the same, and blocks placed in
 * between stayed invisible until the player moved. Now it searches again.
 */
@Mixin(SectionOcclusionGraph.class)
public abstract class SearchMixin {
	@Shadow
	private boolean needsFullUpdate;
	@Shadow
	private @Nullable Future<?> fullUpdateTask;
	@Shadow
	private volatile @Nullable BlockingQueue<RenderSection> nextSectionsToPropagateFrom;

	@Inject(method = "schedulePropagationFrom", at = @At("HEAD"))
	private void osxshader$again(CallbackInfo call) {
		if (this.nextSectionsToPropagateFrom == null && this.fullUpdateTask != null && !this.fullUpdateTask.isDone()) this.needsFullUpdate = true;
	}
}
