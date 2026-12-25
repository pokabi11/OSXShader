// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuSampler;
import io.github.pokabi11.osxshader.metal.backend.Resources;
import io.github.pokabi11.osxshader.shaders.library.pack.Pack;
import io.github.pokabi11.osxshader.shaders.library.pack.PackProperties;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/**
 * Pictures that come with a pack, and which of a program's own they stand in for. In shaders.properties:
 * <pre>
 * texture.STAGE.SAMPLER = textures/water.png                   (or one of the game's: minecraft:textures/environment/clouds.png)
 * texture.STAGE.SAMPLER = table.dat TEXTURE_3D RGB16F 32 64 32 RGB HALF_FLOAT        (bare numbers: how they are to be read)
 * texture.noise = textures/noise.png
 * customTexture.SAMPLER = textures/any.png
 * </pre>
 */
final class PackFiles implements AutoCloseable {
	private static final Pattern OF_THE_GAME = Pattern.compile("[a-z0-9_.-]+:.+"), SMOOTH = Pattern.compile("\"blur\"\\s*:\\s*true"), NOT_REPEATED = Pattern.compile("\"clamp\"\\s*:\\s*true");
	private static final String EVERYWHERE = "";
	/** Metal ends the game when it is asked for more. */
	private static final int LARGEST_FLAT = 16384, LARGEST_DEEP = 2048;
	private static final long MOST_BYTES = 256L << 20;

	/** One line of the properties: where a picture belongs and which it is. */
	record Line(String stage, String sampler, String what) {
	}

	/** One read from the disk. depth: 0 if it is flat. */
	record Pixels(GpuFormat format, int width, int height, int depth, ByteBuffer bytes, boolean smooth, boolean repeated) {
	}

	/** Ready to be read by programs. */
	record Made(Picture picture, GpuSampler how) {
	}

	private record Place(String stage, String sampler, boolean deep) {
	}

	private final Map<Place, Made> made = new HashMap<>();
	private final GpuDevice device;
	private final Samplers samplers;
	final Made noise, white, black, even;

	/** read: what {@link #read} could do beforehand. */
	PackFiles(GpuDevice device, Samplers samplers, Pack pack, PackProperties properties, Map<Line, Pixels> read, int noiseSize) {
		this.device = device;
		this.samplers = samplers;
		for (Line line : lines(properties)) {
			try {
				Pixels pixels = read.get(line);
				if (pixels == null) pixels = read(pack, line.what);
				this.made.put(new Place(line.stage, line.sampler, pixels.depth > 0), this.upload(line.what, pixels));
			} catch (IOException | RuntimeException failure) {
				LoggerFactory.getLogger("osxshader").warn("The pack's picture for {} can't be used: {}", line.sampler, failure.toString());
			}
		}
		this.white = this.single("white", 0xFFFFFFFF);
		this.black = this.single("black", 0xFF000000);
		this.even = this.single("even", 0xFFFF8080);
		Made theirs = this.made.get(new Place(EVERYWHERE, "noise", false));
		this.noise = theirs != null ? theirs : this.noise(Math.clamp(noiseSize, 1, 4096));
	}

	private static List<Line> lines(PackProperties properties) {
		List<Line> lines = new ArrayList<>();
		properties.values().forEach((name, value) -> {
			String[] parts = name.split("\\.");
			// (what comes after the sampler, as in colortex6.1, means nothing)
			if (parts[0].equals("texture") && parts.length > 2) lines.add(new Line(parts[1], parts[2], value.strip()));
			else if (name.equals("texture.noise") || parts[0].equals("customTexture") && parts.length == 2) lines.add(new Line(EVERYWHERE, parts[1], value.strip()));
		});
		return lines;
	}

	/** Any thread. Without those that can't be read now: the game's own are not there yet when it starts. */
	static Map<Line, Pixels> read(Pack pack, PackProperties properties) {
		Map<Line, Pixels> read = new HashMap<>();
		for (Line line : lines(properties)) {
			try {
				read.put(line, read(pack, line.what));
			} catch (IOException | RuntimeException later) {
				// (tried once more when it is needed, and then it is reported)
			}
		}
		return read;
	}

	private static Pixels read(Pack pack, String what) throws IOException {
		String[] words = what.split("\\s+");
		String meta = words[0].replaceFirst("^/", "") + ".mcmeta";
		String wishes = !OF_THE_GAME.matcher(words[0]).matches() && pack.contains(meta) ? pack.text(meta) : "";
		boolean smooth = SMOOTH.matcher(wishes).find(), repeated = !NOT_REPEATED.matcher(wishes).find();
		byte[] file = bytes(pack, words[0]);
		if (words.length > 1) return numbers(words, file, smooth, repeated);
		try (NativeImage image = NativeImage.read(file)) {
			if (Math.max(image.getWidth(), image.getHeight()) > LARGEST_FLAT) throw new IOException("it is too large");
			ByteBuffer pixels = ByteBuffer.allocateDirect(image.getWidth() * image.getHeight() * 4).order(ByteOrder.LITTLE_ENDIAN);
			pixels.asIntBuffer().put(image.getPixelsABGR());
			return new Pixels(GpuFormat.RGBA8_UNORM, image.getWidth(), image.getHeight(), 0, pixels, smooth, repeated);
		}
	}

