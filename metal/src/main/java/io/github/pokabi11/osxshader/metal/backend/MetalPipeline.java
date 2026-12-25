// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendOp;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline.CreateInfo;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline.CreateInfo.Uniform;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PolygonMode;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import io.github.pokabi11.osxshader.metal.backend.ShaderTranslator.Fixed;
import io.github.pokabi11.osxshader.metal.backend.ShaderTranslator.Place;
import io.github.pokabi11.osxshader.metal.backend.ShaderTranslator.Shader;
import io.github.pokabi11.osxshader.metal.backend.ShaderTranslator.Stage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/** A pair of programs with everything fixed about drawing with them. Made on any thread. */
final class MetalPipeline implements BackendRenderPipeline {
	/** Metal's 31 buffer slots: uniform buffers from the bottom, then the constants, then four for vertices. */
	static final int CONSTANTS = 26, FIRST_VERTICES = 27, BUFFERS = 31;
	static final int SAMPLERS = 16;

	/** How programs are compiled (mu_program). */
	private static final int EXACT = 0, RELAXED = 1, FAST = 2, SAME_POSITIONS = 4, NEWER = 8;

	/** Every program's Metal source goes into this folder, to look at. */
	private static final @Nullable String SOURCES = System.getProperty("osxshader.metalSources");

	/** Where a uniform is: its slot among the buffers or among the textures, and its sampler's; that is -1 if it has none of its own. */
	record Slot(Uniform uniform, int number, int sampler) {
	}

	final String name;
	final List<Slot> slots;
	final List<PackLink.Extra> extras;
	final long handle, depthTest;
	final boolean hideBacks, lines;
	final float bias, slopeBias;
	/** MTLPrimitiveType, or 5 for a fan. */
	final int shape;
	private final MetalEncoder encoder;
	private boolean closed;

	MetalPipeline(MetalEncoder encoder, CreateInfo wanted) {
		PackLink link = PackLink.current();
		this.encoder = encoder;
		this.name = wanted.name();
		this.extras = link == null ? List.of() : link.extras();
		this.hideBacks = wanted.cull();
		this.lines = wanted.polygonMode() == PolygonMode.WIREFRAME;
		this.shape = shape(wanted.primitiveTopology());

		List<Place> places = new ArrayList<>();
		this.slots = arrange(wanted, link, places);
		boolean newer = !this.extras.isEmpty();
		// The game's own shaders are fine with fast arithmetic. Packs count on NaN and infinity, and on two programs that compute a
		// position alike getting the same one.
		int how = link == null ? FAST : (newer ? NEWER : 0) | SAME_POSITIONS | EXACT;
		Shader vertex = shader(wanted, ShaderType.VERTEX, Stage.VERTEX, places, newer), fragment = shader(wanted, ShaderType.FRAGMENT, Stage.FRAGMENT, places, newer);
		if (SOURCES != null) save(vertex, fragment);

		DepthStencilState depth = wanted.subpass().depthStencilAttachment() < 0 ? null : wanted.depthStencilState();
		this.bias = depth == null ? 0 : depth.depthBiasConstant();
		this.slopeBias = depth == null ? 0 : depth.depthBiasScaleFactor();
		long vertexProgram = 0, fragmentProgram = 0, description = describe(wanted);
		try {
			vertexProgram = Native.program(this.name + ", vertices", vertex.source(), how);
			fragmentProgram = Native.program(this.name + ", pixels", fragment.source(), link != null && link.loose() ? how | RELAXED : how);
			this.handle = Native.pipeline(this.name, vertexProgram, vertex.function(), fragmentProgram, fragment.function(), description);
		} finally {
			MemoryUtil.nmemFree(description);
			Native.release(vertexProgram);
			Native.release(fragmentProgram);
		}
		this.depthTest = Native.depthTest(compare(depth == null ? CompareOp.ALWAYS_PASS : depth.depthTest()), depth != null && depth.writeDepth());
	}

