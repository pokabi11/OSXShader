// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pokabi11.osxshader.shaders.chunk.BuildQueue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection.SectionTask;
import net.minecraft.client.renderer.chunk.SectionTaskDynamicQueue;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Our queue in place of the game's. */
@Mixin(SectionTaskDynamicQueue.class)
public abstract class BuildQueueMixin {
	@Unique private final BuildQueue osxshader$queue = new BuildQueue();

	@WrapMethod(method = "add")
	private void osxshader$add(SectionTask task, Operation<Void> theirs) {
		this.osxshader$queue.add(task);
	}

	@WrapMethod(method = "poll")
	private SectionTask osxshader$next(Vec3 eyes, Operation<SectionTask> theirs) {
		return this.osxshader$queue.next(eyes);
	}

	@WrapMethod(method = "size")
	private int osxshader$size(Operation<Integer> theirs) {
		return this.osxshader$queue.size();
	}

	@WrapMethod(method = "clear")
	private void osxshader$clear(Operation<Void> theirs) {
		this.osxshader$queue.clear();
	}
}
