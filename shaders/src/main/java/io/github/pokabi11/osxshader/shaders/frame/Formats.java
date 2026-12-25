// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.GpuFormat;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Picture formats by the names packs use, which are OpenGL's. Metal has none with three channels: those get a fourth. */
final class Formats {
	private static final Pattern PLAIN = Pattern.compile("(R|RG|RGB|RGBA)(8|16|32)(F|I|UI|_SNORM)?");
	private static final Map<String, String> KINDS = Map.of("F", "FLOAT", "I", "SINT", "UI", "UINT", "_SNORM", "SNORM", "", "UNORM");
	/** Those with an uneven number of bits, and old small ones, which get the next larger. */
	private static final Map<String, GpuFormat> OTHERS = Map.ofEntries(
		Map.entry("R11F_G11F_B10F", GpuFormat.RG11B10_FLOAT), Map.entry("RG11B10F", GpuFormat.RG11B10_FLOAT),
		Map.entry("RGB10_A2", GpuFormat.RGB10A2_UNORM), Map.entry("RGB10_A2UI", GpuFormat.RGB10A2_UINT),
		Map.entry("R3_G3_B2", GpuFormat.RGBA8_UNORM), Map.entry("RGB4", GpuFormat.RGBA8_UNORM), Map.entry("RGB5", GpuFormat.RGBA8_UNORM),
		Map.entry("RGB5_A1", GpuFormat.RGBA8_UNORM), Map.entry("RGBA2", GpuFormat.RGBA8_UNORM), Map.entry("RGBA4", GpuFormat.RGBA8_UNORM),
		Map.entry("RGB12", GpuFormat.RGBA16_UNORM), Map.entry("RGBA12", GpuFormat.RGBA16_UNORM));

	private Formats() {
	}

	static GpuFormat of(String name) {
		String wanted = name.strip().toUpperCase(Locale.ROOT);
		GpuFormat other = OTHERS.get(wanted);
		if (other != null) return other;
		Matcher plain = PLAIN.matcher(wanted);
		if (!plain.matches()) throw new UnsupportedOperationException("There is no picture format " + name);
		String channels = plain.group(1).equals("RGB") ? "RGBA" : plain.group(1), kind = plain.group(3) == null ? "" : plain.group(3);
		// (32 bits only exist as floats and whole numbers)
		return GpuFormat.valueOf(channels + plain.group(2) + "_" + (kind.isEmpty() && plain.group(2).equals("32") ? "FLOAT" : KINDS.get(kind)));
	}

	static boolean wholeNumbers(GpuFormat format) {
		return format.name().endsWith("INT");
	}
}
