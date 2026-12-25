// Original code of this project.
package io.github.pokabi11.osxshader.shaders.occlusion;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTexture;
import io.github.pokabi11.osxshader.metal.backend.Compute;
import io.github.pokabi11.osxshader.metal.backend.Compute.Kernel;
import io.github.pokabi11.osxshader.metal.backend.Resources;
import io.github.pokabi11.osxshader.shaders.frame.WorldPass;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender.GpuMultiDrawIndexedIndirect;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.LoggerFactory;

/**
 * Leaves out terrain that is hidden behind other terrain, in the camera's view with a shader pack. The game itself only leaves out
 * what no path of air leads to, so on open land it draws everything behind a hill.
 *
 * <p>Solid terrain is drawn in two goes. First the sections that were visible in the last frame. Then every section is compared with
 * the depth that is there now, and those that turn out visible but weren't in the first go follow. So nothing is missing for a frame
 * when the camera moves. Water and glass are compared with the same depth. The graphics chip does the comparing (occlusion.metal).
 */
public final class Occlusion {
	/** What we need to know of the game's prepared terrain; a mixin adds it. */
	public interface Sections {
		Map<ChunkSectionLayer, List<GpuMultiDrawIndexedIndirect>> osxshader$commands();

		GpuBufferSlice osxshader$sections();
	}

	public static volatile boolean on = !"false".equals(System.getProperty("osxshader.occlusion"));

	private static final int PLACES = 64 * 32 * 64, MOST_LEVELS = 14;
	private static @Nullable Occlusion instance;
	/** The terrain prepared for the camera in this frame, and that whose depth we have. */
	private static @Nullable ChunkSectionsToRender camera, measured;

	private final Kernel seenLately, farthest, newlySeen, notDrawn, notHidden;
	private final long seen = Resources.buffer(PLACES * Integer.BYTES);
	private final ByteBuffer view = MemoryUtil.memCalloc(112);
	private int frame = 1;
	private long depths;
	private final List<Long> levels = new ArrayList<>();
	private int width, height;

	private Occlusion() {
		List<Kernel> kernels = Compute.kernels(source(), "seenLately", "farthest", "newlySeen", "notDrawn", "notHidden");
		this.seenLately = kernels.get(0);
		this.farthest = kernels.get(1);
		this.newlySeen = kernels.get(2);
		this.notDrawn = kernels.get(3);
		this.notHidden = kernels.get(4);
	}

