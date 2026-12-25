// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.LongUnaryOperator;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * The functions of our native library (src/main/native), which talks to Metal. Addresses cross as long. Errors are texts: what
 * makes a program or a pipeline throws with Metal's own words.
 */
final class Native {
	private static final int TEXT = 8192;
	private static final SymbolLookup LIBRARY = SymbolLookup.libraryLookup(unpack(), Arena.global());

	private static final MethodHandle START = call("mu_start", "illi");
	private static final MethodHandle PROGRAM = call("mu_program", "llili");
	private static final MethodHandle KERNEL = call("mu_kernel", "lllli");
	private static final MethodHandle PIPELINE = call("mu_pipeline", "llllllli");
	private static final MethodHandle LARGEST_BUFFER = call("mu_largest_buffer", "l");
	private static final MethodHandle MEMORY_USED = call("mu_memory_used", "l");
	private static final MethodHandle RELEASE = call("mu_release", "vl");
	private static final MethodHandle BUFFER_NEW = call("mu_buffer", "lli");
	private static final MethodHandle BUFFER_ADDRESS = quick("mu_buffer_address", "ll");
	private static final MethodHandle TEXTURE_NEW = call("mu_texture", "liiiiiii");
	private static final MethodHandle TEXTURE_LEVELS = call("mu_texture_levels", "llii");
	private static final MethodHandle TEXTURE_OF_BUFFER = call("mu_texture_of_buffer", "llliii");
	private static final MethodHandle SAMPLER_NEW = call("mu_sampler", "liiiiiifi");
	private static final MethodHandle COMPILED = call("mu_compiled", "vl");
	private static final MethodHandle KERNEL_WIDTH = call("mu_kernel_width", "il");
	private static final MethodHandle DEPTH_TEST = call("mu_depth_test", "lii");
	private static final MethodHandle PASS = call("mu_pass", "iilllifii");
	private static final MethodHandle LOSE = quick("mu_lose", "vl");
	private static final MethodHandle SEND = call("mu_send", "l");
	private static final MethodHandle NOTHING_RECORDED = quick("mu_nothing_recorded", "i");
	private static final MethodHandle DONE = quick("mu_done", "il");
	private static final MethodHandle AWAIT = call("mu_wait", "vl");
	private static final MethodHandle STARTED = call("mu_started", "dl");
	private static final MethodHandle ENDED = call("mu_ended", "dl");
	private static final MethodHandle TIME = call("mu_time", "ii");
	private static final MethodHandle TIMED = quick("mu_timed", "i");
	private static final MethodHandle TAKE_MARKS = call("mu_take_marks", "l");
	private static final MethodHandle READ_MARKS = call("mu_read_marks", "vlil");
	private static final MethodHandle USE_PIPELINE = quick("mu_use_pipeline", "vlliiffi");
	private static final MethodHandle USE_BUFFER = quick("mu_use_buffer", "vill");
	private static final MethodHandle USE_BYTES = quick("mu_use_bytes", "vili");
	private static final MethodHandle USE_TEXTURE = quick("mu_use_texture", "vil");
	private static final MethodHandle USE_SAMPLER = quick("mu_use_sampler", "vil");
	private static final MethodHandle USE_VERTICES = quick("mu_use_vertices", "vill");
	private static final MethodHandle USE_INDICES = quick("mu_use_indices", "vli");
	private static final MethodHandle VIEW = quick("mu_view", "viiii");
	private static final MethodHandle CROP = quick("mu_crop", "viiii");
	private static final MethodHandle DRAW = quick("mu_draw", "viiii");
	private static final MethodHandle DRAW_INDEXED = quick("mu_draw_indexed", "viiiii");
	private static final MethodHandle DRAWS = quick("mu_draws", "vliii");
	private static final MethodHandle DRAWS_INDEXED = quick("mu_draws_indexed", "vliii");
	private static final MethodHandle DRAWS_APART = quick("mu_draws_apart", "vlli");
	private static final MethodHandle DRAWS_INDEXED_APART = quick("mu_draws_indexed_apart", "vllli");
	private static final MethodHandle DRAWS_FROM = quick("mu_draws_from", "vllii");
	private static final MethodHandle COMPUTE = call("mu_compute", "i");
	private static final MethodHandle COMPUTE_KERNEL = quick("mu_compute_kernel", "vl");
	private static final MethodHandle COMPUTE_TEXTURE = quick("mu_compute_texture", "vil");
	private static final MethodHandle COMPUTE_BUFFER = quick("mu_compute_buffer", "vill");
	private static final MethodHandle COMPUTE_BYTES = quick("mu_compute_bytes", "vili");
	private static final MethodHandle COMPUTE_RUN = quick("mu_compute_run", "viiiiiii");
	private static final MethodHandle COPY = call("mu_copy", "vlllll");
	private static final MethodHandle COPY_IN = call("mu_copy_in", "vlliliiiiiii");
	private static final MethodHandle COPY_OUT = call("mu_copy_out", "vliiiiilli");
	private static final MethodHandle COPY_PICTURE = call("mu_copy_picture", "vliiliiiii");
	private static final MethodHandle MAKE_MIPS = call("mu_make_mips", "vl");
	private static final MethodHandle ZERO_BUFFER = call("mu_zero_buffer", "vl");
	private static final MethodHandle ZERO_TEXTURE = call("mu_zero_texture", "vli");
	private static final MethodHandle UPSCALER = call("mu_upscaler", "lll");
	private static final MethodHandle UPSCALE = call("mu_upscale", "vlll");
	private static final MethodHandle WINDOW = call("mu_window", "vliiii");
	private static final MethodHandle WINDOW_IMAGE = call("mu_window_image", "ll");
	private static final MethodHandle WORTH_SHOWING = call("mu_worth_showing", "id");
	private static final MethodHandle SHOW = call("mu_show", "vll");
	private static final MethodHandle SHOW_AT_LEAST = call("mu_show_at_least", "vd");
	private static final MethodHandle COUNT_SHOWS = call("mu_count_shows", "v");
	private static final MethodHandle SHOWS = call("mu_shows", "l");
	private static final MethodHandle LATE_SHOWS = call("mu_late_shows", "l");
	private static final MethodHandle SLEEP = call("mu_sleep", "vl");
	private static final MethodHandle STAY_AWAKE = call("mu_stay_awake", "vi");
	private static final MethodHandle SCREEN_RATE = call("mu_screen_rate", "i");
	private static final MethodHandle SCREEN_SCALE = call("mu_screen_scale", "i");

