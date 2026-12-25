// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.GpuFormat;
import java.util.EnumMap;
import java.util.Map;
import java.util.Scanner;

/** The numbers Metal has for the game's formats: as pixels of a texture (MTLPixelFormat) and as vertex input (MTLVertexFormat). */
final class Formats {
	private static final Map<GpuFormat, Integer> PIXELS = new EnumMap<>(GpuFormat.class), INPUTS = new EnumMap<>(GpuFormat.class);

	/** The game's name, the pixel number, the vertex number; - where Metal has none. Apple's chips have no 24-bit depth: 32-bit instead. */
	private static final String TABLE = """
		R8_UNORM 10 47      R8_SNORM 12 48      R8_UINT 13 45       R8_SINT 14 46
		RG8_UNORM 30 7      RG8_SNORM 32 10     RG8_UINT 33 1       RG8_SINT 34 4
		RGB8_UNORM - 8      RGB8_SNORM - 11     RGB8_UINT - 2       RGB8_SINT - 5
		RGBA8_UNORM 70 9    RGBA8_SNORM 72 12   RGBA8_UINT 73 3     RGBA8_SINT 74 6
		R16_UNORM 20 51     R16_SNORM 22 52     R16_UINT 23 49      R16_SINT 24 50      R16_FLOAT 25 53
		RG16_UNORM 60 19    RG16_SNORM 62 22    RG16_UINT 63 13     RG16_SINT 64 16     RG16_FLOAT 65 25
		RGB16_UNORM - 20    RGB16_SNORM - 23    RGB16_UINT - 14     RGB16_SINT - 17     RGB16_FLOAT - 26
		RGBA16_UNORM 110 21 RGBA16_SNORM 112 24 RGBA16_UINT 113 15  RGBA16_SINT 114 18  RGBA16_FLOAT 115 27
		R32_UINT 53 36      R32_SINT 54 32      R32_FLOAT 55 28
		RG32_UINT 103 37    RG32_SINT 104 33    RG32_FLOAT 105 29
		RGB32_UINT - 38     RGB32_SINT - 34     RGB32_FLOAT - 30
		RGBA32_UINT 123 39  RGBA32_SINT 124 35  RGBA32_FLOAT 125 31
		RGB10A2_UNORM 90 41 RGB10A2_UINT 91 -   RG11B10_FLOAT 92 54
		D16_UNORM 250 -     D32_FLOAT 252 -     S8_UINT 253 -
		D32_FLOAT_S8_UINT 260 -                 D24_UNORM_S8_UINT 260 -
		""";

	static {
		try (Scanner table = new Scanner(TABLE)) {
			while (table.hasNext()) {
				GpuFormat format = GpuFormat.valueOf(table.next());
				note(PIXELS, format, table.next());
				note(INPUTS, format, table.next());
			}
		}
	}

	private Formats() {
	}

	private static void note(Map<GpuFormat, Integer> numbers, GpuFormat format, String number) {
		if (!number.equals("-")) numbers.put(format, Integer.valueOf(number));
	}

	static int pixels(GpuFormat format) {
		return find(PIXELS, format, "textures");
	}

	static int input(GpuFormat format) {
		return find(INPUTS, format, "vertices");
	}

	private static int find(Map<GpuFormat, Integer> numbers, GpuFormat format, String use) {
		Integer number = numbers.get(format);
		if (number == null) throw new IllegalArgumentException("Metal has no " + format + " for " + use);
		return number;
	}
}
