// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.device.DeviceFeatures;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceLimits;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.HintsAndWorkarounds;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.GpuDeviceBackend;
import com.mojang.renderpearl.backend.api.GpuSurfaceBackend;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/** The graphics chip, and everything the game makes on it. */
final class MetalDevice implements GpuDeviceBackend {
	private final MetalEncoder encoder;
	private final DeviceInfo info;

	MetalDevice() {
		this.info = describe(Native.start(pictures()), Native.largestBuffer());
		this.encoder = new MetalEncoder();
	}

	private static String pictures() {
		try (InputStream file = MetalDevice.class.getResourceAsStream("/osxshader/metal/picture.metal")) {
			return new String(file.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static DeviceInfo describe(String name, long largestBuffer) {
		int anisotropy = 16, uniformAlignment = 256, textureSize = 16384, drawsAtOnce = 8, any = Integer.MAX_VALUE;
		// (several draws in one call are a loop on our side, so every form of it works)
		boolean dxgi = false, wireframe = true, drawParameters = true, multiInterleaved = true, multiSeparate = true, multiIndirect = true, indirect = true,
			firstInstance = true, staysMapped = true;
		boolean slowWrites = false, anisotropyTrouble = false, depthMustBeWritten = true, indirectTrouble = false;
		return new DeviceInfo(name, "Apple", "OSXShader", true, "Metal", 1,
			new DeviceLimits(anisotropy, uniformAlignment, textureSize, largestBuffer, any, drawsAtOnce, any),
			new DeviceFeatures(dxgi, wireframe, drawParameters, multiInterleaved, multiSeparate, multiIndirect, indirect, firstInstance, staysMapped),
			Set.of(MetalSampler.COMPARES_DEPTH), new HintsAndWorkarounds(slowWrites, anisotropyTrouble, depthMustBeWritten, indirectTrouble), DeviceType.INTEGRATED);
	}

	@Override
	public DeviceInfo getDeviceInfo() {
		return this.info;
	}

	@Override
	public GpuSurfaceBackend createSurface(long window, BooleanSupplier minimised, boolean dxgi) {
		return new MetalSurface(this.encoder, window);
	}

	@Override
	public CommandEncoderBackend createCommandEncoder() {
		return this.encoder;
	}

	@Override
	public GpuSampler createSampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int anisotropy, OptionalDouble maxLod) {
		return MetalSampler.make(u, v, min, mag, anisotropy, maxLod, false);
	}

	@Override
	public GpuTexture createTexture(@Nullable String label, @GpuTexture.Usage int usage, GpuFormat format, int width, int height, int layers, int mips) {
		int kind = (usage & GpuTexture.USAGE_CUBEMAP_COMPATIBLE) != 0 ? MetalTexture.CUBE : MetalTexture.FLAT;
		return MetalTexture.make(this.encoder, label == null ? "" : label, usage, format, width, height, layers, mips, kind, false);
	}

	@Override
	public GpuTextureView createTextureView(GpuTexture texture, int firstMip, int mips) {
		return new MetalTexture.View((MetalTexture) texture, firstMip, mips);
	}

	@Override
	public GpuBuffer createBuffer(@Nullable Supplier<String> label, @GpuBuffer.Usage int usage, long size) {
		MetalBuffer buffer = new MetalBuffer(this.encoder, Native.bufferNew(size, false), usage, size, label);
		GpuMemory.remember(buffer);
		return buffer;
	}

	@Override
	public GpuBuffer createBuffer(@Nullable Supplier<String> label, @GpuBuffer.Usage int usage, ByteBuffer contents) {
		GpuBuffer buffer = this.createBuffer(label, usage, contents.remaining());
		MemoryUtil.memCopy(MemoryUtil.memAddress(contents), ((MetalBuffer) buffer).address, contents.remaining());
		return buffer;
	}

	/** Runs on one of the game's worker threads, where Metal may compile too. */
	@Override
	public BackendRenderPipeline.Pending compilePipeline(CompiledRenderPipeline.CreateInfo wanted) {
		BackendRenderPipeline made = new MetalPipeline(this.encoder, wanted);
		return () -> made;
	}

	/** Only the game's own profiler asks for these times; it gets none. */
	@Override
	public GpuQueryPool createTimestampQueryPool(int size) {
		return new GpuQueryPool() {
			@Override
			public int size() {
				return size;
			}

			@Override
			public OptionalLong getValue(int index) {
				return OptionalLong.empty();
			}

			@Override
			public OptionalLong[] getValues(int first, int count) {
				OptionalLong[] none = new OptionalLong[count];
				Arrays.setAll(none, this::getValue);
				return none;
			}

			@Override
			public void close() {
			}
		};
	}

	@Override
	public long getTimestampCalibrationOffset() {
		return 0;
	}

	@Override
	public List<String> getLastDebugMessages() {
		return List.of();
	}

	@Override
	public boolean isDebuggingEnabled() {
		return false;
	}

	@Override
	public void close() {
		this.encoder.waitIdle();
	}
}
