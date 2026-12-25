// Original code of this project.
package io.github.pokabi11.osxshader.shaders.render;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import io.github.pokabi11.osxshader.metal.backend.Upscaler;
import io.github.pokabi11.osxshader.shaders.frame.Enlarge;
import io.github.pokabi11.osxshader.shaders.frame.ScreenShader;
import io.github.pokabi11.osxshader.shaders.frame.Passes;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.library.FrameTimes;
import io.github.pokabi11.osxshader.shaders.library.WorldSize;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Vector4f;

/**
 * "World Resolution" without a shader pack (packs do it themselves). While the game draws the world, its main picture is a smaller
 * one. As soon as the world is done the full-size picture takes its place again and gets the small one stretched over it; then
 * come the texts in the world (name tags, holograms), which would be a smear if they had been stretched too, and then, as always,
 * the hand and the menus. Render thread.
 */
public final class SmallWorld {
	/** The world's depth at full size, so that walls still hide the texts behind them. */
	private static final String DEPTH = """
			ivec2 size = textureSize(Small, 0);
			gl_FragDepth = texelFetch(Small, min(ivec2(uv * vec2(size)), size - 1), 0).r;
		""";

	/** A text waiting for the full-size picture, and the view it is meant for. */
	private record Text(Consumer<RenderPass> draw, GpuBufferSlice projection, ProjectionType type, GpuBufferSlice fog) {
	}

	private static final List<Text> texts = new ArrayList<>();
	private static RenderTarget full;
	private static TextureTarget small;
	private static Enlarge enlarge;
	private static ScreenShader depth;
	private static GpuSampler exact;

	private SmallWorld() {
	}

	/** Before the game draws the world. */
	public static void begin(GameRenderer game) {
		boolean ours = Minecraft.getInstance().level != null && ActivePack.get() == null;
		if (ours) FrameTimes.frame();
		if (!ours || WorldSize.get() > 0.995f) {
			release();
			return;
		}
		full = game.mainRenderTarget;
		int width = Math.max(Math.round(full.width * WorldSize.get()), 1), height = Math.max(Math.round(full.height * WorldSize.get()), 1);
		if (small == null || small.width != width || small.height != height) {
			release();
			small = new TextureTarget("OSXShader small world", width, height, full.getColorTexture().getFormat(), full.getDepthTexture().getFormat());
		}
		RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(small.getColorTexture(), new Vector4f(), small.getDepthTexture(), 0);
		game.mainRenderTarget = small;
	}

	/** Whether the world is being drawn small right now. */
	public static boolean drawing() {
		return full != null;
	}

	/** Puts a text aside until the picture is at full size. */
	public static void later(Consumer<RenderPass> text) {
		texts.add(new Text(text, RenderSystem.getProjectionMatrixBuffer(), RenderSystem.getProjectionType(), RenderSystem.getShaderFog()));
	}

	/** The world is drawn. */
	public static void finish(GameRenderer game) {
		if (full == null) return;
		RenderTarget to = full;
		full = null;
		game.mainRenderTarget = to;
		if (!WorldSize.metalFx() || !Upscaler.run(small.getColorTextureView(), to.getColorTextureView())) stretch(to);
		if (!texts.isEmpty()) {
			try {
				write(to);
			} finally {
				texts.clear();
			}
		}
	}

	private static void stretch(RenderTarget to) {
		enlarge = Enlarge.fitting(enlarge, RenderSystem.getDevice(), to.getColorTexture().getFormat(), to.getDepthTexture().getFormat());
		enlarge.run(small.getColorTextureView(), to.getColorTextureView(), to.getDepthTextureView());
	}

	private static void write(RenderTarget to) {
		GpuDevice device = RenderSystem.getDevice();
		if (depth == null) {
			depth = new ScreenShader(device, "full_size_depth", to.getColorTexture().getFormat(), to.getDepthTexture().getFormat(), DEPTH, "Small");
			exact = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.NEAREST, FilterMode.NEAREST, 1, OptionalDouble.of(0));
		}
		var pictures = Passes.builder(() -> "OSXShader texts in the world").withColorAttachment(to.getColorTextureView())
			.withDepthAttachment(to.getDepthTextureView()).build();
		GpuBufferSlice projection = RenderSystem.getProjectionMatrixBuffer(), fog = RenderSystem.getShaderFog();
		ProjectionType type = RenderSystem.getProjectionType();
		try (RenderPass pass = device.createCommandEncoder().createRenderPass(pictures)) {
			depth.draw(pass, exact, small.getDepthTextureView());
			for (Text text : texts) {
				view(text.projection, text.type, text.fog);
				text.draw.accept(pass);
			}
		} finally {
			view(projection, type, fog);
		}
	}

	private static void view(GpuBufferSlice projection, ProjectionType type, GpuBufferSlice fog) {
		if (projection != null) RenderSystem.setProjectionMatrix(projection, type);
		if (fog != null) RenderSystem.setShaderFog(fog);
	}

	public static void release() {
		if (small != null) small.destroyBuffers();
		small = null;
		texts.clear();
	}
}
