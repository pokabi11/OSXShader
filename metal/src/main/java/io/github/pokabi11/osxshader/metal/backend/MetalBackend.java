// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.device.BackendCreationException;
import com.mojang.renderpearl.api.device.GpuBackend;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import io.github.pokabi11.osxshader.start.Saved;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLVideo;
import org.slf4j.LoggerFactory;

/** Our renderer, as one more the game can choose. When it can't start, the game goes on to the next one. */
public final class MetalBackend implements GpuBackend {
	/** Set to "false" when we don't draw: what builds on our renderer asks for it. */
	private static final String SWITCH = "osxshader.metal";
	/** Whether the game draws every pixel of a Retina screen, or one for each four, which macOS enlarges. */
	public static final boolean SHARP = !"false".equalsIgnoreCase(Saved.atStart("retina", ""));

	public static boolean wanted() {
		return !"false".equals(System.getProperty(SWITCH));
	}

	@Override
	public String getName() {
		return "Metal";
	}

	@Override
	public void loadLibrary() {
	}

	@Override
	public void unloadLibrary() {
	}

	@Override
	public long createWindow(@Nullable String title, int width, int height, long flags) {
		long sharp = SHARP ? flags : flags & ~SDLVideo.SDL_WINDOW_HIGH_PIXEL_DENSITY;
		return SDLVideo.SDL_CreateWindow(title, width, height, sharp | SDLVideo.SDL_WINDOW_METAL);
	}

	@Override
	public GpuDevice createDevice(String application, int version, GpuDebugOptions debug) throws BackendCreationException {
		try {
			return new FrontendGpuDevice(new MetalDevice(), debug);
		} catch (RuntimeException | LinkageError e) {
			System.setProperty(SWITCH, "false");
			LoggerFactory.getLogger("osxshader").error("Metal didn't start; the game uses its own renderer, without our shaders", e);
			throw new BackendCreationException("Metal didn't start: " + e.getMessage(), BackendCreationException.Reason.PLATFORM_ERROR);
		}
	}
}
