// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.GpuSurfaceBackend;
import java.util.Collection;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.lwjgl.sdl.SDLMetal;

/**
 * The window's Metal layer. Without vertical sync the game draws more frames than the screen shows; only the newest one before
 * each refresh is put on screen, the others would cost time and never be seen.
 */
public final class MetalSurface implements GpuSurfaceBackend {
	/** A frame has to be ready this long before the refresh that shows it, in seconds. */
	private static final double LEAD = 0.002;

	private static @Nullable MetalSurface window;
	private static boolean onRefresh;

	private final long view, layer;
	private final MetalEncoder encoder;
	private GpuSurface.@Nullable Configuration current;
	private boolean newestOnly;

	MetalSurface(MetalEncoder encoder, long sdlWindow) {
		this.encoder = encoder;
		this.view = SDLMetal.SDL_Metal_CreateView(sdlWindow);
		this.layer = SDLMetal.SDL_Metal_GetLayer(this.view);
	}

	/** Whether frames change exactly with the screen's refresh although vertical sync is off (a limit at the screen's own rate). */
	public static void changeOnRefresh(boolean on) {
		if (on == onRefresh) return;
		onRefresh = on;
		if (window != null && window.current != null) window.configure(window.current);
	}

	/** Every picture stays at least this many seconds, for a frame limit that fits the screen; 0: no matter. */
	public static void showAtLeast(double seconds) {
		Native.showAtLeast(seconds);
	}

	@Override
	public void configure(GpuSurface.Configuration wanted) {
		window = this;
		this.current = wanted;
		this.newestOnly = wanted.presentMode() != GpuSurface.PresentMode.FIFO;
		Native.window(this.layer, wanted.width(), wanted.height(), !this.newestOnly || onRefresh, MetalBackend.SHARP);
	}

	@Override
	public Collection<GpuSurface.PresentMode> supportedPresentModes() {
		return List.of(GpuSurface.PresentMode.FIFO, GpuSurface.PresentMode.IMMEDIATE);
	}

	/** Not here: the layer's image is only asked for once there is something to put on it. */
	@Override
	public void acquireNextTexture() {
	}

	@Override
	public void blitFromTexture(CommandEncoderBackend unused, GpuTextureView picture) {
		if (this.newestOnly && !Native.worthShowing(LEAD)) return;
		long image = Native.windowImage(this.layer);
		if (image == 0) return;  // (the window is hidden)
		this.encoder.present(image, picture);
		this.encoder.releaseLater(image);
	}

	/** Happens with the frame's commands. */
	@Override
	public void present() {
	}

	@Override
	public boolean isSuboptimal() {
		return false;
	}

	@Override
	public boolean isDXGI() {
		return false;
	}

	@Override
	public void close() {
		SDLMetal.SDL_Metal_DestroyView(this.view);
	}
}
