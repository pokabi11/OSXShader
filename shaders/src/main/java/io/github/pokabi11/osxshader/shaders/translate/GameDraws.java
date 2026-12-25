// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import io.github.pokabi11.osxshader.shaders.chunk.PackChunks;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What the game hands to its own programs when it draws something in the world, in the words of a shader pack. It follows from the
 * game's vertex shaders (assets/minecraft/shaders/core): what they read is what is there.
 */
public final class GameDraws {
	/** Drawn in one colour, without a picture, light or a side that faces somewhere. */
	private static final Set<String> PLAIN = Set.of("rendertype_lines", "position_color", "debug_point", "rendertype_lightning", "rendertype_outline", "rendertype_leash", "rendertype_water_mask");
	/** Have no light either; to the others without one, such as the sun, full light is given. */
	private static final Set<String> NO_LIGHT = Set.of("world_border", "rendertype_end_portal");
	private static final String TOWARDS_US = "vec4(0.0, 0.0, 1.0, 1.0)";

	private static final String FRAME = """
		layout(std140) uniform Globals { ivec3 osx_eyeBlock; float osx_glint; vec3 osx_eyeInBlock; float osx_time; vec2 osx_screen; int osx_blur; int osx_rgss; };
		""", CAMERA = """
		layout(std140) uniform Projection { mat4 osx_Lens; };
		// The game has 1 near and 0 far away. In OpenGL it is -1 near and 1 far away.
		mat4 osx_lens(float depth) {
			mat4 lens = osx_Lens;
			for (int i = 0; i < 4; i++) lens[i].z = (lens[i].w - 2.0 * lens[i].z) * depth;
			return lens;
		}
		""", THING = """
		layout(std140) uniform DynamicTransforms { mat4 osx_Look; mat4 osx_OnPicture; vec4 osx_tint; vec3 osx_moved; };
		""", CHUNKS = """
		layout(std140) uniform TerrainUniform { mat4 osx_Look; ivec2 osx_sheet; };
		""", CHUNK = """
		layout(std140) uniform ChunkSection { ivec3 ChunkPosition; float osx_shown; };
		""";

	/** A line is a strip of a certain width on the screen. Where a corner of it is has to be known in the world: from there the pack takes over. */
	private static final String LINE = """
		vec3 osx_lineCorner() {
			mat4 toScreen = osx_Lens * mat4(mat3(255.0 / 256.0)) * osx_Look;
			vec4 here = toScreen * vec4(Position, 1.0), there = toScreen * vec4(Position + Normal.xyz, 1.0);
			vec2 along = (there.xy / there.w - here.xy / here.w) * osx_screen;
			vec2 aside = vec2(-along.y, along.x) / max(length(along), 1e-6) * LineWidth / osx_screen;
			if (aside.x < 0.0) aside = -aside;
			here.xy += (gl_VertexIndex % 2 == 0 ? aside : -aside) * here.w;
			vec4 inWorld = inverse(osx_Lens * osx_Look) * here;
			return inWorld.xyz / inWorld.w;
		}
		""";

	/** The game has three small numbers for each side of a cloud: the field it is in, and which side, with marks. */
	private static final String CLOUD = """
		layout(std140) uniform CloudInfo { vec4 osx_cloudTint; vec3 osx_cloudsAt; vec3 osx_cloudSize; };
		uniform isamplerBuffer CloudFaces;
		struct osx_Cloud { vec3 place; vec3 normal; vec4 colour; };
		osx_Cloud osx_cloudCorner() {
			int first = gl_VertexIndex / 4 * 3, marks = texelFetch(CloudFaces, first + 2).r, side = marks & 7;
			bool inside = (marks & 16) != 0, bright = (marks & 32) != 0;
			ivec2 field = ivec2(texelFetch(CloudFaces, first).r, texelFetch(CloudFaces, first + 1).r) * 2 + ivec2(marks >> 7 & 1, marks >> 6 & 1);
			// (which corners of a box each side has, a bit for each)
			int corner = side * 4 + (inside ? 3 - gl_VertexIndex % 4 : gl_VertexIndex % 4);
			vec3 inBox = vec3(ivec3(0xF03CC3, 0x6666F0, 0xC3F066) >> corner & 1);
			// down, up, north, south, west, east
			int axis = side < 2 ? 1 : side < 4 ? 2 : 0;
			vec3 normal = vec3(0.0);
			normal[axis] = (side % 2 == 0) == inside ? 1.0 : -1.0;
			float light = bright || side == 1 ? 1.0 : side == 0 ? 0.7 : side < 4 ? 0.8 : 0.9;
			return osx_Cloud((inBox + vec3(field.x, 0, field.y)) * osx_cloudSize + osx_cloudsAt, normal, osx_cloudTint * vec4(vec3(light), 1.0));
		}
		osx_Cloud osx_cloud = osx_cloudCorner();
		""";

