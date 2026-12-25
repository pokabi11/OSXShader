// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import io.github.pokabi11.osxshader.shaders.chunk.PackChunks;
import io.github.pokabi11.osxshader.start.Hooks;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Changes the shader pack while the game runs. The new pack is read and translated on a thread of its own, and the game goes on
 * with the old one; then they change places between two frames. A pack that does not work is taken off again, and the player is told.
 * "" is no pack.
 */
public final class PackSwitch {
	private static final Logger LOG = LoggerFactory.getLogger("osxshader");
	private static final int LONGEST_REASON = 160;

	/** One wish for a pack. Only the latest counts: one that is no longer it when it is ready is thrown away. */
	private record Wish(String pack) {
	}

	private static volatile Wish latest = new Wish(Choices.pack());
	private static volatile String drawn = Choices.pack();
	/** What went wrong in the last frame, until the next one begins. */
	private static volatile @Nullable Throwable broken;
	private static final Map<String, String> problems = new ConcurrentHashMap<>();

	private PackSwitch() {
	}

	/** The pack the world is drawn with. */
	public static String drawn() {
		return drawn;
	}

	/** The pack asked for last: the same, except while it is being prepared. */
	public static String wanted() {
		return latest.pack;
	}

	/** Why a pack did not work since the game was started. */
	public static @Nullable String problem(String pack) {
		return problems.get(pack);
	}

	public static void to(String pack) {
		if (!pack.equals(wanted())) begin(new Wish(pack));
	}

	/** The same pack anew: its settings have changed. */
	public static void again() {
		if (!wanted().isEmpty()) begin(new Wish(wanted()));
	}

	private static void begin(Wish wish) {
		if (!wish.pack.isEmpty() && !Hooks.metal()) {
			Tell.corner("Shaders are off", "Shaders need Metal.");
			return;
		}
		latest = wish;
		Minecraft game = Minecraft.getInstance();
		if (wish.pack.isEmpty()) game.execute(() -> change(wish, null));
		else Thread.ofPlatform().daemon().name("osxshader-pack").start(() -> {
			try {
				PackLoader.Ready ready = PackLoader.read(wish.pack);
				if (wish == latest) ready.runtime().await();
				game.execute(() -> change(wish, ready));
			} catch (Exception | LinkageError failure) {
				game.execute(() -> {
					if (wish == latest) takeOff(failure);
				});
			}
		});
	}

	private static void change(Wish wish, PackLoader.@Nullable Ready ready) {
		if (wish != latest) {
			if (ready != null) ready.runtime().close();
			return;
		}
		PackChunks before = PackChunks.current();
		try {
			PackLoader.stop();
			if (ready != null) PackLoader.use(ready);
		} catch (RuntimeException | LinkageError failure) {
			takeOff(failure);
			return;
		}
		drawn = wish.pack;
		problems.remove(wish.pack);
		LOG.info("Shader pack: {}", drawn.isEmpty() ? "none" : drawn);
		rebuildChunks(before);
	}

	/** The latest pack doesn't work: on without one. */
	private static void takeOff(Throwable failure) {
		String pack = wanted();
		LOG.error("Shader pack {} does not work and is off", pack, failure);
		PackChunks before = PackChunks.current();
		didNotStart(pack, failure);
		PackLoader.stop();
		rebuildChunks(before);
		Minecraft game = Minecraft.getInstance();
		if (game.player != null)
			game.player.sendSystemMessage(Component.literal(Choices.title(pack) + ": " + problems.get(pack)).withStyle(ChatFormatting.RED));
	}

	/** Unless what they are made of is the same with the new pack or settings. */
	private static void rebuildChunks(PackChunks before) {
		Minecraft game = Minecraft.getInstance();
		if (game.level != null && !PackChunks.same(before, PackChunks.current())) game.levelExtractor.allChanged();
	}

	/** Also for the pack the game starts with. */
	public static void didNotStart(String pack, Throwable failure) {
		problems.put(pack, reason(failure));
		latest = new Wish("");
		drawn = "";
	}

	/** A frame could not be drawn with the pack. The rest of it still needs the pack, so it is taken off when the next one begins. */
	public static void frameFailed(Throwable failure) {
		if (broken == null) broken = failure;
	}

	/** Before each frame. */
	public static void newFrame() {
		Throwable failure = broken;
		if (failure == null) return;
		broken = null;
		if (drawn.equals(wanted())) takeOff(failure);
	}

	/** For the player: short, and without the folder's name. */
	public static String reason(Throwable failure) {
		if (failure instanceof NoSuchFileException) return "its file is missing from the shaderpacks folder";
		if (failure instanceof AccessDeniedException) return "its file can't be read (permissions)";
		Throwable first = failure;
		while (first.getCause() != null) first = first.getCause();
		String text = first.getMessage() != null ? first.getMessage() : first.getClass().getSimpleName();
		return text.length() <= LONGEST_REASON ? text : text.substring(0, LONGEST_REASON) + "...";
	}
}
