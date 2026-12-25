// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuSampler;
import io.github.pokabi11.osxshader.metal.backend.PackLink;
import io.github.pokabi11.osxshader.shaders.chunk.PackPipelines;
import io.github.pokabi11.osxshader.shaders.translate.Translated;
import io.github.pokabi11.osxshader.shaders.translate.ValueList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

/** A pack's program, compiled for one way to draw: for the whole screen, or for something of the game's world. */
final class ReadyProgram implements AutoCloseable {
	/** With one of these a program asks for exactly the arithmetic it has written down. */
	private static final Pattern EXACT = Pattern.compile("\\b(precise|invariant)\\b");

	final Program program;
	final Translated text;
	final CompiledRenderPipeline pipeline;
	final boolean screen, shadow;
	/** Which depth it draws with, or -1. */
	final int depth;
	/** For renderStage and alphaTestRef. */
	final int stage;
	final float alpha;
	/** The number of the colour that each output goes to, or -1. */
	final List<Integer> drawn;
	final List<Input> inputs;
	final Block values;
	/** The game's name for the picture of what it draws. */
	final String material;
	/** Asks how large the sheet is that the picture is on. */
	final boolean asksForSheet;
	/** Colours that change sides after it. */
	final Collection<Integer> turned;

	static ReadyProgram screen(ActivePack pack, Program program) {
		return new ReadyProgram(pack, program, program.text(), null, program.onShadows(), 0, 0, 0);
	}

	static ReadyProgram sky(ActivePack pack, Program program) {
		return new ReadyProgram(pack, program, pack.programs().behind(program), null, false, 0, PackMacros.stage("SKY"), 0);
	}

	static ReadyProgram world(ActivePack pack, WorldDraw draw) {
		Programs.Fitted fitted = pack.programs().fit(draw);
		// (the game draws this into a picture of its own; a pack needs it in the depth of the world)
		RenderPipeline original = draw.keepsWaterOut() ? PackPipelines.copy(draw.original(), "pack", draw.original().getVertexFormatBindings().toArray(VertexFormat[]::new), DepthStencilState.DEFAULT) : draw.original();
		return new ReadyProgram(pack, fitted.program(), fitted.text(), original, draw.shadow(), draw.depth(), draw.stage(), fitted.alpha());
	}

	/** original: the game's way to draw it, null for the whole screen. */
	private ReadyProgram(ActivePack pack, Program program, Translated text, @Nullable RenderPipeline original, boolean shadow, int depth, int stage, float alpha) {
		this.program = program;
		this.text = text;
		this.screen = original == null;
		this.shadow = shadow;
		this.depth = original != null && original.getDepthStencilState() != null ? depth : -1;
		this.stage = stage;
		this.alpha = alpha;
		this.drawn = text.colours();
		this.material = original != null && original.getShaders().get(ShaderType.VERTEX).getPath().equals("core/rendertype_end_portal") ? "Sampler1" : "Sampler0";
		this.asksForSheet = !this.screen && text.values().fields().stream().anyMatch(field -> field.name().equals("atlasSize"));
		this.turned = pack.programs().turned(program);
		var reader = new Input.Reader(program, this.screen, shadow, this.drawn, this.depth);
		this.inputs = text.samplers().stream().map(sampler -> Input.of(sampler, reader, pack)).toList();
		this.values = new Block(text.values(), pack.values());
		this.pipeline = this.compile(pack, original);
	}

	String name() {
		return this.program.name();
	}

	/** Whether it draws anything that stays. */
	boolean draws() {
		return this.depth >= 0 || this.drawn.stream().anyMatch(number -> number >= 0);
	}

	boolean sameTargets(ReadyProgram other) {
		return this.shadow == other.shadow && this.depth == other.depth && this.drawn.equals(other.drawn);
	}

	private CompiledRenderPipeline compile(ActivePack pack, @Nullable RenderPipeline original) {
		Identifier pixels = Identifier.fromNamespaceAndPath("osxshader", "pack");
		String name = (this.text.name() + "/" + (original == null ? "screen" : original.getLocation().getPath())).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_");
		var plan = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("osxshader", name)).withVertexShader(pixels).withFragmentShader(pixels)
			.withPrimitiveTopology(original == null ? PrimitiveTopology.TRIANGLES : original.getPrimitiveTopology()).withCull(original != null && original.isCull());

