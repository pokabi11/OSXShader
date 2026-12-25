// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import static org.lwjgl.util.spvc.Spvc.*;

import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import io.github.pokabi11.osxshader.start.CacheFolder;
import io.github.pokabi11.osxshader.start.Fingerprint;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.spvc.Spv;
import org.lwjgl.util.spvc.SpvcMslConstexprSampler;
import org.lwjgl.util.spvc.SpvcMslResourceBinding;

/** Shaders from the form the game compiles them to (SPIR-V) to Metal's language, by the library that comes with the game. */
final class ShaderTranslator {
	enum Stage {
		VERTEX(Spv.SpvExecutionModelVertex), FRAGMENT(Spv.SpvExecutionModelFragment), COMPUTE(Spv.SpvExecutionModelGLCompute);

		private final int model;

		Stage(int model) {
			this.model = model;
		}
	}

	/** Metal source, and the name of the function in it. */
	record Shader(String source, String function) {
	}

	/** Where something the shader knows as (set, binding) is in Metal's three tables; what it doesn't use is 0. fixed: its sampler goes into the source. */
	record Place(int set, int binding, int buffer, int texture, int sampler, @Nullable Fixed fixed) {
		static Place constants(int buffer) {
			return new Place(SPVC_MSL_PUSH_CONSTANT_DESC_SET, SPVC_MSL_PUSH_CONSTANT_BINDING, buffer, 0, 0, null);
		}
	}

	/** A sampler written into the source. lastLevel below 0: all mip levels. */
	record Fixed(boolean smoothSmall, boolean smoothLarge, boolean mips, boolean repeatAcross, boolean repeatDown, boolean compares, int anisotropy, float lastLevel) {
		static Fixed simple(boolean smooth, boolean repeat, boolean compares) {
			return new Fixed(smooth, smooth, false, repeat, repeat, compares, 1, -1);
		}

		static Fixed of(MetalSampler s) {
			return new Fixed(s.getMinFilter() == FilterMode.LINEAR, s.getMagFilter() == FilterMode.LINEAR, s.usesMips(), s.getAddressModeU() == AddressMode.REPEAT,
				s.getAddressModeV() == AddressMode.REPEAT, s.comparison(), Math.max(s.getMaxAnisotropy(), 1), (float) s.lastLevel());
		}

		private SpvcMslConstexprSampler describe(MemoryStack stack) {
			SpvcMslConstexprSampler d = SpvcMslConstexprSampler.calloc(stack);
			spvc_msl_constexpr_sampler_init(d);
			int across = this.repeatAcross ? SPVC_MSL_SAMPLER_ADDRESS_REPEAT : SPVC_MSL_SAMPLER_ADDRESS_CLAMP_TO_EDGE;
			d.min_filter(this.smoothSmall ? SPVC_MSL_SAMPLER_FILTER_LINEAR : SPVC_MSL_SAMPLER_FILTER_NEAREST);
			d.mag_filter(this.smoothLarge ? SPVC_MSL_SAMPLER_FILTER_LINEAR : SPVC_MSL_SAMPLER_FILTER_NEAREST);
			d.mip_filter(this.mips ? SPVC_MSL_SAMPLER_MIP_FILTER_LINEAR : SPVC_MSL_SAMPLER_MIP_FILTER_NONE);
			d.s_address(across).r_address(across);
			d.t_address(this.repeatDown ? SPVC_MSL_SAMPLER_ADDRESS_REPEAT : SPVC_MSL_SAMPLER_ADDRESS_CLAMP_TO_EDGE);
			d.compare_enable(this.compares).compare_func(SPVC_MSL_SAMPLER_COMPARE_FUNC_LESS_EQUAL);
			d.anisotropy_enable(this.anisotropy > 1).max_anisotropy(this.anisotropy);
			if (this.lastLevel >= 0) d.lod_clamp_enable(true).lod_clamp_max(this.lastLevel);
			return d;
		}
	}

	private static final CacheFolder FINISHED = new CacheFolder("metal", 256L << 20);

	private static final Pattern SHARED_THREES = Pattern.compile("(threadgroup )float3( \\w+\\[| \\(&)|(threadgroup (?:spvUnsafeArray<)+)float3(,)");

	private ShaderTranslator() {
	}

