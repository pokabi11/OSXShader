// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;


import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import net.minecraft.SharedConstants;

/**
 * What a pack's code can ask with #ifdef: which game this is, and what the mod that draws it can do. Packs know Iris, so its names and
 * numbers are used, and only for what really works here.
 */
public final class PackMacros {
	/** What is being drawn, for renderStage. The numbers are the places in this list, as with OptiFine and Iris. */
	private static final List<String> STAGES = List.of(("NONE SKY SUNSET CUSTOM_SKY SUN MOON STARS VOID TERRAIN_SOLID TERRAIN_CUTOUT_MIPPED TERRAIN_CUTOUT ENTITIES "
		+ "BLOCK_ENTITIES DESTROY OUTLINE DEBUG HAND_SOLID TERRAIN_TRANSLUCENT TRIPWIRE PARTICLES CLOUDS RAIN_SNOW WORLD_BORDER HAND_TRANSLUCENT").split(" "));
	/** Features of Iris. Not there: glowing blocks in at_midBlock.w, separate samplers for shadows, and the slow appearing of chunks. */
	private static final List<String> FEATURES = List.of("CUSTOM_IMAGES", "COMPUTE_SHADERS", "SSBO", "ENTITY_TRANSLUCENT", "HIGHER_SHADOWCOLOR");
	private static final Pattern NUMBER = Pattern.compile("\\d+");

	private PackMacros() {
	}

	public static int stage(String name) {
		int stage = STAGES.indexOf(name);
		if (stage < 0) throw new IllegalArgumentException("No such stage: " + name);
		return stage;
	}

	public static Map<String, String> all() {
		Map<String, String> all = new LinkedHashMap<>();
		all.put("MC_VERSION", version(SharedConstants.getCurrentVersion().name()));
		all.put("MC_GL_VERSION", "330");
		all.put("MC_GLSL_VERSION", "330");
		all.put("MC_OS_MAC", "");
		all.put("MC_HAND_DEPTH", "0.125");
		all.put("MC_NORMAL_MAP", "");
		all.put("MC_SPECULAR_MAP", "");
		all.put("MC_RENDER_QUALITY", "1.0");
		all.put("MC_SHADOW_QUALITY", "1.0");
		all.put("IS_IRIS", "");
		all.put("IRIS_VERSION", "10800");
		for (String feature : FEATURES) all.put("IRIS_FEATURE_" + feature, "");
		numbered(all, "MC_RENDER_STAGE_", STAGES);
		numbered(all, "CAT_", BiomeNumbers.KINDS);
		numbered(all, "PPT_", BiomeNumbers.WEATHER);
		numbered(all, "BIOME_", BiomeNumbers.GAMES);
		return Collections.unmodifiableMap(all);
	}

	private static void numbered(Map<String, String> all, String kind, List<String> names) {
		for (int i = 0; i < names.size(); i++) all.put(kind + names.get(i), Integer.toString(i));
	}

	/** 26.4.1 is 260401. */
	static String version(String name) {
		int[] parts = NUMBER.matcher(name).results().map(MatchResult::group).limit(3).mapToInt(Integer::parseInt).toArray();
		int number = 0;
		for (int i = 0; i < 3; i++) number = number * 100 + (i < parts.length ? parts[i] : 0);
		return Integer.toString(number);
	}
}
