// Original code of this project.
package io.github.pokabi11.osxshader.shaders;

import io.github.pokabi11.osxshader.shaders.system.Threads;
import io.github.pokabi11.osxshader.shaders.testing.TestRun;
import io.github.pokabi11.osxshader.shaders.library.Choices;
import io.github.pokabi11.osxshader.shaders.library.PackLoader;
import io.github.pokabi11.osxshader.shaders.library.PackSwitch;
import io.github.pokabi11.osxshader.shaders.library.Tell;
import io.github.pokabi11.osxshader.start.Hooks;
import java.io.IOException;
import java.nio.file.Files;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.LoggerFactory;

/** The game starts. A pack that can't be used never keeps it from doing so: the player is told, and plays without. */
public final class Start implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		Threads.drawing();
		TestRun.begin();
		String pack = Choices.pack();
		try {
			Files.createDirectories(Choices.packsFolder());
			if (pack.isEmpty()) return;
			if (!Hooks.metal()) throw new IllegalStateException("Shaders need Metal");
			PackLoader.use(PackLoader.read(pack));
		} catch (IOException | RuntimeException | LinkageError failure) {
			LoggerFactory.getLogger("osxshader").error("Shader pack {} does not work and is off", pack, failure);
			PackSwitch.didNotStart(pack, failure);
			Tell.whenPlaying(Choices.title(pack) + ": " + PackSwitch.reason(failure));
		}
	}
}
