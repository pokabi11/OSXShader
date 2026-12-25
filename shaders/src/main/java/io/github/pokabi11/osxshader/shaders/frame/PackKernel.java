// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import static org.lwjgl.util.shaderc.Shaderc.*;

import io.github.pokabi11.osxshader.metal.backend.Compute;
import io.github.pokabi11.osxshader.metal.backend.PackLink;
import io.github.pokabi11.osxshader.metal.backend.Resources;
import io.github.pokabi11.osxshader.shaders.translate.Translated;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** A compute program of a pack, ready to run. */
final class PackKernel implements AutoCloseable {
	private static final Pattern NUMBER = Pattern.compile("\\d+(\\.\\d*)?|\\.\\d+");

	private final Compute.Kernel kernel;
	private final List<PackLink.Extra> extras;
	private final int groupX, groupY, groupZ;
	final Program program;
	final List<Input> inputs;
	final Block block;
	/** The memory for that, to be filled in before it runs. */
	final ByteBuffer values;

	PackKernel(Program program, List<Input> inputs, Block block, List<Compute.Sampler> samplers, List<PackLink.Extra> extras) {
		Translated text = program.text();
		ByteBuffer spirv = compile(text);
		try {
			this.kernel = Compute.kernel(spirv, samplers, extras, true);
		} catch (IllegalStateException e) {
			throw new IllegalStateException(text.name() + ": " + e.getMessage(), e);
		} finally {
			MemoryUtil.memFree(spirv);
		}
		this.program = program;
		this.inputs = inputs;
		this.block = block;
		this.extras = extras;
		this.values = BufferUtils.createByteBuffer(text.values().size());
		this.groupX = text.group().get(0);
		this.groupY = text.group().get(1);
		this.groupZ = text.group().get(2);
	}

	/** The program's text as SPIR-V, by the compiler the game uses for its own. The caller frees it. */
	private static ByteBuffer compile(Translated program) {
		long compiler = shaderc_compiler_initialize(), options = shaderc_compile_options_initialize(), result = 0;
		// (as a buffer: a text on LWJGL's stack has no room for a whole program)
		ByteBuffer text = MemoryUtil.memUTF8(program.corners(), false);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, shaderc_env_version_vulkan_1_2);
			shaderc_compile_options_set_optimization_level(options, shaderc_optimization_level_performance);
			result = shaderc_compile_into_spv(compiler, text, shaderc_compute_shader, stack.UTF8(program.name()), stack.UTF8("main"), options);
			if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success)
				throw new IllegalStateException(program.name() + ": " + shaderc_result_get_error_message(result));
			ByteBuffer made = shaderc_result_get_bytes(result);
			return MemoryUtil.memAlloc(made.remaining()).put(made).flip();
		} finally {
			MemoryUtil.memFree(text);
			if (result != 0) shaderc_result_release(result);
			shaderc_compile_options_release(options);
			shaderc_compiler_release(compiler);
		}
	}

	/** Runs it for a frame of this size. textures: Metal's, one for each of its samplers. */
	void run(long[] textures, int width, int height) {
		Compute compute = Compute.begin();
		compute.use(this.kernel);
		if (this.values.hasRemaining()) compute.bytes(0, this.values);
		for (int i = 0; i < textures.length; i++) compute.texture(i, textures[i]);
		for (PackLink.Extra extra : this.extras) {
			long now = extra.current().getAsLong();
			if (now == 0) continue;
			if (extra.kind() == PackLink.Kind.BUFFER) compute.buffer(extra.slot(), now);
			else compute.texture(extra.slot(), now);
		}
		String count = this.program.constants().text("workGroups"), share = this.program.constants().text("workGroupsRender");
		if (count != null) {
			float[] n = numbers(count);
			compute.groups((int) n[0], (int) n[1], (int) n[2], this.groupX, this.groupY, this.groupZ);
		} else {
			// (a part of the picture, or by default all of it)
			float[] n = share == null ? new float[] {1, 1, 1} : numbers(share);
			compute.groups(groups(width * n[0], this.groupX), groups(height * n[1], this.groupY), 1, this.groupX, this.groupY, this.groupZ);
		}
	}

	private static int groups(float pixels, int size) {
		return Math.ceilDiv((int) Math.ceil(pixels), size);
	}

	/** The three numbers of "ivec3(8, 4, 1)" or "vec2(0.5)": one alone counts for all, missing ones are 1. */
	private static float[] numbers(String constructor) {
		float[] three = {1, 1, 1};
		Matcher number = NUMBER.matcher(constructor.substring(constructor.indexOf('(')));
		int found = 0;
		while (found < 3 && number.find()) three[found++] = Float.parseFloat(number.group());
		if (found == 1) three[1] = three[2] = three[0];
		return three;
	}

	@Override
	public void close() {
		Resources.release(this.kernel.handle());
	}
}