	private Native() {
	}

	/** The library has to be a file for macOS to load it. It may go as soon as it is loaded. */
	private static Path unpack() {
		String name = "libosxshader.dylib";
		IOException problem = null;
		for (Path folder : new Path[] {Path.of(System.getProperty("java.io.tmpdir")), FabricLoader.getInstance().getGameDir()}) {
			try (InputStream packed = Native.class.getResourceAsStream("/natives/" + name)) {
				if (packed == null) throw new IOException("our mod file has no " + name);
				Path file = Files.createTempFile(folder, "osxshader-", ".dylib");
				Files.write(file, packed.readAllBytes());
				file.toFile().deleteOnExit();
				return file;
			} catch (IOException e) {
				if (problem != null) e.addSuppressed(problem);
				problem = e;
			}
		}
		throw new IllegalStateException("Our Metal library could be written neither to the folder for temporary files nor to the game's: " + problem, problem);
	}

	/** shape: what comes back, then what goes in: v nothing, i int, l long, f float, d double. */
	private static MethodHandle call(String name, String shape, Linker.Option... options) {
		MemoryLayout[] in = shape.substring(1).chars().mapToObj(Native::layout).toArray(MemoryLayout[]::new);
		FunctionDescriptor form = shape.charAt(0) == 'v' ? FunctionDescriptor.ofVoid(in) : FunctionDescriptor.of(layout(shape.charAt(0)), in);
		return Linker.nativeLinker().downcallHandle(LIBRARY.findOrThrow(name), form, options);
	}

