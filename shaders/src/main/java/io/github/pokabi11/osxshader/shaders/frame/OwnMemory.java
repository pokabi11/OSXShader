// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.GpuFormat;
import io.github.pokabi11.osxshader.metal.backend.Resources;
import io.github.pokabi11.osxshader.shaders.translate.Translator;
import io.github.pokabi11.osxshader.shaders.library.pack.PackException;
import io.github.pokabi11.osxshader.shaders.library.pack.PackProperties;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Images and buffers that a pack keeps for itself; only its programs write and read them. In shaders.properties:
 * <pre>
 * image.NAME = SAMPLER FORMAT INTERNAL_FORMAT TYPE CLEAR RELATIVE WIDTH HEIGHT [DEPTH]
 * bufferObject.NUMBER = BYTES                          (or, for each pixel of the screen: BYTES true WIDTH HEIGHT)
 * </pre>
 * Each is made when a program first asks for it. Those that depend on the size of the screen are made anew when that changes.
 */
final class OwnMemory implements AutoCloseable {
	private static final int LARGEST_FLAT = 16384, LARGEST_DEEP = 2048;
	private static final long MOST_BYTES = 256L << 20;

	/** size: for each direction; parts of the screen if relative. */
	private record Image(String name, String sampler, String kind, GpuFormat format, boolean cleared, boolean relative, float[] size) {
		static Image read(String name, String text) throws PackException {
			String[] words = text.strip().split("\\s+");
			if (words.length < 8 || words.length > 9) throw new PackException("image." + name + " needs a sampler, three words for the format, two for clear and relative, and 2 or 3 sizes");
			float[] size = new float[words.length - 6];
			for (int i = 0; i < size.length; i++) size[i] = Float.parseFloat(words[6 + i]);
			String kind = words[2].toUpperCase(Locale.ROOT);
			return new Image(name, words[0], kind, Formats.of(kind), words[4].equalsIgnoreCase("true"), words[5].equalsIgnoreCase("true"), size);
		}

		boolean deep() {
			return !this.relative && this.size.length == 3;
		}

		/** The word for the format in the shader. Three channels are kept as four. */
		String word() {
			if (this.kind.equals("R11F_G11F_B10F") || this.kind.equals("RG11B10F")) return "r11f_g11f_b10f";
			return this.kind.replaceFirst("^RGB(?=\\d+(F|_SNORM|I|UI)?$)", "RGBA").toLowerCase(Locale.ROOT);
		}

		long make(int screenWidth, int screenHeight) {
			int width = this.relative ? Math.max(1, Math.round(this.size[0] * screenWidth)) : (int) this.size[0];
			int height = this.relative ? Math.max(1, Math.round(this.size[1] * screenHeight)) : (int) this.size[1];
			int depth = this.deep() ? (int) this.size[2] : 1, largest = this.deep() ? LARGEST_DEEP : LARGEST_FLAT;
			// (Metal ends the game when it is asked for more than it can do)
			if (Math.min(width, Math.min(height, depth)) < 1 || Math.max(width, Math.max(height, depth)) > largest
				|| (long) width * height * depth * this.format.blockSize() > MOST_BYTES)
				throw new UnsupportedOperationException("The image " + this.name + " would be " + width + " x " + height + " x " + depth + ", which is too large or nothing");
			return Resources.image(this.format, this.deep(), width, height, depth);
		}
	}

	private record Buffer(int number, long bytes, float across, float down) {
		static Buffer read(int number, String text) {
			String[] words = text.strip().split("\\s+");
			boolean relative = words.length == 4 && words[1].equalsIgnoreCase("true");
			return new Buffer(number, Long.parseLong(words[0]), relative ? Float.parseFloat(words[2]) : 0, relative ? Float.parseFloat(words[3]) : 0);
		}

		boolean relative() {
			return this.across > 0;
		}

		long make(int screenWidth, int screenHeight) {
			double size = this.relative() ? (double) this.bytes * Math.round(this.across * screenWidth) * Math.round(this.down * screenHeight) : this.bytes;
			long made = size < Long.MAX_VALUE ? Resources.buffer(Math.max(16, (long) size)) : 0;
			if (made == 0) throw new UnsupportedOperationException("There is no room for the buffer " + this.number + " of " + (long) size + " bytes");
			return made;
		}
	}

	/** By its own name and by its sampler's. */
	private final Map<String, Image> images = new HashMap<>();
	private final Map<Integer, Buffer> buffers = new HashMap<>();
	private final Map<Record, Long> made = new HashMap<>();
	private int screenWidth, screenHeight;

	OwnMemory(PackProperties properties) throws PackException {
		for (Image image : images(properties)) {
			this.images.put(image.name, image);
			this.images.put(image.sampler, image);
		}
		for (var line : properties.values().entrySet())
			if (line.getKey().startsWith("bufferObject.")) {
				int number = Integer.parseInt(line.getKey().substring("bufferObject.".length()).strip());
				this.buffers.put(number, Buffer.read(number, line.getValue()));
			}
	}

	private static List<Image> images(PackProperties properties) throws PackException {
		List<Image> images = new ArrayList<>();
		for (var line : properties.values().entrySet())
			if (line.getKey().startsWith("image.")) images.add(Image.read(line.getKey().substring("image.".length()), line.getValue()));
		return images;
	}

	/** What has to be known of it to translate the pack's programs. */
	static Translator.Pictures declared(PackProperties properties) throws PackException {
		List<Image> images = images(properties);
		return new Translator.Pictures(images.stream().collect(Collectors.toMap(Image::name, Image::word)),
			images.stream().map(Image::sampler).collect(Collectors.toSet()));
	}

	void beginFrame(int width, int height) {
		if (width != this.screenWidth || height != this.screenHeight) {
			this.made.entrySet().removeIf(entry -> {
				boolean old = entry.getKey() instanceof Image image ? image.relative : ((Buffer) entry.getKey()).relative();
				if (old) Resources.release(entry.getValue());
				return old;
			});
			this.screenWidth = width;
			this.screenHeight = height;
		}
		this.made.forEach((thing, handle) -> {
			if (thing instanceof Image image && image.cleared) Resources.zero(handle, image.format);
		});
	}

	boolean hasImage(String name) {
		return this.images.containsKey(name);
	}

	/** 0 if the pack has none of that name. */
	long image(String name) {
		Image image = this.images.get(name);
		return image == null ? 0 : this.made.computeIfAbsent(image, i -> image.make(this.screenWidth, this.screenHeight));
	}

	long buffer(int number) {
		Buffer buffer = this.buffers.get(number);
		return buffer == null ? 0 : this.made.computeIfAbsent(buffer, b -> buffer.make(this.screenWidth, this.screenHeight));
	}

	@Override
	public void close() {
		this.made.values().forEach(Resources::release);
		this.made.clear();
	}
}
