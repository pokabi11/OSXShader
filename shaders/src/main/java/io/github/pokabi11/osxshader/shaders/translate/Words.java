// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Names in shader code that have to be others for Metal, and what the ones that OpenGL and Iris give a program mean. */
final class Words {
	/** Begins every name that we give. */
	static final String OURS = "osx_";

	/** Names a pack may use that mean something in the language it is translated to: first today's GLSL, then Metal's, which is C++ with a library. */
	private static final Set<String> TAKEN = Set.of("""
		sampler samplerShadow texture1D texture2D texture3D textureCube texture1DArray texture2DArray textureBuffer texture2DMS subpassInput sample buffer shared patch subroutine resource
		common partition active filter input output enum union typedef extern external interface static inline noinline goto fixed unsigned superp cast sizeof half long short asm
		alignas alignof auto bitand bitor catch char char8_t char16_t char32_t class compl concept consteval constexpr constinit const_cast decltype delete dynamic_cast explicit export
		friend mutable namespace new noexcept nullptr operator private protected public register reinterpret_cast requires signed static_assert static_cast template this thread_local throw try
		typeid typename using virtual wchar_t and and_eq not_eq or or_eq xor xor_eq
		kernel vertex fragment device constant thread threadgroup threadgroup_imageblock metal simd array vec matrix atomic size_t ptrdiff_t uchar ushort ulong bfloat
		half2 half3 half4 float2 float3 float4 int2 int3 int4 uint2 uint3 uint4 short2 short3 short4 bool2 bool3 bool4 float2x2 float3x3 float4x4 packed_float3 texture2d texture3d depth2d
		bias level gradient2d gradient3d gradientcube min_lod_clamp access component coord filter_mode address saturate select rint fmin fmax fmedian3 median3 min3 max3 fmin3 fmax3 rsqrt
		fabs fmod atan2 log10 exp10 powr sincos copysign fdim sinpi cospi tanpi asinpi acospi atanpi nextafter ilogb logb length_squared distance_squared dfdx dfdy discard_fragment as_type
		popcount clz ctz reverse_bits extract_bits insert_bits rotate absdiff hadd rhadd madhi mulhi mul24 mad24 addsat subsat
		""".strip().split("\\s+"));

	/** Functions that GLSL has now and hadn't when many packs were made, so that they brought their own. */
	static final Set<String> ADDED = Set.of("""
		sinh cosh tanh asinh acosh atanh trunc round roundEven isnan isinf modf inverse determinant outerProduct transpose fma frexp ldexp
		floatBitsToInt floatBitsToUint intBitsToFloat uintBitsToFloat bitCount bitfieldExtract bitfieldInsert bitfieldReverse findLSB findMSB
		packUnorm2x16 unpackUnorm2x16 packSnorm2x16 unpackSnorm2x16 packUnorm4x8 unpackUnorm4x8 packSnorm4x8 unpackSnorm4x8 packHalf2x16 unpackHalf2x16 packDouble2x32
		""".strip().split("\\s+"));

	/** Functions that have another name now. */
	private static final Map<String, String> RENAMED = new HashMap<>();
	/** How OpenGL's own names are called in the game's shaders; the others there are the same. */
	private static final Map<String, String> BUILT_IN = new HashMap<>(Map.of("gl_VertexID", "gl_VertexIndex", "gl_InstanceID", "gl_InstanceIndex"));