	/** For functions that are called for every draw and never wait: Java skips its preparations for a long absence. */
	private static MethodHandle quick(String name, String shape) {
		return call(name, shape, Linker.Option.critical(false));
	}

	private static MemoryLayout layout(int letter) {
		return switch (letter) {
			case 'i' -> ValueLayout.JAVA_INT;
			case 'l' -> ValueLayout.JAVA_LONG;
			case 'f' -> ValueLayout.JAVA_FLOAT;
			case 'd' -> ValueLayout.JAVA_DOUBLE;
			default -> throw new IllegalArgumentException("No type " + (char) letter);
		};
	}

	private static RuntimeException unexpected(Throwable t) {
		if (t instanceof Error e) throw e;
		return t instanceof RuntimeException r ? r : new IllegalStateException(t);
	}

	/** make gets room for a text, and returns 0 after writing there why it made nothing. */
	private static long orExplain(String what, LongUnaryOperator make) {
		long text = MemoryUtil.nmemCallocChecked(TEXT, 1);
		try {
			long made = make.applyAsLong(text);
			if (made == 0) throw new IllegalStateException(what + ": " + MemoryUtil.memUTF8(text));
			return made;
		} finally {
			MemoryUtil.nmemFree(text);
		}
	}

	/** Starts Metal; the name of the graphics chip. pictures: the source of picture.metal. */
	static String start(String pictures) {
		String[] name = new String[1];
		orExplain("Metal didn't start", text -> {
			byte[] source = (pictures + '\0').getBytes(StandardCharsets.UTF_8);
			long copy = MemoryUtil.nmemAllocChecked(source.length);
			try {
				MemoryUtil.memByteBuffer(copy, source.length).put(source);
				int started = (int) START.invokeExact(copy, text, TEXT);
				name[0] = MemoryUtil.memUTF8(text);
				return started;
			} catch (Throwable t) {
				throw unexpected(t);
			} finally {
				MemoryUtil.nmemFree(copy);
			}
		});
		return name[0];
	}

	/** Compiles Metal source; how: see mu_program. */
	static long program(String what, String source, int how) {
		var copy = MemoryUtil.memUTF8(source);
		try {
			return orExplain(what, text -> {
				try {
					return (long) PROGRAM.invokeExact(MemoryUtil.memAddress(copy), how, text, TEXT);
				} catch (Throwable t) {
					throw unexpected(t);
				}
			});
		} finally {
			MemoryUtil.memFree(copy);
		}
	}

	static long kernel(long program, String name) {
		return orExplain(name, text -> {
			try (MemoryStack stack = MemoryStack.stackPush()) {
				return (long) KERNEL.invokeExact(program, MemoryUtil.memAddress(stack.UTF8(name)), text, TEXT);
			} catch (Throwable t) {
				throw unexpected(t);
			}
		});
	}

	static long pipeline(String what, long vertex, String vertexName, long fragment, String fragmentName, long description) {
		return orExplain(what, text -> {
			try (MemoryStack stack = MemoryStack.stackPush()) {
				long v = MemoryUtil.memAddress(stack.UTF8(vertexName)), f = MemoryUtil.memAddress(stack.UTF8(fragmentName));
				return (long) PIPELINE.invokeExact(vertex, v, fragment, f, description, text, TEXT);
			} catch (Throwable t) {
				throw unexpected(t);
			}
		});
	}

