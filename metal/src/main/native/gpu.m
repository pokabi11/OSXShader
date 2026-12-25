// Original code of this project.
// The graphics chip, and what is made on it: memory, textures, samplers, programs.
#import "osxshader.h"
#include <stdatomic.h>

Gpu gpu;

void explain(NSError *problem, char *text, int room) {
	if (room > 0) strlcpy(text, problem ? problem.localizedDescription.UTF8String : "Metal gave no reason", room);
}

static id<MTLBuffer> fanCorners(void) {
	int triangles = FAN_CORNERS - 2;
	id<MTLBuffer> b = [gpu.device newBufferWithLength:triangles * 3 * sizeof(uint16_t) options:MTLResourceStorageModeShared];
	uint16_t *corner = b.contents;
	for (int t = 0; t < triangles; t++) {
		*corner++ = 0;
		*corner++ = (uint16_t) (t + 1);
		*corner++ = (uint16_t) (t + 2);
	}
	return b;
}

/// Starts Metal. text: the chip's name, or if 0 comes back, what went wrong.
int mu_start(const char *pictures, char *text, int room) {
	@autoreleasepool {
		NSError *problem = nil;
		gpu.device = MTLCreateSystemDefaultDevice();
		if (!gpu.device) {
			strlcpy(text, "this Mac has no Metal device", room);
			return 0;
		}
		gpu.queue = [gpu.device newCommandQueue];
		gpu.pictures = [gpu.device newLibraryWithSource:@(pictures) options:nil error:&problem];
		if (gpu.pictures) {
			MTLRenderPipelineDescriptor *show = [[MTLRenderPipelineDescriptor new] autorelease];
			show.vertexFunction = [[gpu.pictures newFunctionWithName:@"everywhere"] autorelease];
			show.fragmentFunction = [[gpu.pictures newFunctionWithName:@"upright"] autorelease];
			show.colorAttachments[0].pixelFormat = MTLPixelFormatBGRA8Unorm;
			gpu.show = [gpu.device newRenderPipelineStateWithDescriptor:show error:&problem];
		}
		if (!gpu.show) {
			explain(problem, text, room);
			return 0;
		}
		MTLDepthStencilDescriptor *replace = [[MTLDepthStencilDescriptor new] autorelease];
		replace.depthWriteEnabled = YES;
		gpu.replaceDepth = [gpu.device newDepthStencilStateWithDescriptor:replace];
		gpu.fan = fanCorners();
		strlcpy(text, gpu.device.name.UTF8String, room);
		return 1;
	}
}

long mu_largest_buffer(void) { return (long) gpu.device.maxBufferLength; }
long mu_memory_used(void) { return (long) gpu.device.currentAllocatedSize; }

void mu_release(id object) {
	@autoreleasepool {
		[object release];
	}
}

// Memory

/// chipOnly: memory the processor can't reach, else both share it. Shaders read whole structs, whose size is a multiple of 16.
id<MTLBuffer> mu_buffer(long size, int chipOnly) {
	if (size <= 0 || size > (long) gpu.device.maxBufferLength - 15) return nil;
	return [gpu.device newBufferWithLength:(size + 15) / 16 * 16 options:chipOnly ? MTLResourceStorageModePrivate : MTLResourceStorageModeShared];
}

void *mu_buffer_address(id<MTLBuffer> buffer) { return buffer.contents; }

/// kind: 0 flat, 1 cube, 2 volume. Nothing for a size Metal can't do (asked for it, it would end the program).
id<MTLTexture> mu_texture(int kind, int format, int width, int height, int depth, int mips, int usage) {
	int most = kind == 2 ? 2048 : 16384;
	if (width < 1 || height < 1 || depth < 1 || width > most || height > most || (kind == 2 && depth > most)) return nil;
	@autoreleasepool {
		static const MTLTextureType types[] = {MTLTextureType2D, MTLTextureTypeCube, MTLTextureType3D};
		MTLTextureDescriptor *d = [[MTLTextureDescriptor new] autorelease];
		d.textureType = types[kind];
		d.pixelFormat = format;
		d.width = width;
		d.height = height;
		d.depth = kind == 2 ? depth : 1;
		d.mipmapLevelCount = mips;
		d.usage = usage;
		d.storageMode = MTLStorageModePrivate;
		return [gpu.device newTextureWithDescriptor:d];
	}
}

