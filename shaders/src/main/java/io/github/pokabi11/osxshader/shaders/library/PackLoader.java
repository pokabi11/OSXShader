// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import io.github.pokabi11.osxshader.shaders.chunk.PackChunks;
import io.github.pokabi11.osxshader.shaders.frame.PackMacros;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.library.pack.Formulas;
import io.github.pokabi11.osxshader.shaders.library.pack.Pack;
import io.github.pokabi11.osxshader.start.Saved;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;

/** From a pack's file to one the world is drawn with. */
public final class PackLoader {
	/** For the tests: settings of the pack, as in -Dosxshader.shaders.option.WATER_STYLE=2. */
	private static final String GIVEN = "osxshader.shaders.option.";

	/** One that can be put to use at once. */
	public record Ready(ActivePack runtime, PackChunks chunks) {
	}

	private PackLoader() {
	}

	/** Changes nothing yet, and may be done on any thread: it takes a while. */
	public static Ready read(String name) throws IOException {
		Pack pack = Pack.load(Choices.packsFolder().resolve(name));
		Map<String, String> settings = settings(name, pack), macros = PackMacros.all();
		var properties = pack.properties(settings, macros);
		Formulas.compile(properties);  // (a pack with a broken one is refused here, not in the first frame)
		var chunks = new PackChunks(PackIds.load(pack, settings, macros), properties.get("separateAo", "false").equals("true"));
		ActivePack runtime = new ActivePack(pack, settings, properties, chunks.numbers());
		return new Ready(runtime, chunks);
	}

	/** The profile's, and over them what the player has set, in the file next to the pack where Iris keeps it too. */
	private static Map<String, String> settings(String name, Pack pack) throws IOException {
		Map<String, String> settings = new TreeMap<>();
		String profile = Choices.profile(name);
		if (!profile.isEmpty()) settings.putAll(pack.profileOverrides(profile));
		settings.putAll(Saved.read(Choices.packsFolder().resolve(name + ".txt")));
		for (String given : System.getProperties().stringPropertyNames())
			if (given.startsWith(GIVEN)) settings.put(given.substring(GIVEN.length()), System.getProperty(given));
		return Map.copyOf(settings);
	}

	/** Render thread, between two frames, with no other in use. Chunks have to be built again if {@link PackChunks#same} says so. */
	public static void use(Ready pack) {
		PackChunks.use(pack.chunks);
		ActivePack.use(pack.runtime);
	}

	public static void stop() {
		ActivePack old = ActivePack.get();
		ActivePack.use(null);
		PackChunks.use(null);
		if (old != null) old.close();
	}
}
