// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** What our textures and buffers take, for the built-in tests. */
public final class GpuMemory {
	private static final Set<MetalTexture> TEXTURES = ConcurrentHashMap.newKeySet();
	private static final Set<MetalBuffer> BUFFERS = ConcurrentHashMap.newKeySet();
	private static final double MB = 1 << 20;

	private GpuMemory() {
	}

	static void remember(MetalTexture texture) {
		TEXTURES.add(texture);
	}

	static void remember(MetalBuffer buffer) {
		BUFFERS.add(buffer);
	}

	static void forget(MetalTexture texture) {
		TEXTURES.remove(texture);
	}

	static void forget(MetalBuffer buffer) {
		BUFFERS.remove(buffer);
	}

	/** All memory Metal has given this program, in bytes; -1 without our renderer. */
	public static long allocatedBytes() {
		return MetalEncoder.current() == null ? -1 : Native.memoryUsed();
	}

	private static long bytes(MetalTexture texture) {
		long pixels = 0;
		for (int mip = 0; mip < texture.getMipLevels(); mip++) pixels += (long) texture.getWidth(mip) * texture.getHeight(mip);
		return pixels * Math.max(texture.getDepthOrLayers(), 1) * texture.getFormat().blockSize();
	}

	/** The kinds that take the most, in words. Things whose names differ only in numbers count as one kind. */
	public static String census(int kinds) {
		Map<String, List<Long>> sizes = new HashMap<>();
		long textures = 0, buffers = 0;
		for (MetalTexture texture : TEXTURES) {
			long size = bytes(texture);
			textures += size;
			String kind = "T " + texture.getLabel() + " " + texture.getFormat();
			sizes.computeIfAbsent(kind.replaceAll("\\d+", "#") + " " + texture.getWidth(0) + "x" + texture.getHeight(0), k -> new ArrayList<>()).add(size);
		}
		for (MetalBuffer buffer : BUFFERS) {
			buffers += buffer.held();
			String kind = "B " + (buffer.label == null ? "?" : buffer.label.get());
			sizes.computeIfAbsent(kind.replaceAll("\\d+", "#"), k -> new ArrayList<>()).add(buffer.held());
		}
		record Kind(String name, int count, long total) {
		}
		StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "textures %.0f MB, buffers %.0f MB:", textures / MB, buffers / MB));
		sizes.entrySet().stream().map(e -> new Kind(e.getKey(), e.getValue().size(), e.getValue().stream().mapToLong(Long::longValue).sum()))
			.sorted((a, b) -> Long.compare(b.total, a.total)).limit(kinds)
			.forEach(k -> text.append(String.format(Locale.ROOT, " [%s %d, %.1f MB]", k.name, k.count, k.total / MB)));
		return text.toString();
	}
}
