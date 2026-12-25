// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the game gets when it asks for one of its pipelines to draw in a pack's pass: only a note of which one it was. The pack's
 * program is used in its place, so the real one never has to be compiled, which would stop the game for a moment.
 */
public record StandIn(RenderPipeline original) implements CompiledRenderPipeline {
	private static final Map<RenderPipeline, StandIn> ALL = new ConcurrentHashMap<>();

	public static StandIn of(RenderPipeline original) {
		return ALL.computeIfAbsent(original, StandIn::new);
	}

	@Override
	public boolean isClosed() {
		return false;
	}

	@Override
	public void close() {
	}
}