	static long largestBuffer() {
		try {
			return (long) LARGEST_BUFFER.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long memoryUsed() {
		try {
			return (long) MEMORY_USED.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void release(long object) {
		try {
			RELEASE.invokeExact(object);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long bufferNew(long size, boolean chipOnly) {
		try {
			return (long) BUFFER_NEW.invokeExact(size, chipOnly ? 1 : 0);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long bufferAddress(long buffer) {
		try {
			return (long) BUFFER_ADDRESS.invokeExact(buffer);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long textureNew(int kind, int format, int width, int height, int depth, int mips, int usage) {
		try {
			return (long) TEXTURE_NEW.invokeExact(kind, format, width, height, depth, mips, usage);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long textureLevels(long texture, int first, int count) {
		try {
			return (long) TEXTURE_LEVELS.invokeExact(texture, first, count);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long textureOfBuffer(long buffer, long offset, int format, int texels, int texelSize) {
		try {
			return (long) TEXTURE_OF_BUFFER.invokeExact(buffer, offset, format, texels, texelSize);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long samplerNew(int across, int down, int small, int large, int mip, int anisotropy, float lastLevel, int compare) {
		try {
			return (long) SAMPLER_NEW.invokeExact(across, down, small, large, mip, anisotropy, lastLevel, compare);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void compiled(long four) {
		try {
			COMPILED.invokeExact(four);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static int kernelWidth(long kernel) {
		try {
			return (int) KERNEL_WIDTH.invokeExact(kernel);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long depthTest(int compare, boolean write) {
		try {
			return (long) DEPTH_TEST.invokeExact(compare, write ? 1 : 0);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static boolean pass(int colours, long images, long starts, long depth, boolean fillDepth, float depthValue, int width, int height) {
		try {
			return (int) PASS.invokeExact(colours, images, starts, depth, fillDepth ? 1 : 0, depthValue, width, height) != 0;
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void lose(long texture) {
		try {
			LOSE.invokeExact(texture);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long send() {
		try {
			return (long) SEND.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static boolean nothingRecorded() {
		try {
			return (int) NOTHING_RECORDED.invokeExact() != 0;
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static boolean done(long frame) {
		try {
			return (int) DONE.invokeExact(frame) != 0;
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void await(long frame) {
		try {
			AWAIT.invokeExact(frame);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static double started(long frame) {
		try {
			return (double) STARTED.invokeExact(frame);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static double ended(long frame) {
		try {
			return (double) ENDED.invokeExact(frame);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static boolean time(int passes) {
		try {
			return (int) TIME.invokeExact(passes) != 0;
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static int timed() {
		try {
			return (int) TIMED.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long takeMarks() {
		try {
			return (long) TAKE_MARKS.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void readMarks(long marks, int count, long micros) {
		try {
			READ_MARKS.invokeExact(marks, count, micros);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void usePipeline(long pipeline, long depthTest, boolean hideBacks, boolean lines, float bias, float slopeBias, int shape) {
		try {
			USE_PIPELINE.invokeExact(pipeline, depthTest, hideBacks ? 1 : 0, lines ? 1 : 0, bias, slopeBias, shape);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void useBuffer(int slot, long buffer, long offset) {
		try {
			USE_BUFFER.invokeExact(slot, buffer, offset);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void useBytes(int slot, long bytes, int length) {
		try {
			USE_BYTES.invokeExact(slot, bytes, length);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void useTexture(int slot, long texture) {
		try {
			USE_TEXTURE.invokeExact(slot, texture);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void useSampler(int slot, long sampler) {
		try {
			USE_SAMPLER.invokeExact(slot, sampler);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void useVertices(int slot, long buffer, long offset) {
		try {
			USE_VERTICES.invokeExact(slot, buffer, offset);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void useIndices(long buffer, boolean wide) {
		try {
			USE_INDICES.invokeExact(buffer, wide ? 1 : 0);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void view(int x, int y, int width, int height) {
		try {
			VIEW.invokeExact(x, y, width, height);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void crop(int x, int y, int width, int height) {
		try {
			CROP.invokeExact(x, y, width, height);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void draw(int first, int count, int firstInstance, int instances) {
		try {
			DRAW.invokeExact(first, count, firstInstance, instances);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void drawIndexed(int first, int count, int vertexOffset, int firstInstance, int instances) {
		try {
			DRAW_INDEXED.invokeExact(first, count, vertexOffset, firstInstance, instances);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void draws(long list, int count, int firstInstance, int instances) {
		try {
			DRAWS.invokeExact(list, count, firstInstance, instances);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void drawsIndexed(long list, int count, int firstInstance, int instances) {
		try {
			DRAWS_INDEXED.invokeExact(list, count, firstInstance, instances);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void drawsApart(long first, long count, int draws) {
		try {
			DRAWS_APART.invokeExact(first, count, draws);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void drawsIndexedApart(long offsets, long counts, long vertexOffsets, int draws) {
		try {
			DRAWS_INDEXED_APART.invokeExact(offsets, counts, vertexOffsets, draws);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void drawsFrom(long list, long offset, int draws, boolean withIndices) {
		try {
			DRAWS_FROM.invokeExact(list, offset, draws, withIndices ? 1 : 0);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static boolean compute() {
		try {
			return (int) COMPUTE.invokeExact() != 0;
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void computeKernel(long kernel) {
		try {
			COMPUTE_KERNEL.invokeExact(kernel);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void computeTexture(int slot, long texture) {
		try {
			COMPUTE_TEXTURE.invokeExact(slot, texture);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void computeBuffer(int slot, long buffer, long offset) {
		try {
			COMPUTE_BUFFER.invokeExact(slot, buffer, offset);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void computeBytes(int slot, long bytes, int length) {
		try {
			COMPUTE_BYTES.invokeExact(slot, bytes, length);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void computeRun(boolean inGroups, int x, int y, int z, int groupX, int groupY, int groupZ) {
		try {
			COMPUTE_RUN.invokeExact(inGroups ? 1 : 0, x, y, z, groupX, groupY, groupZ);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void copy(long from, long fromOffset, long to, long toOffset, long length) {
		try {
			COPY.invokeExact(from, fromOffset, to, toOffset, length);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void copyIn(long from, long offset, int row, long to, int slice, int mip, int x, int y, int width, int height, int depth) {
		try {
			COPY_IN.invokeExact(from, offset, row, to, slice, mip, x, y, width, height, depth);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void copyOut(long from, int mip, int x, int y, int width, int height, long to, long offset, int row) {
		try {
			COPY_OUT.invokeExact(from, mip, x, y, width, height, to, offset, row);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void copyPicture(long from, int fromX, int fromY, long to, int x, int y, int width, int height, int mip) {
		try {
			COPY_PICTURE.invokeExact(from, fromX, fromY, to, x, y, width, height, mip);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void makeMips(long texture) {
		try {
			MAKE_MIPS.invokeExact(texture);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void zeroBuffer(long buffer) {
		try {
			ZERO_BUFFER.invokeExact(buffer);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void zeroTexture(long texture, int pixelSize) {
		try {
			ZERO_TEXTURE.invokeExact(texture, pixelSize);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long upscaler(long from, long to) {
		try {
			return (long) UPSCALER.invokeExact(from, to);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void upscale(long scaler, long from, long to) {
		try {
			UPSCALE.invokeExact(scaler, from, to);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void window(long layer, int width, int height, boolean wait, boolean sharp) {
		try {
			WINDOW.invokeExact(layer, width, height, wait ? 1 : 0, sharp ? 1 : 0);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long windowImage(long layer) {
		try {
			return (long) WINDOW_IMAGE.invokeExact(layer);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static boolean worthShowing(double spare) {
		try {
			return (int) WORTH_SHOWING.invokeExact(spare) != 0;
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void show(long image, long picture) {
		try {
			SHOW.invokeExact(image, picture);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void showAtLeast(double seconds) {
		try {
			SHOW_AT_LEAST.invokeExact(seconds);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void countShows() {
		try {
			COUNT_SHOWS.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long shows() {
		try {
			return (long) SHOWS.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static long lateShows() {
		try {
			return (long) LATE_SHOWS.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void sleep(long nanos) {
		try {
			SLEEP.invokeExact(nanos);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static void stayAwake(boolean on) {
		try {
			STAY_AWAKE.invokeExact(on ? 1 : 0);
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static int screenRate() {
		try {
			return (int) SCREEN_RATE.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}

	static int screenScale() {
		try {
			return (int) SCREEN_SCALE.invokeExact();
		} catch (Throwable t) {
			throw unexpected(t);
		}
	}
}
