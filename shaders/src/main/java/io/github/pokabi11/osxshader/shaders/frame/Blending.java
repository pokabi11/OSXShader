// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import io.github.pokabi11.osxshader.shaders.library.pack.PackProperties;
import io.github.pokabi11.osxshader.shaders.library.pack.PassConstants;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * How a pack wants the output of its programs mixed with what is already there: blend.PROGRAM for all of it, blend.PROGRAM.BUFFER for
 * one buffer, each "off" or four factors (colour new and old, transparency new and old).
 */
final class Blending {
	private static final int ALL = -1, SHADOW = 1000;

	private record Output(String program, int buffer) {
	}

	private final Map<Output, Optional<BlendFunction>> wishes = new HashMap<>();

	Blending(PackProperties properties) {
		properties.values().forEach((name, value) -> {
			String[] parts = name.split("\\.");
			if (!parts[0].equals("blend") || parts.length < 2 || parts.length > 3) return;
			int buffer = parts.length == 2 ? ALL : parts[2].startsWith("shadowcolor") ? SHADOW + number(parts[2].substring("shadowcolor".length())) : PassConstants.buffer(parts[2]);
			try {
				this.wishes.put(new Output(parts[1], buffer), function(value.strip()));
			} catch (IllegalArgumentException unknown) {
				// (not a wish anyone can follow: as if it weren't there)
			}
		});
	}

	private static int number(String text) {
		return text.isEmpty() ? 0 : Integer.parseInt(text);
	}

	private static Optional<BlendFunction> function(String text) {
		if (text.equalsIgnoreCase("off")) return Optional.empty();
		BlendFactor[] f = Arrays.stream(text.toUpperCase(Locale.ROOT).split("\\s+")).map(word -> BlendFactor.valueOf(word.replaceFirst("^GL_", ""))).toArray(BlendFactor[]::new);
		if (f.length != 4) throw new IllegalArgumentException(text);
		return Optional.of(new BlendFunction(f[0], f[1], f[2], f[3]));
	}

	Optional<BlendFunction> of(String program, int buffer, boolean shadow, Optional<BlendFunction> otherwise) {
		Optional<BlendFunction> all = this.wishes.getOrDefault(new Output(program, ALL), otherwise);
		return this.wishes.getOrDefault(new Output(program, shadow ? SHADOW + buffer : buffer), all);
	}
}
