// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * A small program of our own that fills a whole picture. Its text is what main() does: {@code uv} is the place, from 0 to 1, and
 * {@code colour} or gl_FragDepth what to set there. A picture whose colour or depth the text doesn't mention keeps it.
 */
public final class ScreenShader implements AutoCloseable {
	private static final String CORNERS = """
		#version 450
		layout(location = 0) out vec2 uv;
		void main() {
			uv = vec2(gl_VertexIndex == 1 ? 2.0 : 0.0, gl_VertexIndex == 2 ? 2.0 : 0.0);
			gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
		}
		""";

	/** The text of a program, for both of its halves. */
	record Text(String corners, String pixels) implements ShaderSource {
		@Override
		public String getShader(Identifier id, ShaderType type) {
			return type == ShaderType.VERTEX ? this.corners : this.pixels;
		}

		@Override
		public @Nullable CachedIncludeSource getInclude(Identifier id) {
			return null;
		}

		@Override
		public void close() {
		}
	}

	private final GpuDevice device;
	private final CompiledRenderPipeline pipeline;
	private final String[] pictures;

	/** colour, depth: the formats of what it is used on; pictures: the names of those it reads. */
	public ScreenShader(GpuDevice device, String name, @Nullable GpuFormat colour, @Nullable GpuFormat depth, String text, String... pictures) {
		this.device = device;
		this.pictures = pictures;
		StringBuilder pixels = new StringBuilder("#version 450\nlayout(location = 0) in vec2 uv;\n");
		if (colour != null) pixels.append("layout(location = 0) out vec4 colour;\n");
		BindGroupLayout.Builder read = BindGroupLayout.builder();
		for (String picture : pictures) {
			pixels.append("uniform sampler2D ").append(picture).append(";\n");
			read.withUniform(picture, UniformType.COMBINED_IMAGE_SAMPLER);
		}
		pixels.append("void main() {\n").append(text).append("}\n");
		Identifier id = Identifier.fromNamespaceAndPath("osxshader", (name + (colour == null ? "" : "/" + colour)).toLowerCase(Locale.ROOT));
		var plan = RenderPipeline.builder().withLocation(id).withVertexShader(id).withFragmentShader(id).withBindGroupLayout(read.build())
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false);
		if (colour != null) plan.withColorTargetState(new ColorTargetState(Optional.empty(), text.contains("colour =") ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE));
		if (text.contains("gl_FragDepth")) plan.withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, true));
		this.pipeline = Passes.compile(device, plan.build(), Passes.layout(colour == null ? List.of() : List.of(colour), depth), new Text(CORNERS, pixels.toString()));
		if (this.pipeline == null) throw new IllegalStateException("Our own program " + name + " can't be used");
	}

	public void draw(RenderPassDescriptor into, GpuSampler how, GpuTextureView... read) {
		try (RenderPass pass = this.device.createCommandEncoder().createRenderPass(into)) {
			this.draw(pass, how, read);
		}
	}

	public void draw(RenderPass pass, GpuSampler how, GpuTextureView... read) {
		pass.setPipeline(this.pipeline);
		for (int i = 0; i < read.length; i++) pass.setUniform(this.pictures[i], read[i], how);
		pass.draw(3, 1, 0, 0);
	}

	@Override
	public void close() {
		this.pipeline.close();
	}
}
