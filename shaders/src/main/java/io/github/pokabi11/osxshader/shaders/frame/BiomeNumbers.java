// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import org.jspecify.annotations.Nullable;

/** How packs count biomes and kinds of biomes. The numbers are written down in packs, so they are those of Iris. */
final class BiomeNumbers {
	/** For CAT_NAME and biome_category. */
	static final List<String> KINDS = List.of("NONE", "TAIGA", "EXTREME_HILLS", "JUNGLE", "MESA", "PLAINS", "SAVANNA", "ICY", "THE_END", "BEACH", "FOREST", "OCEAN", "DESERT", "RIVER", "SWAMP",
		"MUSHROOM", "NETHER", "MOUNTAIN", "UNDERGROUND");
	/** The game's own, for BIOME_NAME: in the order it names them. */
	static final List<String> GAMES = Arrays.stream(Biomes.class.getDeclaredFields()).filter(field -> field.getType() == ResourceKey.class).map(Field::getName).toList();
	/** What falls from the sky, for PPT_NAME and biome_precipitation. */
	static final List<String> WEATHER = List.of("NONE", "RAIN", "SNOW");
	/** What no biome has. */
	static final int UNKNOWN = -1;

	/** A kind, and how one of it is known: by the game's own grouping, or by a word in its name. */
	private record Rule(String kind, @Nullable TagKey<Biome> group, String... words) {
		boolean fits(Holder<Biome> biome, String name) {
			return this.group != null && biome.is(this.group) || Arrays.stream(this.words).anyMatch(name::contains);
		}
	}

	/** The first that fits counts: a snowy taiga is a taiga, a frozen river a river. */
	private static final List<Rule> RULES = List.of(new Rule("NETHER", BiomeTags.IS_NETHER), new Rule("THE_END", BiomeTags.IS_END), new Rule("MUSHROOM", null, "mushroom"), new Rule("SWAMP", null, "swamp"),
		new Rule("RIVER", BiomeTags.IS_RIVER), new Rule("BEACH", BiomeTags.IS_BEACH), new Rule("OCEAN", BiomeTags.IS_OCEAN), new Rule("MESA", BiomeTags.IS_BADLANDS), new Rule("DESERT", null, "desert"),
		new Rule("JUNGLE", BiomeTags.IS_JUNGLE), new Rule("SAVANNA", BiomeTags.IS_SAVANNA), new Rule("TAIGA", BiomeTags.IS_TAIGA), new Rule("ICY", null, "frozen", "ice", "snowy"),
		new Rule("MOUNTAIN", BiomeTags.IS_MOUNTAIN), new Rule("EXTREME_HILLS", BiomeTags.IS_HILL), new Rule("FOREST", BiomeTags.IS_FOREST), new Rule("UNDERGROUND", null, "cave", "deep_dark"),
		new Rule("PLAINS", null, "plains", "meadow"));

	private BiomeNumbers() {
	}

	private static String name(ResourceKey<Biome> key) {
		return key.identifier().getPath();
	}

	/** Those of data packs and other mods come after the game's. */
	static int of(Holder<Biome> biome, Registry<Biome> all) {
		int number = biome.unwrapKey().map(key -> named(key, all)).orElse(UNKNOWN);
		return number != UNKNOWN ? number : GAMES.size() + all.getId(biome.value());
	}

	private static int named(ResourceKey<Biome> key, Registry<Biome> all) {
		int number = key.identifier().getNamespace().equals("minecraft") ? GAMES.indexOf(constant(name(key))) : UNKNOWN;
		return number != UNKNOWN || !all.containsKey(key) ? number : GAMES.size() + all.getId(all.getValueOrThrow(key));
	}

	private static String constant(String name) {
		return name.toUpperCase(Locale.ROOT).replace('/', '_');
	}

	/** All there are in this world, by the name that packs' formulas use for them. */
	static Map<String, Integer> all(Registry<Biome> biomes) {
		Map<String, Integer> all = new TreeMap<>();
		biomes.registryKeySet().forEach(key -> all.put(constant(name(key)), named(key, biomes)));
		return all;
	}

	static int kind(Holder<Biome> biome) {
		String name = biome.unwrapKey().map(BiomeNumbers::name).orElse("");
		for (Rule rule : RULES) if (rule.fits(biome, name)) return KINDS.indexOf(rule.kind);
		return KINDS.indexOf("NONE");
	}
}
