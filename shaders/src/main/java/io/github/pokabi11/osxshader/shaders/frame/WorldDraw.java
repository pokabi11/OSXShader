// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import io.github.pokabi11.osxshader.shaders.translate.GameDraws;
import io.github.pokabi11.osxshader.shaders.library.pack.AlphaTest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One of the game's ways to draw something in the world, and which of a pack's programs does it instead.
 *
 * @param hand it is in the player's hand
 * @param shadow it is drawn into the shadow map
 * @param chest it is a chest, a sign or another block that the game draws like a mob
 */
record WorldDraw(RenderPipeline original, boolean hand, boolean shadow, boolean chest) {
	private record Rule(Pattern what, String program, String stage) {
	}

	/** By the name of the game's pipeline, with marks for what isn't in it. The first that fits counts. */
	private static final List<Rule> RULES = List.of(
		rule("(terrain|wireframe).*translucent|translucent.*(terrain|wireframe)", "water", "TERRAIN_TRANSLUCENT"),
		rule("(terrain|wireframe).*cutout|cutout.*(terrain|wireframe)", "terrain", "TERRAIN_CUTOUT"),
		rule("terrain|wireframe", "terrain", "TERRAIN_SOLID"),
		rule("/stars ", "skybasic", "STARS"),
		rule("/sky_disc ", "skybasic", "SKY"),
		rule("/sunrise_sunset ", "skybasic", "SUNSET"),
		rule("end_sky", "skytextured", "CUSTOM_SKY"),
		rule("celestial", "skytextured", "SUN"),
		rule("cloud", "clouds", "CLOUDS"),
		rule("weather", "weather", "RAIN_SNOW"),
		rule("particle.*translucent|translucent.*particle", "particles_translucent", "PARTICLES"),
		rule("particle", "particles", "PARTICLES"),
		rule("/entity_eyes ", "spidereyes", "ENTITIES"),
		rule("lightning|additive_visual_effect", "lightning", "ENTITIES"),
		rule("lines|secondary_block_outline", "line", "OUTLINE"),
		rule("/block_translucent ", "block_translucent", "BLOCK_ENTITIES"),
		rule("beacon", "beaconbeam", "BLOCK_ENTITIES"),
		rule("#glint", "armor_glint", "ENTITIES"),
		rule("leash|water_mask", "basic", "ENTITIES"),
		rule("^(?!.*outline).*block", "block", "BLOCK_ENTITIES"),
		rule("outline|debug", "basic", "OUTLINE"),
		rule("crumbling", "damagedblock", "DESTROY"),
		rule("text|world_border", "textured", "WORLD_BORDER"),
		rule("end_portal|end_gateway|#chest", "block", "BLOCK_ENTITIES"),
		rule("^(?!.*#shines).*translucent", "entities_translucent", "ENTITIES"),
		rule("", "entities", "ENTITIES"));

	/** Which program does the work of one that a pack doesn't have. */
	static final Map<String, String> INSTEAD = pairs("terrain textured_lit, damagedblock terrain, water terrain, block terrain, block_translucent block, "
		+ "particles textured_lit, particles_translucent particles, spidereyes textured, lightning entities, line basic, entities textured_lit, "
		+ "entities_glowing entities, entities_translucent entities, hand textured_lit, hand_water hand, armor_glint textured, textured_lit textured, "
		+ "weather textured_lit, clouds textured, skytextured textured, skybasic basic, textured basic, beaconbeam textured");

	/** The game's shaders that leave out see-through pixels without saying so in the pipeline. */
	private static final Set<String> LEAVE_OUT = Set.of("core/particle", "core/text", "core/glint", "core/rendertype_crumbling");
	private static final float SEE_THROUGH = 0.1f;

	private static Rule rule(String what, String program, String stage) {
		return new Rule(Pattern.compile(what), program, stage);
	}

	private static Map<String, String> pairs(String text) {
		Map<String, String> pairs = new HashMap<>();
		for (String pair : text.split(", ")) pairs.put("gbuffers_" + pair.split(" ")[0], "gbuffers_" + pair.split(" ")[1]);
		return Map.copyOf(pairs);
	}

	private String shader(ShaderType type) {
		var shader = this.original.getShaders().get(type);
		return shader == null ? "" : shader.getPath();
	}

	private boolean glint() {
		return this.shader(ShaderType.VERTEX).equals("core/glint");
	}

	private Rule rule() {
		String what = "/" + this.original.getLocation().getPath() + " " + (this.glint() ? "#glint" : "") + (this.chest ? "#chest" : "")
			+ (this.original.getShaderDefines().flags().contains("EMISSIVE") ? "#shines" : "");
		return RULES.stream().filter(rule -> rule.what.matcher(what).find()).findFirst().orElseThrow();
	}

	private boolean translucent() {
		return this.original.getLocation().getPath().contains("translucent");
	}

	String program() {
		if (this.shadow) return "shadow";
		if (this.hand && !this.glint()) return this.translucent() ? "gbuffers_hand_water" : "gbuffers_hand";
		return "gbuffers_" + this.rule().program;
	}

	/** For renderStage. */
	int stage() {
		return PackMacros.stage(this.hand ? this.translucent() ? "HAND_TRANSLUCENT" : "HAND_SOLID" : this.rule().stage);
	}

	/** The hand is not in the depth of the world until everything is drawn, except what is seen through. */
	int depth() {
		return this.hand && !this.program().equals("gbuffers_hand_water") ? 1 : 0;
	}

	/** Holds the water out of boats: only depth. */
	boolean keepsWaterOut() {
		return GameDraws.keepsWaterOut(this.original);
	}

	/**
	 * Which pixels are left out unless the pack says otherwise. None where the game doesn't do it either: a chip that knows this can
	 * skip what is hidden behind.
	 */
	AlphaTest leftOut() {
		String cutout = this.original.getShaderDefines().values().get("ALPHA_CUTOUT");
		if (cutout != null) return AlphaTest.above(Float.parseFloat(cutout));
		boolean blended = !this.original.getColorTargetStates().isEmpty() && this.original.getColorTargetStates().getFirst() != null
			&& this.original.getColorTargetStates().getFirst().blendFunction().isPresent();
		return blended || LEAVE_OUT.contains(this.shader(ShaderType.FRAGMENT)) ? AlphaTest.above(SEE_THROUGH) : AlphaTest.OFF;
	}
}
