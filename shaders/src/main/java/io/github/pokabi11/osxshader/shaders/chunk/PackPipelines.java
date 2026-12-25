// Original code of this project.
package io.github.pokabi11.osxshader.shaders.chunk;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import io.github.pokabi11.osxshader.shaders.translate.GameDraws;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The game's pipelines, for corners that carry more. A pipeline says how the corners it draws are laid out; where a pack needs more
 * of them than the game gives, a copy with another layout is used.
 */
public final class PackPipelines {
	/** Where a chunk's corners are bound; the game keeps its list of sections in 0. */
	public static final int CHUNK_SLOT = 1;

	/** Blocks that are pushed or fall: as the game writes them, and where each face looks, which it knows but leaves out. */
	private static final VertexFormat MOVING_BLOCK = VertexFormat.builder(0)
		.addAttribute("Position", GpuFormat.RGB32_FLOAT)
		.addAttribute("Color", GpuFormat.RGBA8_UNORM)
		.addAttribute("UV0", GpuFormat.RG32_FLOAT)
		.addAttribute("UV2", GpuFormat.RG16_SINT)
		.addAttribute("Normal", GpuFormat.RGBA8_SNORM)
		.build();
	private static final VertexFormat PORTAL = VertexFormat.builder(0)
		.addAttribute("Position", GpuFormat.RGB32_FLOAT)
		.addAttribute("Normal", GpuFormat.RGBA8_SNORM)
		.build();

	/** Never emptied: the game has few, and one that was compiled is found again after the pack was off. */
	private static final Map<RenderPipeline, Optional<RenderPipeline>> COPIES = new ConcurrentHashMap<>();

	private PackPipelines() {
	}

	/** The one to use now. */
	public static RenderPipeline now(RenderPipeline theirs) {
		RenderPipeline copy = PackChunks.current() == null ? null : copy(theirs);
		return copy != null ? copy : theirs;
	}

	/** Null if a pack can use the game's own. */
	public static @Nullable RenderPipeline copy(RenderPipeline theirs) {
		return COPIES.computeIfAbsent(theirs, PackPipelines::make).orElse(null);
	}

	private static Optional<RenderPipeline> make(RenderPipeline theirs) {
		VertexFormat[] layout = theirs.getVertexFormatBindings().toArray(VertexFormat[]::new);
		Identifier shader = theirs.getShaders().get(ShaderType.VERTEX);
		if (GameDraws.chunks(theirs)) {
			layout = java.util.Arrays.copyOf(layout, Math.max(layout.length, CHUNK_SLOT + 1));
			layout[CHUNK_SLOT] = PackChunks.CORNER;
		} else if (shader == null || layout.length == 0) return Optional.empty();
		else if (shader.equals(Identifier.withDefaultNamespace("core/block")) && layout[0] == DefaultVertexFormat.BLOCK) layout[0] = MOVING_BLOCK;
		else if (shader.equals(Identifier.withDefaultNamespace("core/rendertype_end_portal")) && layout[0] == DefaultVertexFormat.POSITION) layout[0] = PORTAL;
		else return Optional.empty();
		return Optional.of(copy(theirs, "corners", layout, theirs.getDepthStencilState()));
	}

	/** Like one of the game's, but for these two. */
	public static RenderPipeline copy(RenderPipeline theirs, String folder, VertexFormat[] layout, @Nullable DepthStencilState depth) {
		var colors = theirs.getColorTargetStates().toArray(ColorTargetState[]::new);
		var all = new RenderPipeline.Snippet(theirs.getShaders(), Optional.of(theirs.getShaderDefines()), Optional.of(theirs.getBindGroupLayouts()), colors, colors.length,
			Optional.ofNullable(depth), Optional.of(theirs.getPolygonMode()), Optional.of(theirs.isCull()), layout, Optional.of(theirs.getPrimitiveTopology()), theirs.pushConstantSize());
		return RenderPipeline.builder(all).withLocation(Identifier.fromNamespaceAndPath("osxshader", folder + "/" + theirs.getLocation().getPath())).build();
	}
}