	private static String source() {
		try (InputStream file = Occlusion.class.getResourceAsStream("/osxshader/occlusion.metal")) {
			return new String(file.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** The game has prepared terrain. It uses its objects again, so the shadow's may be what was the camera's in the last frame. */
	public static void prepared(ChunkSectionsToRender terrain, boolean forShadow) {
		if (!forShadow) camera = terrain;
		else if (terrain == camera) camera = null;
		if (forShadow && terrain == measured) measured = null;
	}

	public static void leaveWorld() {
		camera = null;
		measured = null;
	}

	/** Draws a group of terrain, if this is for us; draw: how the game does it, with all commands. false: nothing was done. */
	public static boolean draw(ChunkSectionsToRender terrain, ChunkSectionLayerGroup group, RenderPass pass, Runnable draw) {
		if (!on || terrain != camera || !(terrain instanceof Sections sections) || !(pass instanceof WorldPass packs)) return false;
		if (!ActivePack.drawing() || ActivePack.get().inShadow() || !Compute.available()) return false;
		boolean solid = group == ChunkSectionLayerGroup.OPAQUE;
		if (!solid && (group != ChunkSectionLayerGroup.TRANSLUCENT || measured != terrain)) return false;
		List<GpuMultiDrawIndexedIndirect> commands = new ArrayList<>();
		for (ChunkSectionLayer layer : group.layers()) commands.addAll(sections.osxshader$commands().getOrDefault(layer, List.of()));
		if (commands.isEmpty()) return false;
		if (instance == null) {
			try {
				instance = new Occlusion();
			} catch (IllegalStateException e) {
				giveUp(e.getMessage());
				return false;
			}
		}
		if (solid) {
			instance.drawSolid(terrain, commands, sections.osxshader$sections(), packs, draw);
		} else {
			packs.suspend();
			instance.run(instance.notHidden, commands, sections.osxshader$sections());
			draw.run();
		}
		return true;
	}

	private static void giveUp(String why) {
		on = false;
		LoggerFactory.getLogger("osxshader").warn("Hidden terrain is drawn too: {}", why);
	}

	private void drawSolid(ChunkSectionsToRender terrain, List<GpuMultiDrawIndexedIndirect> commands, GpuBufferSlice sections, WorldPass pass, Runnable draw) {
		pass.suspend();
		this.look();
		this.run(this.seenLately, commands, sections);
		draw.run();
		GpuTexture depth = pass.depth();  // (only now does the pass know: the game chose the pipeline while drawing)
		pass.suspend();
		if (depth == null) {
			this.run(this.notDrawn, commands, sections);
			draw.run();
			giveUp("this pack draws terrain without depth");
			return;
		}
		this.measure(depth);
		this.run(this.newlySeen, commands, sections);
		draw.run();
		measured = terrain;
	}

	/** Notes where the camera is. Whole blocks are subtracted apart: far from the middle of the world a float has no room for more. */
	private void look() {
		var uniforms = ActivePack.get().values();
		Vec3 eye = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
		double x = Math.floor(eye.x), y = Math.floor(eye.y), z = Math.floor(eye.z);
		new Matrix4f(uniforms.projection()).mul(uniforms.view()).translate((float) (x - eye.x), (float) (y - eye.y), (float) (z - eye.z)).get(0, this.view);
		this.view.putInt(64, (int) x).putInt(68, (int) y).putInt(72, (int) z).putInt(80, ++this.frame);
	}

	private void run(Kernel kernel, List<GpuMultiDrawIndexedIndirect> commands, GpuBufferSlice sections) {
		Compute compute = Compute.begin();
		compute.use(kernel);
		compute.buffer(1, sections);
		compute.buffer(2, this.seen);
		compute.bytes(3, this.view);
		if (this.depths != 0) compute.texture(0, this.depths);
		for (GpuMultiDrawIndexedIndirect some : commands) {
			compute.buffer(0, some.indirectCommandBuffer());
			compute.threads(some.drawCount(), 1, kernel.width(), 1);
		}
	}

	/** Halves the depth image again and again, down to one pixel. */
	private void measure(GpuTexture depth) {
		if (depth.getWidth(0) != this.width || depth.getHeight(0) != this.height) this.resize(depth.getWidth(0), depth.getHeight(0));
		Compute compute = Compute.begin();
		compute.use(this.farthest);
		for (int i = 0; i < this.levels.size(); i++) {
			if (i == 0) compute.texture(0, depth);
			else compute.texture(0, this.levels.get(i - 1));
			compute.texture(1, this.levels.get(i));
			compute.threads(half(this.width, i + 1), half(this.height, i + 1), 8, 8);
		}
	}

	private static int half(int size, int times) {
		return Math.max(size >> times, 1);
	}

	private void resize(int newWidth, int newHeight) {
		this.levels.forEach(Resources::release);
		this.levels.clear();
		Resources.release(this.depths);
		this.width = newWidth;
		this.height = newHeight;
		int largest = half(Math.max(newWidth, newHeight), 1), count = Math.min(32 - Integer.numberOfLeadingZeros(largest), MOST_LEVELS);
		this.depths = Resources.layered(GpuFormat.R32_FLOAT, half(newWidth, 1), half(newHeight, 1), count);
		for (int i = 0; i < count; i++) this.levels.add(Resources.level(this.depths, i));
		this.view.putInt(88, newWidth).putInt(92, newHeight).putInt(96, count);
	}
}