	/** Gives every uniform its slot. Buffers, textures and samplers are three tables in Metal, each filled from the bottom. */
	private static List<Slot> arrange(CreateInfo wanted, @Nullable PackLink link, List<Place> places) {
		List<Uniform> uniforms = wanted.uniforms();
		long sampled = uniforms.stream().filter(u -> u.type() == UniformType.COMBINED_IMAGE_SAMPLER).count();
		// (those that a pack's own pictures are read with take a place, too, though they are built in)
		boolean crowded = link != null && sampled + link.extras().stream().filter(extra -> extra.kind() == PackLink.Kind.TEXTURE).count() > SAMPLERS;
		int buffers = 0, textures = 0, samplers = 0, unsampled = (int) sampled;
		List<Slot> slots = new ArrayList<>();
		for (int binding = 0; binding < uniforms.size(); binding++) {
			Uniform uniform = uniforms.get(binding);
			Slot slot = switch (uniform.type()) {
				case UNIFORM_BUFFER -> new Slot(uniform, buffers++, -1);
				case TEXEL_BUFFER, INPUT_ATTACHMENT -> new Slot(uniform, unsampled++, -1);
				case COMBINED_IMAGE_SAMPLER -> new Slot(uniform, textures++, crowded && link.fixed().containsKey(uniform.name()) ? -1 : samplers++);
			};
			slots.add(slot);
			boolean buffer = uniform.type() == UniformType.UNIFORM_BUFFER;
			Fixed fixed = uniform.type() == UniformType.COMBINED_IMAGE_SAMPLER && slot.sampler < 0 ? Fixed.of((MetalSampler) link.fixed().get(uniform.name())) : null;
			places.add(new Place(0, binding, buffer ? slot.number : 0, buffer ? 0 : slot.number, Math.max(slot.sampler, 0), fixed));
		}
		if (link != null) link.extras().forEach(extra -> places.add(extra.place()));
		places.add(Place.constants(CONSTANTS));
		if (buffers > (link == null ? CONSTANTS : link.bufferLimit()) || samplers > SAMPLERS || unsampled > PackLink.textureLimit())
			throw new IllegalArgumentException(wanted.name() + " uses " + buffers + " buffers, " + unsampled + " textures and " + samplers + " samplers, more than Metal has room for");
		return List.copyOf(slots);
	}

	private static Shader shader(CreateInfo wanted, ShaderType type, Stage stage, List<Place> places, boolean newer) {
		for (var module : wanted.shaders()) {
			if (module.type() == type) return ShaderTranslator.translate(stage, module.spv(), places, newer);
		}
		throw new IllegalArgumentException(wanted.name() + " has no " + type + " shader");
	}

