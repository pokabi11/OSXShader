// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import io.github.pokabi11.osxshader.metal.backend.Resources;
import java.util.EnumMap;
import java.util.Map;

/** Makes the smaller levels of a picture: each half as large as the one before, down to a single pixel. */
final class Mips implements AutoCloseable {
	/**
	 * Every new pixel is the exact average of what it covers. That is more than two by two pixels where the size is odd; Metal's own
	 * command would leave out the last row there, and a pack that measures the brightness of the picture in its smallest level
	 * would see the middle only.
	 */
	private static final String AVERAGE = """
			ivec2 size = textureSize(Large, 0), smaller = max(size / 2, ivec2(1));
			vec2 cover = vec2(size) / vec2(smaller), from = floor(gl_FragCoord.xy) * cover;
			vec4 sum = vec4(0.0);
			float all = 0.0;
			for (int i = 0; i < 16; i++) {
				vec2 texel = floor(from) + vec2(i & 3, i >> 2);
				vec2 part = max(min(texel + 1.0, from + cover) - max(texel, from), 0.0);
				float share = part.x * part.y;
				if (share < 0.001) continue;
				sum += texelFetch(Large, ivec2(texel), 0) * share;
				all += share;
			}
			colour = sum / all;
		""";
	/** Metal's command is a little faster. The row it leaves out only shows in pictures as small as this. */
	private static final int SMALL = 16;

	private final GpuDevice device;
	private final Samplers samplers;
	private final Map<GpuFormat, ScreenShader> average = new EnumMap<>(GpuFormat.class), copy = new EnumMap<>(GpuFormat.class);

	Mips(GpuDevice device, Samplers samplers) {
		this.device = device;
		this.samplers = samplers;
	}

	/** Does the slow part for pictures of this format, before they are needed. */
	private ScreenShader average(GpuFormat format) {
		return this.average.computeIfAbsent(format, f -> new ScreenShader(this.device, "average", f, null, AVERAGE, "Large"));
	}

	void expect(GpuFormat format) {
		if (!Formats.wholeNumbers(format)) this.average(format);
	}

	/** Unless they fit already. */
	void make(Picture picture) {
		int levels = picture.texture.getMipLevels();
		GpuFormat format = picture.texture.getFormat();
		if (picture.levelsFit || levels == 1 || Formats.wholeNumbers(format)) return;
		picture.levelsFit = true;
		int next = 1;
		// (Metal's command can't do 32 bits on every chip)
		if (!format.name().contains("32")) {
			Resources.makeMips(picture.texture);
			while (next < levels && !losesRow(picture.texture.getWidth(next - 1), picture.texture.getHeight(next - 1))) next++;
		}
		for (int level = next; level < levels; level++)
			this.average(format).draw(Passes.builder(() -> "Shader pack smaller level").withColorAttachment(picture.level(level)).build(), this.samplers.exact, picture.level(level - 1));
	}

	private static boolean losesRow(int width, int height) {
		return Math.min(width, height) < SMALL && (width > 1 && width % 2 == 1 || height > 1 && height % 2 == 1);
	}

	/** Draws one picture over another of the same format, whatever their sizes. */
	void stretch(Picture from, Picture to) {
		GpuFormat format = to.texture.getFormat();
		if (Formats.wholeNumbers(format)) return;
		this.copy.computeIfAbsent(format, f -> new ScreenShader(this.device, "copy", f, null, "\tcolour = textureLod(From, uv, 0.0);\n", "From"))
			.draw(Passes.builder(() -> "Shader pack history to new size").withColorAttachment(to.level(0)).build(), this.samplers.smooth, from.level(0));
		to.levelsFit = false;
	}

	@Override
	public void close() {
		this.average.values().forEach(ScreenShader::close);
		this.copy.values().forEach(ScreenShader::close);
		this.average.clear();
		this.copy.clear();
	}
}