		// What it reads: all that the game binds for its own program, and what the pack's needs.
		Map<String, BindGroupLayout.UniformDescription> read = new LinkedHashMap<>();
		if (original != null) {
			for (var theirs : BindGroupLayout.flattenUniforms(original.getBindGroupLayouts())) read.put(theirs.name(), theirs);
			for (int slot = 0; slot < original.getVertexFormatBindings().size(); slot++)
				if (original.getVertexFormatBindings().get(slot) != null) plan.withVertexBinding(slot, original.getVertexFormatBindings().get(slot));
			plan.withPolygonMode(original.getPolygonMode()).withPushConstantSize(original.pushConstantSize());
		}
		if (this.text.values().size() > 0) read.put(ValueList.BLOCK, new BindGroupLayout.UniformDescription(ValueList.BLOCK, UniformType.UNIFORM_BUFFER));
		for (Input input : this.inputs) read.put(input.inShader(), new BindGroupLayout.UniformDescription(input.inShader(), UniformType.COMBINED_IMAGE_SAMPLER));
		plan.withBindGroupLayout(new BindGroupLayout(List.copyOf(read.values())));

		// Where it draws. The game's builder only takes the same mixing for all, Metal and packs know one for each: it gets the list afterwards.
		Optional<BlendFunction> usual = original == null || original.getColorTargetStates().isEmpty() || original.getColorTargetStates().getFirst() == null
			? Optional.empty() : original.getColorTargetStates().getFirst().blendFunction();
		List<@Nullable GpuFormat> formats = new ArrayList<>();
		List<@Nullable ColorTargetState> mixing = new ArrayList<>();
		for (int slot = 0; slot < this.drawn.size(); slot++) {
			int number = this.drawn.get(slot);
			if (!pack.pictures().kept(number, slot, this.shadow)) {
				plan.withUnusedColorTargetState(slot);
				formats.add(null);
				mixing.add(null);
				continue;
			}
			GpuFormat format = this.program.last() ? pack.screenFormat() : pack.pictures().format(number, this.shadow);
			boolean never = this.program.last() || Formats.wholeNumbers(format);
			plan.withColorTargetState(slot, new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_ALL));
			formats.add(format);
			mixing.add(new ColorTargetState(never ? Optional.empty() : pack.programs().blending.of(this.name(), number, this.shadow, usual), ColorTargetState.WRITE_ALL));
		}
		if (this.depth >= 0) plan.withDepthStencilState(nearIsZero(original.getDepthStencilState()));
		RenderPipeline description = plan.build();
		for (int slot = 0; slot < mixing.size(); slot++) if (mixing.get(slot) == null) mixing.set(slot, description.getColorTargetStates().get(slot));
		description.colorTargetStates = Collections.unmodifiableList(mixing);

		// (a program may read more pictures than Metal has room for ways to read them: those that never change are built in)
		Map<String, GpuSampler> fixed = new HashMap<>();
		for (Input input : this.inputs) if (input.how() != null) fixed.put(input.inShader(), input.how());
		boolean loose = !this.drawn.isEmpty() && !EXACT.matcher(this.text.pixels()).find();
		CompiledRenderPipeline made = new PackLink(loose, fixed, pack.feed().extras(this.program, this.text)).during(() -> Passes.compile(pack.device(), description,
			Passes.layout(formats, this.depth >= 0 ? Passes.DEPTH : null), new ScreenShader.Text(this.text.corners(), this.text.pixels())));
		if (made == null) throw new IllegalStateException("Metal refuses the program " + this.text.name());
		return made;
	}

	/** In the game's depth 1 is near and 0 far away; packs know it the other way round. */
	private static DepthStencilState nearIsZero(DepthStencilState theirs) {
		CompareOp turned = switch (theirs.depthTest()) {
			case GREATER_THAN -> CompareOp.LESS_THAN;
			case GREATER_THAN_OR_EQUAL -> CompareOp.LESS_THAN_OR_EQUAL;
			case LESS_THAN -> CompareOp.GREATER_THAN;
			case LESS_THAN_OR_EQUAL -> CompareOp.GREATER_THAN_OR_EQUAL;
			default -> theirs.depthTest();
		};
		return new DepthStencilState(turned, theirs.writeDepth(), -theirs.depthBiasScaleFactor(), -theirs.depthBiasConstant());
	}

	@Override
	public void close() {
		this.pipeline.close();
	}
}