	private static byte[] bytes(Pack pack, String path) throws IOException {
		if (!OF_THE_GAME.matcher(path).matches()) return pack.bytes(path);
		try (var file = Minecraft.getInstance().getResourceManager().open(Identifier.parse(path))) {
			return file.readAllBytes();
		}
	}

	/** words: file, kind, format to keep it in, 2 or 3 sizes, channels and type in the file. */
	private static Pixels numbers(String[] words, byte[] file, boolean smooth, boolean repeated) throws IOException {
		int sizes = switch (words[1]) {
			case "TEXTURE_2D", "TEXTURE_RECTANGLE" -> 2;
			case "TEXTURE_3D" -> 3;
			default -> throw new IOException("there is no " + words[1]);
		};
		if (words.length != sizes + 5) throw new IOException("it needs " + (sizes + 5) + " words");
		GpuFormat format = Formats.of(words[2]);
		int width = Integer.parseInt(words[3]), height = Integer.parseInt(words[4]), depth = sizes == 3 ? Integer.parseInt(words[5]) : 1;
		String order = words[sizes + 3].replace("_INTEGER", "").replace("RED", "R"), type = words[sizes + 4];
		int bytes = type.contains("BYTE") ? 1 : type.contains("SHORT") || type.contains("HALF") ? 2 : 4, given = order.length();
		int channels = (int) format.name().chars().takeWhile(Character::isLetter).count();
		if (format.blockSize() != channels * bytes) throw new IOException(type + " does not fit into " + words[2]);
		int largest = sizes == 3 ? LARGEST_DEEP : LARGEST_FLAT;
		long pixels = (long) width * height * depth;
		if (Math.min(width, Math.min(height, depth)) < 1 || Math.max(width, Math.max(height, depth)) > largest || pixels * format.blockSize() > MOST_BYTES)
			throw new IOException("its size is nothing or too large");
		if (file.length < pixels * given * bytes) throw new IOException("the file is too short");
		// (1 for a missing transparency, as the number is written)
		byte[] one = !format.name().endsWith("FLOAT") ? new byte[] {-1, -1, -1, -1} : bytes == 2 ? new byte[] {0, 0x3C} : new byte[] {0, 0, (byte) 0x80, 0x3F};
		int[] from = new int[channels];
		for (int i = 0; i < channels; i++) from[i] = order.indexOf("RGBA".charAt(i));
		ByteBuffer to = ByteBuffer.allocateDirect((int) pixels * format.blockSize());
		for (int at = 0; to.hasRemaining(); at += given * bytes)
			for (int i = 0; i < channels; i++) {
				if (from[i] >= 0) to.put(file, at + from[i] * bytes, bytes);
				else if (i == 3) to.put(one, 0, bytes);
				else to.put(new byte[bytes]);
			}
		return new Pixels(format, width, height, sizes == 3 ? depth : 0, to.flip(), smooth, repeated);
	}

	private Made upload(String name, Pixels pixels) {
		Picture picture;
		if (pixels.depth > 0) {
			picture = new Picture(this.device, Resources.volume("shader pack " + name, pixels.format, pixels.width, pixels.height, pixels.depth, pixels.bytes.duplicate()));
		} else {
			picture = new Picture(this.device, name, pixels.format, pixels.width, pixels.height, 1, false);
			this.device.createCommandEncoder().writeToTexture(picture.texture, pixels.bytes.duplicate(), 0, 0, 0, 0, pixels.width, pixels.height);
		}
		return new Made(picture, this.samplers.plain(pixels.smooth, pixels.repeated));
	}

	private Made single(String name, int colour) {
		ByteBuffer pixel = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0, colour);
		return this.upload(name, new Pixels(GpuFormat.RGBA8_UNORM, 1, 1, 0, pixel, true, false));
	}

	private Made noise(int size) {
		ByteBuffer pixels = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.LITTLE_ENDIAN);
		Random random = new Random(size);
		while (pixels.hasRemaining()) pixels.putInt(random.nextInt() | 0xFF000000);
		return this.upload("noise", new Pixels(GpuFormat.RGBA8_UNORM, size, size, 0, pixels.flip(), true, true));
	}

	/** What stands in for a sampler in a program, or null. deep: for a sampler3D. */
	@Nullable Made instead(String program, String sampler, boolean deep) {
		String stage = program.startsWith("gbuffers_") || program.equals("shadow") ? "gbuffers" : program.equals("final") ? "composite" : program.replaceFirst("\\d*(_[a-z])?$", "");
		Made here = this.made.get(new Place(stage, sampler, deep));
		return here != null ? here : this.made.get(new Place(EVERYWHERE, sampler, deep));
	}

	@Override
	public void close() {
		this.made.values().forEach(one -> one.picture.close());
		for (Made one : new Made[] {this.noise, this.white, this.black, this.even}) if (!this.made.containsValue(one)) one.picture.close();
		this.made.clear();
	}
}