id<MTLTexture> mu_texture_levels(id<MTLTexture> texture, int first, int count) {
	NSRange faces = NSMakeRange(0, texture.textureType == MTLTextureTypeCube ? 6 : 1);
	return [texture newTextureViewWithPixelFormat:texture.pixelFormat textureType:texture.textureType levels:NSMakeRange(first, count) slices:faces];
}

/// A stretch of a buffer that shaders read as a row of texels.
id<MTLTexture> mu_texture_of_buffer(id<MTLBuffer> buffer, long offset, int format, int texels, int texelSize) {
	@autoreleasepool {
		MTLTextureDescriptor *d = [MTLTextureDescriptor textureBufferDescriptorWithPixelFormat:format width:texels
			resourceOptions:buffer.resourceOptions usage:MTLTextureUsageShaderRead];
		return [buffer newTextureWithDescriptor:d offset:offset bytesPerRow:(NSUInteger) texels * texelSize];
	}
}

/// compare: 0 for none, else an MTLCompareFunction.
id<MTLSamplerState> mu_sampler(int across, int down, int small, int large, int mip, int anisotropy, float lastLevel, int compare) {
	@autoreleasepool {
		MTLSamplerDescriptor *d = [[MTLSamplerDescriptor new] autorelease];
		d.sAddressMode = across;
		d.tAddressMode = down;
		d.rAddressMode = across;
		d.minFilter = small;
		d.magFilter = large;
		d.mipFilter = mip;
		d.maxAnisotropy = anisotropy;
		d.lodMaxClamp = lastLevel;
		d.compareFunction = compare;
		return [gpu.device newSamplerStateWithDescriptor:d];
	}
}

// Programs

static _Atomic long programs, programNanos, pipelines, pipelineNanos;

static uint64_t now(void) { return clock_gettime_nsec_np(CLOCK_UPTIME_RAW); }

/// Programs made, nanoseconds that took, pipelines made, nanoseconds that took.
void mu_compiled(long *out) {
	out[0] = programs;
	out[1] = programNanos;
	out[2] = pipelines;
	out[3] = pipelineNanos;
}

/// how: bits 0-1 arithmetic (0 exact, 1 relaxed, 2 fast: neither NaN nor infinity), 4 same positions in every program that computes them
/// alike, 8 atomic operations on textures.
id<MTLLibrary> mu_program(const char *source, int how, char *text, int room) {
	static const MTLMathMode math[] = {MTLMathModeSafe, MTLMathModeRelaxed, MTLMathModeFast, MTLMathModeFast};
	@autoreleasepool {
		uint64_t start = now();
		NSError *problem = nil;
		MTLCompileOptions *o = [[MTLCompileOptions new] autorelease];
		o.languageVersion = how & 8 ? MTLLanguageVersion3_1 : MTLLanguageVersion3_0;
		o.mathMode = math[how & 3];
		o.mathFloatingPointFunctions = MTLMathFloatingPointFunctionsFast;
		o.preserveInvariance = (how & 4) != 0;
		id<MTLLibrary> made = [gpu.device newLibraryWithSource:@(source) options:o error:&problem];
		if (!made) explain(problem, text, room);
		programs++;
		programNanos += now() - start;
		return made;
	}
}