	static {
		for (String kind : new String[] {"1D", "2D", "3D", "Cube", "2DRect"}) {
			RENAMED.put("texture" + kind, "texture");
			RENAMED.put("texture" + kind + "Proj", "textureProj");
			RENAMED.put("texelFetch" + kind, "texelFetch");
			RENAMED.put("textureSize" + kind, "textureSize");
			for (String by : new String[] {"", "ARB", "EXT"}) {
				RENAMED.put("texture" + kind + "Lod" + by, "textureLod");
				RENAMED.put("texture" + kind + "Grad" + by, "textureGrad");
				RENAMED.put("texture" + kind + "ProjLod" + by, "textureProjLod");
				RENAMED.put("texture" + kind + "ProjGrad" + by, "textureProjGrad");
			}
		}
		for (String how : new String[] {"", "Lod", "Proj"}) RENAMED.put("shadow2D" + how, OURS + "shadow2D" + how);
		RENAMED.put("ftransform", OURS + "ftransform");
		for (String same : """
			gl_Position gl_PointSize gl_ClipDistance gl_VertexIndex gl_InstanceIndex gl_FragCoord gl_FrontFacing gl_FragDepth gl_PointCoord gl_SampleID gl_SamplePosition gl_SampleMaskIn gl_SampleMask
			gl_HelperInvocation gl_GlobalInvocationID gl_LocalInvocationID gl_WorkGroupID gl_NumWorkGroups gl_LocalInvocationIndex gl_WorkGroupSize
			""".strip().split("\\s+")) BUILT_IN.put(same, same);
	}

	/** In the shadow map 1 is lit. The old functions give it four times. */
	static final String SHADOW_FUNCTIONS = """
		vec4 osx_shadow2D(sampler2DShadow map, vec3 at) { return vec4(texture(map, at)); }
		vec4 osx_shadow2DLod(sampler2DShadow map, vec3 at, float level) { return vec4(textureLod(map, at, level)); }
		vec4 osx_shadow2DProj(sampler2DShadow map, vec4 at) { return vec4(textureProj(map, at)); }
		""";

	/** What newer packs ask of Iris by its own names, in the words of older ones: type, then what it is. */
	static final Map<String, String[]> NEWER = Map.ofEntries(
		Map.entry("vaPosition", new String[] {"vec3", "gl_Vertex.xyz"}),
		Map.entry("vaColor", new String[] {"vec4", "gl_Color"}),
		Map.entry("vaUV0", new String[] {"vec2", "gl_MultiTexCoord0.xy"}),
		// (where the red of a hurt mob is looked up: here it isn't red)
		Map.entry("vaUV1", new String[] {"ivec2", "ivec2(0, 10)"}),
		Map.entry("vaUV2", new String[] {"ivec2", "ivec2(gl_MultiTexCoord1.xy)"}),
		Map.entry("vaNormal", new String[] {"vec3", "gl_Normal"}),
		// (the corners have it in them already)
		Map.entry("chunkOffset", new String[] {"vec3", "vec3(0.0)"}),
		Map.entry("modelViewMatrix", new String[] {"mat4", "gl_ModelViewMatrix"}),
		Map.entry("modelViewMatrixInverse", new String[] {"mat4", "inverse(gl_ModelViewMatrix)"}),
		Map.entry("projectionMatrix", new String[] {"mat4", "gl_ProjectionMatrix"}),
		Map.entry("projectionMatrixInverse", new String[] {"mat4", "inverse(gl_ProjectionMatrix)"}),
		Map.entry("normalMatrix", new String[] {"mat3", "gl_NormalMatrix"}),
		Map.entry("textureMatrix", new String[] {"mat4", "gl_TextureMatrix[0]"}));

	private Words() {
	}

	/** The name in the translated text of something that the game gives by this name. */
	static String inShader(String name) {
		if (name.startsWith("gl_")) return BUILT_IN.getOrDefault(name, OURS + name.substring(3));
		return TAKEN.contains(name) || name.equals("texture") ? OURS + name : name;
	}

	/** One of OpenGL's names that Metal has something for by itself. */
	static boolean builtIn(String name) {
		return BUILT_IN.containsKey(name);
	}

	/** Of a function that is called and isn't the pack's own. */
	static String function(String name) {
		String now = RENAMED.get(name);
		return now != null ? now : name.equals("texture") ? name : inShader(name);
	}
}
