// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.textures.GpuSampler;
import io.github.pokabi11.osxshader.shaders.translate.Translated;
import io.github.pokabi11.osxshader.shaders.library.pack.PassConstants;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * A picture that a program reads. Which one that is, is settled once, when the program is made ready; packs know them by name.
 *
 * @param inShader the name in the translated text
 * @param number which of its kind
 * @param levels it is read with its smaller levels, too
 * @param file for {@link Place#FILE}
 * @param how null if that depends on what is being drawn
 */
record Input(String inShader, Place place, int number, boolean levels, @Nullable Picture file, @Nullable GpuSampler how) {
	enum Place {
		/** Came with the pack, or is one plain colour. */
		FILE,
		COLOUR, DEPTH, SHADOW_COLOUR, SHADOW_DEPTH,
		/** The program draws into it at the same time, and reads how it was before. */
		COLOUR_COPY, DEPTH_COPY, SHADOW_COLOUR_COPY,
		/** Of what is being drawn: its colours, bumps and shine, and the game's light. */
		MATERIAL, BUMPS, SHINE, LIGHT;

		boolean copy() {
			return this == COLOUR_COPY || this == DEPTH_COPY || this == SHADOW_COLOUR_COPY;
		}
	}

	/**
	 * What matters about a program here.
	 *
	 * @param drawn numbers of the colours it draws into
	 * @param depth the one it draws into, or -1
	 */
	record Reader(Program program, boolean screen, boolean shadow, List<Integer> drawn, int depth) {
	}

	private static final Pattern NUMBERED = Pattern.compile("(depthtex|shadowtex|shadowcolor)(\\d?)(HW)?"), COLOUR = Pattern.compile("colortex\\d+|gcolor|gdepth|gnormal|composite|gaux[1-4]");
	private static final Set<String> MATERIAL = Set.of("texture", "gtexture", "tex");

	static Input of(Translated.Sampler sampler, Reader reader, ActivePack pack) {
		String name = sampler.name(), inShader = sampler.inShader();
		PackFiles files = pack.files();
		Samplers samplers = pack.samplers();
		boolean world = !reader.screen;
		// In old packs these stand for the first picture that is bound: the block's in the world, the first colour on the screen.
		if (reader.screen && MATERIAL.contains(name)) name = "colortex0";
		else if (world && name.equals("gcolor")) name = "gtexture";
		boolean colour = COLOUR.matcher(name).matches();
		int buffer = colour ? PassConstants.buffer(name) : 0;

		PackFiles.Made theirs = files.instead(reader.program.name(), sampler.name(), sampler.type().contains("3D"));
		// (one that stands in for a colour does so until something is drawn there)
		if (theirs != null && !(colour && pack.programs().drawnBefore(reader.program).contains(buffer))) return file(inShader, theirs);

		if (colour) {
			boolean levels = reader.program.constants().mipmapped().contains(buffer);
			if (world && !reader.shadow && reader.drawn.contains(buffer))
				return new Input(inShader, Place.COLOUR_COPY, buffer, false, null, samplers.smooth);
			return new Input(inShader, Place.COLOUR, buffer, levels, null, levels ? samplers.smoothLevels : samplers.smooth);
		}
		Matcher numbered = NUMBERED.matcher(name.equals("shadow") || name.equals("watershadow") ? "shadowtex0" : name);
		if (numbered.matches()) {
			int number = numbered.group(2).isEmpty() ? 0 : Integer.parseInt(numbered.group(2));
			switch (numbered.group(1)) {
				case "depthtex" -> {
					if (number > 2) break;
					if (!world || reader.shadow || number != reader.depth) return new Input(inShader, Place.DEPTH, number, false, null, samplers.exact);
					return new Input(inShader, Place.DEPTH_COPY, number, false, null, samplers.exact);
				}
				case "shadowtex" -> {
					if (number > 1) break;
					// (while the first is being drawn nobody can read it)
					return new Input(inShader, Place.SHADOW_DEPTH, world && reader.shadow ? 1 : number, false, null, sampler.compares() ? samplers.comparing : samplers.exact);
				}
				default -> {
					if (number > 7) break;
					if (world && reader.shadow) return file(inShader, files.black);
					var wish = pack.pictures().shadowWish(number);
					Place place = reader.shadow && reader.drawn.contains(number) ? Place.SHADOW_COLOUR_COPY : Place.SHADOW_COLOUR;
					return new Input(inShader, place, number, false, null, wish.sharp() ? samplers.exact : samplers.smoothLevels);
				}
			}
		}
		if (name.equals("noisetex")) return file(inShader, files.noise);
		if (name.equals("normals")) return world ? new Input(inShader, Place.BUMPS, 0, false, null, null) : file(inShader, files.even);
		if (name.equals("specular")) return world ? new Input(inShader, Place.SHINE, 0, false, null, null) : file(inShader, files.black);
		if (world && MATERIAL.contains(name)) return new Input(inShader, Place.MATERIAL, 0, false, null, null);
		if (world && name.equals("lightmap")) return new Input(inShader, Place.LIGHT, 0, false, null, null);
		// (another mod's, which isn't there: nothing, or as far away as can be)
		return file(inShader, name.toLowerCase(java.util.Locale.ROOT).contains("depth") || name.equals("lightmap") ? files.white : files.black);
	}

	private static Input file(String inShader, PackFiles.Made made) {
		return new Input(inShader, Place.FILE, 0, false, made.picture(), made.how());
	}
}
