// Original code of this project.
package io.github.pokabi11.osxshader.shaders.render;

import io.github.pokabi11.osxshader.shaders.occlusion.Occlusion;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.shadow.SunView;
import io.github.pokabi11.osxshader.shaders.shadow.ShadowPace;
import io.github.pokabi11.osxshader.shaders.shadow.UnseenChunks;
import io.github.pokabi11.osxshader.shaders.shadow.FarShadows;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Lets go of what is no longer needed: everything of a world the player left, or a frame that broke off half way. */
public final class LeftOvers {
	private static final Logger LOG = LoggerFactory.getLogger("osxshader");

	private LeftOvers() {
	}

	/** On the title screen the old world would otherwise stay in memory, hundreds of megabytes. */
	public static void ofWorld() {
		drop("far shadows", FarShadows::release);
		drop("shadow map", ShadowPace::forget);
		drop("sun", SunView::forget);
		drop("shadow casters", UnseenChunks::forget);
		drop("occlusion", Occlusion::leaveWorld);
		drop("small world", SmallWorld::release);
		drop("pack", () -> {
			ActivePack pack = ActivePack.get();
			if (pack != null) pack.values().forget();
		});
		// (the game would do this itself, but not before the next world is opened)
		drop("chunks", () -> Minecraft.getInstance().levelRenderer.resetLevelRenderData());
	}

	/** A shader pack's frame threw: the game must be able to begin the next one. */
	public static void ofFrame() {
		Minecraft game = Minecraft.getInstance();
		drop("mobs", () -> game.gameRenderer.featureRenderDispatcher().preparedFrame.close());
		drop("pictures", () -> game.levelRenderer.targets.clear());
	}

	private static void drop(String what, Runnable how) {
		try {
			how.run();
		} catch (RuntimeException e) {
			LOG.debug("Nothing to let go of, or not possible: {}", what, e);
		}
	}
}