	/** The border's four walls follow each other: south, west, north, east. */
	private static final String WALL = "vec4(vec3[4](vec3(0.0, 0.0, 1.0), vec3(-1.0, 0.0, 0.0), vec3(0.0, 0.0, -1.0), vec3(1.0, 0.0, 0.0))[gl_VertexIndex / 4 % 4], 1.0)";

	/** In the depth of the world the hand would stick in walls; OptiFine presses it together towards the eyes (MC_HAND_DEPTH). */
	public static final float HAND_DEPTH = 0.125f;

	private GameDraws() {
	}

	private static String shader(RenderPipeline draw) {
		String path = draw.getShaders().get(ShaderType.VERTEX).getPath();
		return path.substring(path.lastIndexOf('/') + 1);
	}

	private static boolean reads(RenderPipeline draw, String uniform) {
		return BindGroupLayout.flattenUniforms(draw.getBindGroupLayouts()).stream().anyMatch(one -> one.name().equals(uniform));
	}

	/** The chunks. With a pack their corners are ours. */
	public static boolean chunks(RenderPipeline draw) {
		return reads(draw, "TerrainUniform");
	}

	/** Holds the water out of boats: only depth. */
	public static boolean keepsWaterOut(RenderPipeline draw) {
		return shader(draw).equals("rendertype_water_mask");
	}

	private static boolean says(RenderPipeline draw, String flag) {
		return draw.getShaderDefines().flags().contains(flag);
	}

