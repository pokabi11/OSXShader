// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.io.IOException;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Map;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.LoggerFactory;

/**
 * Bumps and shine from resource packs. Such a pack has up to two more pictures for each block texture: stone_n.png says which way
 * the surface leans, stone_s.png how it shines. The game puts all block textures on one large sheet; these are two more sheets, with
 * everything in the same place, so a shader finds all three with the same coordinates.
 */
final class SurfaceMaps implements AutoCloseable {
	/** Colours as they lie in memory: red in the lowest byte. */
	private static final int EVEN = 0xFFFF8080, DULL = 0;
	private static final int LARGEST = 4096 * 4096;

	private final GpuDevice device;
	private @Nullable GpuTexture blocks;
	private @Nullable ResourceManager resources;
	private @Nullable Picture normals, shine;

	SurfaceMaps(GpuDevice device) {
		this.device = device;
	}

	/** The sheet that goes with a texture: only the blocks have one. */
	@Nullable Picture normals(GpuTexture colours) {
		return colours == this.blocks ? this.normals : null;
	}

	@Nullable Picture shine(GpuTexture colours) {
		return colours == this.blocks ? this.shine : null;
	}

	/** Every frame. Works only if the resource packs have changed. */
	void update(TextureAtlas atlas, ResourceManager resources) {
		GpuTexture sheet = atlas.getTexture().texture();
		if (sheet == this.blocks && resources == this.resources) return;
		this.close();
		this.blocks = sheet;
		this.resources = resources;
		if ((long) sheet.getWidth(0) * sheet.getHeight(0) > LARGEST) return;
		this.normals = this.sheet(atlas, sheet, resources, "_n.png", EVEN);
		this.shine = this.sheet(atlas, sheet, resources, "_s.png", DULL);
	}

	private @Nullable Picture sheet(TextureAtlas atlas, GpuTexture blocks, ResourceManager resources, String ending, int empty) {
		Map<Identifier, Resource> pictures = resources.listResources("textures", file -> file.getPath().endsWith(ending));
		if (pictures.isEmpty()) return null;
		int sheetWidth = blocks.getWidth(0), sheetHeight = blocks.getHeight(0);
		int[] sheet = new int[sheetWidth * sheetHeight];
		Arrays.fill(sheet, empty);
		long used = pictures.entrySet().parallelStream().filter(entry -> {
			String path = entry.getKey().getPath();
			Identifier block = entry.getKey().withPath(path.substring("textures/".length(), path.length() - ending.length()));
			TextureAtlasSprite place = atlas.getSprite(block);
			return place.contents().name().equals(block) && draw(entry.getValue(), place, sheet, sheetWidth, sheetHeight);
		}).count();
		if (used == 0) return null;
		Picture made = new Picture(this.device, "surface" + ending, GpuFormat.RGBA8_UNORM, sheetWidth, sheetHeight, blocks.getMipLevels(), false);
		int[] level = sheet;
		for (int i = 0, width = sheetWidth, height = sheetHeight; i < blocks.getMipLevels(); i++) {
			IntBuffer pixels = MemoryUtil.memAllocInt(level.length).put(level).flip();
			this.device.createCommandEncoder().writeToTexture(made.texture, MemoryUtil.memByteBuffer(pixels), i, 0, 0, 0, width, height);
			MemoryUtil.memFree(pixels);
			level = half(level, width, height);
			width = Math.max(1, width / 2);
			height = Math.max(1, height / 2);
		}
		LoggerFactory.getLogger("osxshader").info("{} block textures have a {} picture", used, ending);
		return made;
	}

	/** A picture in its block's place, larger or smaller as needed, and its border around it. False if it can't be read. */
	private static boolean draw(Resource file, TextureAtlasSprite place, int[] sheet, int sheetWidth, int sheetHeight) {
		int width = place.contents().width(), height = place.contents().height();
		int left = Math.round(place.getU0() * sheetWidth), top = Math.round(place.getV0() * sheetHeight), border = left - place.getX();
		try (var stream = file.open(); NativeImage picture = NativeImage.read(stream)) {
			int[] pixels = picture.getPixelsABGR();
			int across = picture.getWidth(), down = picture.getHeight();
			if (place.isAnimated()) down = Math.min(down, across * height / width);  // (the first of the pictures below each other)
			for (int y = Math.max(-border, -top); y < height + border && top + y < sheetHeight; y++) {
				int row = Math.clamp(y, 0, height - 1) * down / height * across;
				for (int x = Math.max(-border, -left); x < width + border && left + x < sheetWidth; x++)
					sheet[(top + y) * sheetWidth + left + x] = pixels[row + Math.clamp(x, 0, width - 1) * across / width];
			}
			return true;
		} catch (IOException | RuntimeException unreadable) {
			return false;
		}
	}

	/** Half as wide and high, each pixel the middle of four. */
	private static int[] half(int[] pixels, int width, int height) {
		int right = width > 1 ? 1 : 0, below = height > 1 ? width : 0, across = Math.max(1, width / 2), down = Math.max(1, height / 2);
		int[] made = new int[across * down];
		for (int i = 0; i < made.length; i++) {
			int at = i / across * 2 * width + i % across * 2;
			int a = pixels[at], b = pixels[at + right], c = pixels[at + below], d = pixels[at + right + below];
			for (int shift = 0; shift < 32; shift += 8)
				made[i] |= (a >>> shift & 255) + (b >>> shift & 255) + (c >>> shift & 255) + (d >>> shift & 255) + 2 >> 2 << shift;
		}
		return made;
	}

	@Override
	public void close() {
		if (this.normals != null) this.normals.close();
		if (this.shine != null) this.shine.close();
		this.normals = this.shine = null;
		this.blocks = null;
	}
}