	private void save(Shader vertex, Shader fragment) {
		try {
			Path folder = Files.createDirectories(Path.of(SOURCES));
			String file = this.name.replaceAll("[^\\w.-]", "_");
			Files.writeString(folder.resolve(file + ".vs.metal"), vertex.source());
			Files.writeString(folder.resolve(file + ".fs.metal"), fragment.source());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** The description mu_pipeline reads: a list of whole numbers. The caller frees it. */
	private static long describe(CreateInfo wanted) {
		RenderPassLayout.Subpass pass = wanted.subpass();
		var formats = pass.renderPassLayout().attachmentFormats();
		var colours = pass.colorAttachments();
		var inputs = wanted.attribBindings();
		// (Metal takes a buffer no input reads for a mistake)
		var buffers = wanted.vertexBuffers().stream().filter(b -> inputs.stream().anyMatch(i -> i.bufferSlot() == b.bufferSlot())).toList();
		List<Integer> numbers = new ArrayList<>();
		int depth = pass.depthStencilAttachment();
		numbers.addAll(List.of(colours.size(), buffers.size(), inputs.size(), depth < 0 ? 0 : Formats.pixels(formats.get(depth)), shapeClass(wanted.primitiveTopology())));
		for (int i = 0; i < colours.size(); i++) {
			int attachment = colours.getByte(i);
			ColorTargetState state = i < wanted.colorTargetStates().size() ? wanted.colorTargetStates().get(i) : null;
			numbers.add(attachment < 0 ? 0 : Formats.pixels(formats.get(attachment)));
			numbers.add(attachment < 0 || state == null ? 0 : (state.writeRed() ? 8 : 0) | (state.writeGreen() ? 4 : 0) | (state.writeBlue() ? 2 : 0) | (state.writeAlpha() ? 1 : 0));
			var blend = attachment < 0 || state == null ? null : state.blendFunction().orElse(null);
			if (blend == null) {
				numbers.addAll(List.of(0, 0, 0, 0, 0, 0, 0));
			} else {
				numbers.addAll(List.of(1, factor(blend.color().sourceFactor()), factor(blend.color().destFactor()), operation(blend.color().op()),
					factor(blend.alpha().sourceFactor()), factor(blend.alpha().destFactor()), operation(blend.alpha().op())));
			}
		}
		for (var b : buffers) numbers.addAll(List.of(FIRST_VERTICES + b.bufferSlot(), b.stride(), b.stepRate()));
		for (var i : inputs) numbers.addAll(List.of(i.location(), FIRST_VERTICES + i.bufferSlot(), i.offset(), Formats.input(i.format())));
		long list = MemoryUtil.nmemAllocChecked((long) numbers.size() * Integer.BYTES);
		for (int i = 0; i < numbers.size(); i++) MemoryUtil.memPutInt(list + (long) i * Integer.BYTES, numbers.get(i));
		return list;
	}

	/** MTLPrimitiveType. The game sends quads and thick lines as triangles already. */
	private static int shape(PrimitiveTopology shape) {
		return switch (shape) {
			case POINTS -> 0;
			case DEBUG_LINES -> 1;
			case DEBUG_LINE_STRIP -> 2;
			case TRIANGLES, QUADS, LINES -> 3;
			case TRIANGLE_STRIP -> 4;
			case TRIANGLE_FAN -> 5;
		};
	}

	/** MTLPrimitiveTopologyClass: points, lines, triangles. */
	private static int shapeClass(PrimitiveTopology shape) {
		int number = shape(shape);
		return number == 0 ? 1 : number < 3 ? 2 : 3;
	}

	/** MTLCompareFunction. */
	private static int compare(CompareOp test) {
		return switch (test) {
			case NEVER_PASS -> 0;
			case LESS_THAN -> 1;
			case EQUAL -> 2;
			case LESS_THAN_OR_EQUAL -> 3;
			case GREATER_THAN -> 4;
			case NOT_EQUAL -> 5;
			case GREATER_THAN_OR_EQUAL -> 6;
			case ALWAYS_PASS -> 7;
		};
	}

	/** MTLBlendFactor. */
	private static int factor(BlendFactor factor) {
		return switch (factor) {
			case ZERO -> 0;
			case ONE -> 1;
			case SRC_COLOR -> 2;
			case ONE_MINUS_SRC_COLOR -> 3;
			case SRC_ALPHA -> 4;
			case ONE_MINUS_SRC_ALPHA -> 5;
			case DST_COLOR -> 6;
			case ONE_MINUS_DST_COLOR -> 7;
			case DST_ALPHA -> 8;
			case ONE_MINUS_DST_ALPHA -> 9;
			case SRC_ALPHA_SATURATE -> 10;
			case CONSTANT_COLOR -> 11;
			case ONE_MINUS_CONSTANT_COLOR -> 12;
			case CONSTANT_ALPHA -> 13;
			case ONE_MINUS_CONSTANT_ALPHA -> 14;
		};
	}

	/** MTLBlendOperation. */
	private static int operation(BlendOp operation) {
		return switch (operation) {
			case ADD -> 0;
			case SUBTRACT -> 1;
			case REVERSE_SUBTRACT -> 2;
			case MIN -> 3;
			case MAX -> 4;
		};
	}

	@Override
	public boolean isClosed() {
		return this.closed;
	}

	@Override
	public void close() {
		if (this.closed) return;
		this.closed = true;
		this.encoder.releaseLater(this.handle);
		this.encoder.releaseLater(this.depthTest);
	}
}
