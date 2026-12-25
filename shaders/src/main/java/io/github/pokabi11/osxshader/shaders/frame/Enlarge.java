// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.pokabi11.osxshader.shaders.library.WorldSize;
import java.util.Locale;
import java.util.OptionalDouble;
import org.jspecify.annotations.Nullable;

/** Brings a world that was drawn smaller ("World Resolution") to the size of the window. For Apple's way to do it see Upscaler. */
public final class Enlarge implements AutoCloseable {
	/** Pixels stay blocks with clean edges: only where two of them meet is there a mixed pixel. One look at the picture for each pixel. */
	private static final String BLOCKS = """
			vec2 size = vec2(textureSize(Small, 0)), at = uv * size, border = floor(at + 0.5);
			at = border + clamp((at - border) / max(fwidth(at), vec2(0.0001)), -0.5, 0.5);
			colour = vec4(texture(Small, at / size).rgb, 1.0);
		""";
	/**
	 * A smooth curve through 4 x 4 pixels (Catmull and Rom), never lighter or darker than the four around the place. Then sharper
	 * by SHARPER times what sets it apart from a plain blend, less where the picture has strong edges anyway.
	 */
	private static final String CURVE = """
			ivec2 last = textureSize(Small, 0) - 1;
			vec2 at = uv * vec2(last + 1) - 0.5, t = fract(at);
			ivec2 first = ivec2(floor(at)) - 1;
			mat4x2 weight = mat4x2(t * (t * (1.0 - 0.5 * t) - 0.5), 1.0 + t * t * (1.5 * t - 2.5), t * (0.5 + t * (2.0 - 1.5 * t)), 0.5 * t * t * (t - 1.0));
			vec3 curve = vec3(0.0), plain = vec3(0.0), darkest = vec3(1e9), lightest = vec3(-1e9);
			for (int y = 0; y < 4; y++) {
				for (int x = 0; x < 4; x++) {
					vec3 pixel = texelFetch(Small, clamp(first + ivec2(x, y), ivec2(0), last), 0).rgb;
					curve += pixel * weight[x].x * weight[y].y;
					if (x % 3 == 0 || y % 3 == 0) continue;
					plain += pixel * (x == 1 ? 1.0 - t.x : t.x) * (y == 1 ? 1.0 - t.y : t.y);
					darkest = min(darkest, pixel);
					lightest = max(lightest, pixel);
				}
			}
			curve = clamp(curve, darkest, lightest);
			float edge = clamp(dot(lightest - darkest, vec3(2.0 / 3.0)), 0.0, 1.0);
			colour = vec4(clamp(curve + SHARPER * (1.0 - edge) * (curve - plain), 0.0, 1.0), 1.0);
		""";

	private final GpuDevice device;
	private final boolean fast = WorldSize.fast();
	private final float sharper = WorldSize.sharpening();
	private final GpuFormat format, depth;
	private final GpuSampler sampler;
	private final ScreenShader shader;

	/** As chosen in the settings now; depth: if the picture it draws into has one. */
	public Enlarge(GpuDevice device, GpuFormat format, @Nullable GpuFormat depth) {
		this.device = device;
		this.format = format;
		this.depth = depth;
		FilterMode filter = this.fast ? FilterMode.LINEAR : FilterMode.NEAREST;
		this.sampler = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, filter, filter, 1, OptionalDouble.of(0));
		String number = String.format(Locale.ROOT, "%.3f", this.sharper);
		this.shader = new ScreenShader(device, this.fast ? "enlarge_blocks" : "enlarge_" + number, format, depth, this.fast ? BLOCKS : CURVE.replace("SHARPER", number), "Small");
	}

	/** The one there is, or a new one if the settings or the format have changed. */
	public static Enlarge fitting(@Nullable Enlarge old, GpuDevice device, GpuFormat format, @Nullable GpuFormat depth) {
		if (old != null && old.fast == WorldSize.fast() && old.sharper == WorldSize.sharpening() && old.format == format && old.depth == depth) return old;
		if (old != null) old.close();
		return new Enlarge(device, format, depth);
	}

	/** The depth is only cleared, as the game does it: what comes next draws with it, and can then go on in the same pass. */
	public void run(GpuTextureView small, GpuTextureView full, @Nullable GpuTextureView fullDepth) {
		var into = Passes.builder(() -> "OSXShader render-scale upscale").withColorAttachment(full);
		if (fullDepth != null) into.withDepthAttachment(fullDepth, OptionalDouble.of(0));
		RenderPassDescriptor pass = into.build();
		this.shader.draw(pass, this.sampler, small);
	}

	@Override
	public void close() {
		this.shader.close();
		this.sampler.close();
	}
}