	/** newer: the shader needs Metal 3.1 (atomic operations on images). */
	static Shader translate(Stage stage, ByteBuffer spirv, List<Place> places, boolean newer) {
		String name = new Fingerprint(ShaderTranslator.class).add(stage).add(newer).add(places).add(spirv).toString();
		byte[] finished = FINISHED.get(name);
		if (finished != null) {
			String text = new String(finished, StandardCharsets.UTF_8);
			int line = text.indexOf('\n');
			return new Shader(text.substring(line + 1), text.substring(0, line));
		}
		Shader made = run(stage, spirv, places, newer);
		FINISHED.put(name, (made.function + '\n' + made.source).getBytes(StandardCharsets.UTF_8));
		return made;
	}

	private static Shader run(Stage stage, ByteBuffer spirv, List<Place> places, boolean newer) {
		var words = spirv.duplicate().order(ByteOrder.nativeOrder()).asIntBuffer();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			PointerBuffer out = stack.mallocPointer(1);
			if (spvc_context_create(out) != SPVC_SUCCESS) throw new IllegalStateException("No memory to translate a shader");
			long context = out.get(0);
			try {
				check(context, spvc_context_parse_spirv(context, words, words.remaining(), out));
				check(context, spvc_context_create_compiler(context, SPVC_BACKEND_MSL, out.get(0), SPVC_CAPTURE_MODE_TAKE_OWNERSHIP, out));
				long compiler = out.get(0);
				check(context, spvc_compiler_create_compiler_options(compiler, out));
				long options = out.get(0);
				spvc_compiler_options_set_uint(options, SPVC_COMPILER_OPTION_MSL_VERSION, newer ? 30100 : 30000);
				spvc_compiler_options_set_uint(options, SPVC_COMPILER_OPTION_MSL_PLATFORM, SPVC_MSL_PLATFORM_MACOS);
				spvc_compiler_options_set_bool(options, SPVC_COMPILER_OPTION_MSL_TEXTURE_BUFFER_NATIVE, true);
				// (images keep the game's row order: the first row is the lowest)
				spvc_compiler_options_set_bool(options, SPVC_COMPILER_OPTION_FLIP_VERTEX_Y, stage == Stage.VERTEX);
				// (packs rely on it: a variable nobody has set is 0 with the drivers they were made on)
				spvc_compiler_options_set_bool(options, SPVC_COMPILER_OPTION_FORCE_ZERO_INITIALIZED_VARIABLES, true);
				check(context, spvc_compiler_install_compiler_options(compiler, options));
				for (Place place : places) put(context, compiler, stage, place);
				check(context, spvc_compiler_compile(compiler, out));
				return new Shader(stage == Stage.COMPUTE ? tight(MemoryUtil.memUTF8(out.get(0))) : MemoryUtil.memUTF8(out.get(0)), spvc_compiler_get_cleansed_entry_point_name(compiler, "main", stage.model));
			} finally {
				spvc_context_destroy(context);
			}
		}
	}

	/**
	 * Lists of three numbers that the threads of a kernel share, without the gap Metal leaves after each three. Packs count on 32 KB,
	 * all there is, being enough for them as it is elsewhere (Photon).
	 */
	private static String tight(String source) {
		Matcher lists = SHARED_THREES.matcher(source);
		if (!lists.find()) return source;
		// (a whole row is copied by a function that takes only one kind)
		return lists.replaceAll("$1$3packed_float3$2$4").replaceFirst("using namespace metal;\\s", """
			$0
			template<uint N>
			inline void spvArrayCopyFromThreadgroupToStack1(thread float3 (&to)[N], threadgroup const packed_float3 (&from)[N]) {
				for (uint i = 0; i < N; i++) to[i] = float3(from[i]);
			}
			""");
	}

	private static void put(long context, long compiler, Stage stage, Place place) {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			SpvcMslResourceBinding b = SpvcMslResourceBinding.calloc(stack);
			spvc_msl_resource_binding_init(b);
			b.stage(stage.model).desc_set(place.set).binding(place.binding).msl_buffer(place.buffer).msl_texture(place.texture).msl_sampler(place.sampler);
			check(context, spvc_compiler_msl_add_resource_binding(compiler, b));
			if (place.fixed != null) check(context, spvc_compiler_msl_remap_constexpr_sampler_by_binding(compiler, place.set, place.binding, place.fixed.describe(stack)));
		}
	}

	private static void check(long context, int result) {
		if (result != SPVC_SUCCESS) throw new IllegalStateException("A shader could not be translated: " + spvc_context_get_last_error_string(context));
	}
}
