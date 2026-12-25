// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import io.github.pokabi11.osxshader.shaders.chunk.PackPipelines;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.client.renderer.state.OptionsRenderState;

/**
 * Which of the game's ways to draw something have been needed with a pack so far, also in earlier games. The next pack gets them ready
 * all at once while it loads; otherwise the game would stop for a moment at the first sheep, the first chest and so on. One line each
 * in osxshader-cache/seen-pipelines.txt: the name, then what is special about it (hand, shadow, block).
 */
final class SeenPipelines {
	private static final int MOST = 512;
	/** Written down when nothing new has come for this long. */
	private static final long QUIET = 5_000_000_000L;

	private static final Set<WorldDraw> SEEN = ConcurrentHashMap.newKeySet();
	private static boolean read;
	private static volatile long lastNew;

	private SeenPipelines() {
	}

	/** While the game starts it doesn't know its own pipelines yet: waits for that, for so many seconds. */
	static void await(int seconds) throws InterruptedException {
		for (long end = System.nanoTime() + seconds * 1_000_000_000L; System.nanoTime() < end; Thread.sleep(50)) {
			all();
			if (read) return;
		}
	}

	static synchronized Set<WorldDraw> all() {
		if (!read) {
			Map<String, RenderPipeline> known;
			try {
				known = known();
			} catch (RuntimeException tooEarly) {
				return SEEN;
			}
			read = true;
			try {
				for (String line : Files.readAllLines(file())) {
					List<String> words = List.of(line.split(" "));
					RenderPipeline pipeline = known.get(words.getFirst());
					if (pipeline != null) SEEN.add(new WorldDraw(pipeline, words.contains("hand"), words.contains("shadow"), words.contains("block")));
				}
			} catch (IOException | RuntimeException none) {
				// (the first game, or the file is damaged: they are found again one by one)
			}
		}
		return SEEN;
	}

	static void add(WorldDraw variant) {
		if (SEEN.size() < MOST && SEEN.add(variant)) lastNew = System.nanoTime();
	}

	/** The game's own by name, and ours that are made from them. */
	private static Map<String, RenderPipeline> known() {
		OptionsRenderState options = new OptionsRenderState();
		Minecraft.getInstance().options.extractRenderState(options);
		Map<String, RenderPipeline> known = new HashMap<>();
		Stream.concat(RenderPipelines.staticPipelinesToPrecompile(),
			RenderPipelines.dynamicPipelinesToPrecompile(new ShaderManager.PipelineCompilationContext(options, RenderSystem.isMultidrawIndirectAvailable())))
			.map(key -> key.pipeline()).flatMap(theirs -> Stream.of(theirs, PackPipelines.copy(theirs)))
			.forEach(pipeline -> {
				if (pipeline != null) known.put(pipeline.getLocation().toString(), pipeline);
			});
		return known;
	}

	private static Path file() {
		return FabricLoader.getInstance().getGameDir().resolve("osxshader-cache/seen-pipelines.txt");
	}

	/** Every frame. */
	static void writeWhenQuiet() {
		if (lastNew != 0 && System.nanoTime() - lastNew > QUIET) write();
	}

	static void write() {
		if (lastNew == 0) return;
		lastNew = 0;
		List<String> lines = SEEN.stream().map(v -> v.original().getLocation() + (v.hand() ? " hand" : "") + (v.shadow() ? " shadow" : "") + (v.chest() ? " block" : "")).sorted().toList();
		Thread.ofVirtual().start(() -> {
			try {
				Files.createDirectories(file().getParent());
				Files.write(file(), lines);
			} catch (IOException notNow) {
				// (only a little speed is lost)
			}
		});
	}
}