	/** shadow: seen from the sun; hand: held by the player. */
	public static Supply supply(RenderPipeline draw, boolean shadow, boolean hand) {
		String shader = shader(draw);
		boolean chunks = chunks(draw), lines = shader.equals("rendertype_lines"), clouds = shader.equals("clouds"), plain = PLAIN.contains(shader);

		StringBuilder header = new StringBuilder();
		Map<String, VertexFormatElement> has = new HashMap<>();
		int location = 0;
		for (VertexFormat theirs : draw.getVertexFormatBindings()) {
			if (theirs == null) continue;
			for (VertexFormatElement element : (chunks && theirs.contains("Position") ? PackChunks.CORNER : theirs).getElements()) {
				header.append("layout(location = ").append(location++).append(") in ").append(type(element.format())).append(' ').append(element.name()).append(";\n");
				if (has.put(element.name(), element) != null) throw new UnsupportedOperationException(draw.getLocation() + " has " + element.name() + " twice");
			}
		}
		if (!has.containsKey("Position") && !clouds || !chunks && !reads(draw, "DynamicTransforms")) throw new UnsupportedOperationException("The game draws " + draw.getLocation() + " in a way that packs can't");
		header.append(chunks ? CHUNKS : THING).append(CAMERA);
		if (chunks || lines) header.append(FRAME);
		if (chunks && !has.containsKey("ChunkPosition")) header.append(CHUNK);
		if (lines) header.append(LINE);
		if (clouds) header.append(CLOUD);

		Map<String, String> corner = new HashMap<>();
		String place = lines ? "osx_lineCorner()" : clouds ? "osx_cloud.place" : chunks ? "Position + vec3(ChunkPosition - osx_eyeBlock) + osx_eyeInBlock"
			: shader.equals("block") || shader.equals("world_border") ? "Position + osx_moved" : "Position";
		corner.put("gl_Vertex", "vec4(" + place + ", 1.0)");
		boolean coloured = has.containsKey("Color");
		corner.put("gl_Color", clouds ? "osx_cloud.colour" : chunks ? coloured ? "Color" : "vec4(1.0)" : coloured ? "Color * osx_tint" : "osx_tint");
		if (has.containsKey("UV0")) corner.put("gl_MultiTexCoord0", "vec4(UV0, 0.0, 1.0)");
		corner.put("gl_MultiTexCoord1", has.containsKey("UV2") ? "vec4(vec2(UV2), 0.0, 1.0)" : plain || NO_LIGHT.contains(shader) ? Supply.UNLIT : Supply.LIT);
		corner.put("gl_Normal", plain || shader.equals("text") || shader.equals("position_tex_color") && draw.getLocation().getPath().endsWith("/screen_effect") ? TOWARDS_US
			: shader.equals("world_border") ? WALL
			: clouds ? "vec4(osx_cloud.normal, 1.0)"
			: has.containsKey("Normal") ? "vec4(Normal.xyz, 1.0)"
			// (particles always face the player)
			: shader.equals("particle") ? "vec4(normalize(transpose(mat3(osx_Look)) * vec3(0.0, 0.0, 1.0)), 1.0)"
			: "vec4(0.0, 1.0, 0.0, 1.0)");
		if (has.containsKey("PackMetadata")) {
			// (see PackChunks.block)
			corner.put("mc_Entity", "vec4(float(int(PackMetadata << 16u) >> 16), float(PackMetadata >> 16u & 1u) * 2.0 - 1.0, 0.0, 1.0)");
			corner.put("at_midBlock", "vec4((vec3(uvec3(PackMetadata) >> uvec3(17u, 21u, 25u) & 15u) + 0.5 - Position) * 64.0, 1.0)");
		}
		if (has.containsKey("PackMidUV")) corner.put("mc_midTexCoord", "vec4(vec2(PackMidUV) / 65536.0, 0.0, 1.0)");
		if (has.containsKey("PackTangent")) corner.put("at_tangent", "PackTangent");

		// How the view sways when the player walks or is hurt is in the game's lens. Packs work with a lens that looks straight ahead, so it is taken out there and put into the view.
		boolean sways = !shadow && !hand;
		String look = shadow ? "osx_FromSun * osx_Look" : sways ? "osx_Sway * osx_Look" : "osx_Look";
		String lens = shadow ? "shadowProjection" : sways ? "osx_lens(1.0) * osx_SwayInverse" : "osx_lens(" + HAND_DEPTH + ")";
		boolean moves = says(draw, "APPLY_TEXTURE_MATRIX") || shader.equals("glint") || shader.equals("world_border");
		String light = "mat4(vec4(1.0 / 256.0, 0.0, 0.0, 0.0), vec4(0.0, 1.0 / 256.0, 0.0, 0.0), vec4(0.0, 0.0, 1.0, 0.0), vec4(8.0 / 256.0, 8.0 / 256.0, 0.0, 1.0))", none = "mat4(1.0)";
		Map<String, String> matrices = Supply.map("gl_ModelViewMatrix", look, "gl_ProjectionMatrix", lens,
			"gl_ModelViewProjectionMatrix", sways ? "osx_lens(1.0) * osx_Look" : lens + " * " + look,
			"gl_NormalMatrix", "transpose(inverse(mat3(" + look + ")))",
			"gl_TextureMatrix", "mat4[8](" + String.join(", ", !chunks && moves ? "osx_OnPicture" : none, light, light, none, none, none, none, none) + ")");
		Map<String, String> values = shadow ? Map.of("osx_FromSun", "mat4", "shadowProjection", "mat4") : sways ? Map.of("osx_Sway", "mat4", "osx_SwayInverse", "mat4") : Map.of();

		Set<String> taken = new HashSet<>(has.keySet());
		taken.addAll(Set.of("Globals", "Projection", "DynamicTransforms", "TerrainUniform", "ChunkSection", "ChunkPosition", "CloudInfo", "CloudFaces"));
		return new Supply(header.toString(), corner, matrices, shader.equals("debug_point") ? "gl_PointSize = LineWidth;\n" : "", values, taken, true, shader.equals("text") && says(draw, "IS_GRAYSCALE"));
	}

	private static String type(GpuFormat format) {
		String name = format.name(), kind = name.endsWith("_SINT") ? "i" : name.endsWith("_UINT") ? "u" : "";
		int count = format.componentCount();
		return count > 1 ? kind + "vec" + count : kind.isEmpty() ? "float" : kind.equals("i") ? "int" : "uint";
	}
}