id<MTLComputePipelineState> mu_kernel(id<MTLLibrary> program, const char *name, char *text, int room) {
	@autoreleasepool {
		NSError *problem = nil;
		id<MTLFunction> function = [[program newFunctionWithName:@(name)] autorelease];
		id<MTLComputePipelineState> made = function ? [gpu.device newComputePipelineStateWithFunction:function error:&problem] : nil;
		if (!made) explain(problem, text, room);
		return made;
	}
}

int mu_kernel_width(id<MTLComputePipelineState> kernel) { return (int) kernel.threadExecutionWidth; }

id<MTLDepthStencilState> mu_depth_test(int compare, int write) {
	@autoreleasepool {
		MTLDepthStencilDescriptor *d = [[MTLDepthStencilDescriptor new] autorelease];
		d.depthCompareFunction = compare;
		d.depthWriteEnabled = write != 0;
		return [gpu.device newDepthStencilStateWithDescriptor:d];
	}
}

// How a pipeline is described: the head, then its colours, vertex buffers and vertex inputs (MetalPipeline.describe).
typedef struct { int colours, buffers, inputs, depthFormat, shape; } PipelineHead;
typedef struct { int format, writes, blends, from, to, how, alphaFrom, alphaTo, alphaHow; } PipelineColour;
typedef struct { int slot, stride, instances; } PipelineBuffer;
typedef struct { int number, slot, offset, format; } PipelineInput;

id<MTLRenderPipelineState> mu_pipeline(id<MTLLibrary> vertex, const char *vertexName, id<MTLLibrary> fragment, const char *fragmentName,
	const PipelineHead *head, char *text, int room) {
	const PipelineColour *colour = (const void *) (head + 1);
	const PipelineBuffer *buffer = (const void *) (colour + head->colours);
	const PipelineInput *input = (const void *) (buffer + head->buffers);
	@autoreleasepool {
		uint64_t start = now();
		MTLRenderPipelineDescriptor *d = [[MTLRenderPipelineDescriptor new] autorelease];
		d.vertexFunction = [[vertex newFunctionWithName:@(vertexName)] autorelease];
		d.fragmentFunction = [[fragment newFunctionWithName:@(fragmentName)] autorelease];
		d.depthAttachmentPixelFormat = head->depthFormat;
		d.inputPrimitiveTopology = head->shape;
		for (int i = 0; i < head->colours; i++) {
			PipelineColour c = colour[i];
			MTLRenderPipelineColorAttachmentDescriptor *to = d.colorAttachments[i];
			to.pixelFormat = c.format;
			to.writeMask = c.writes;
			if (!c.blends) continue;
			to.blendingEnabled = YES;
			to.sourceRGBBlendFactor = c.from;
			to.destinationRGBBlendFactor = c.to;
			to.rgbBlendOperation = c.how;
			to.sourceAlphaBlendFactor = c.alphaFrom;
			to.destinationAlphaBlendFactor = c.alphaTo;
			to.alphaBlendOperation = c.alphaHow;
		}
		if (head->inputs > 0) {
			MTLVertexDescriptor *layout = [MTLVertexDescriptor vertexDescriptor];
			for (int i = 0; i < head->buffers; i++) {
				MTLVertexBufferLayoutDescriptor *l = layout.layouts[buffer[i].slot];
				l.stride = buffer[i].stride;
				if (buffer[i].instances == 0) continue;
				l.stepFunction = MTLVertexStepFunctionPerInstance;
				l.stepRate = buffer[i].instances;
			}
			for (int i = 0; i < head->inputs; i++) {
				MTLVertexAttributeDescriptor *a = layout.attributes[input[i].number];
				a.bufferIndex = input[i].slot;
				a.offset = input[i].offset;
				a.format = input[i].format;
			}
			d.vertexDescriptor = layout;
		}
		NSError *problem = nil;
		id<MTLRenderPipelineState> made = [gpu.device newRenderPipelineStateWithDescriptor:d error:&problem];
		if (!made) explain(problem, text, room);
		pipelines++;
		pipelineNanos += now() - start;
		return made;
	}
}
