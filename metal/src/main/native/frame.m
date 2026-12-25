// Original code of this project.
// The frame being recorded. At most one thing is open in it: a pass that draws, compute work, or copying. Opening one closes
// the others, so nobody has to clean up behind anybody. A pass stays open after its last draw: if the next one has the same
// images and wants to keep them, it goes on in the same one, and the chip doesn't have to put them into memory and take them
// out again in between.
#import "osxshader.h"
#import <MetalFX/MetalFX.h>
#include <stdatomic.h>

static struct {
	id<MTLCommandBuffer> commands;
	id<MTLRenderCommandEncoder> draw;
	id<MTLComputeCommandEncoder> compute;
	id<MTLBlitCommandEncoder> copy;
	// the open pass
	int colours;
	id<MTLTexture> colour[COLOURS], depth;
	unsigned lost;  // images nobody will read again: a bit for each colour, the next one for depth
	int width, height;
	// what the next draws use
	MTLPrimitiveType shape;
	int fan;
	id<MTLBuffer> indices;
	MTLIndexType indexType;
	int indexSize;
	// timing (mu_time)
	id<MTLCounterSampleBuffer> marks;
	int marked, mostMarks;
} frame;

#define LOST_DEPTH (1u << COLOURS)
#define SHAPE_FAN 5

static id<MTLCommandBuffer> commands(void) {
	if (!frame.commands) {
		@autoreleasepool {
			frame.commands = [[gpu.queue commandBuffer] retain];
		}
	}
	return frame.commands;
}

static MTLStoreAction keepUnless(unsigned lost) { return lost ? MTLStoreActionDontCare : MTLStoreActionStore; }

static void closeOpen(void) {
	if (frame.draw) {
		for (int i = 0; i < frame.colours; i++) {
			if (frame.colour[i]) [frame.draw setColorStoreAction:keepUnless(frame.lost & 1u << i) atIndex:i];
		}
		if (frame.depth) [frame.draw setDepthStoreAction:keepUnless(frame.lost & LOST_DEPTH)];
		frame.lost = 0;
	}
	id<MTLCommandEncoder> open = frame.draw ? (id<MTLCommandEncoder>) frame.draw : frame.compute ? (id<MTLCommandEncoder>) frame.compute : frame.copy;
	[open endEncoding];
	[open release];
	frame.draw = nil;
	frame.compute = nil;
	frame.copy = nil;
}

id<MTLCommandBuffer> frameBetweenPasses(void) {
	closeOpen();
	return commands();
}

static void reportFailure(id<MTLCommandBuffer> done) {
	static _Atomic int reported;
	if (done.status == MTLCommandBufferStatusError && reported++ < 5) {
		fprintf(stderr, "[osxshader] the graphics chip gave up on a frame: %s\n", done.error.localizedDescription.UTF8String);
	}
}

/// Sends the frame off. The caller gets it, to wait for it.
id<MTLCommandBuffer> mu_send(void) {
	@autoreleasepool {
		id<MTLCommandBuffer> sent = frameBetweenPasses();
		[sent addCompletedHandler:^(id<MTLCommandBuffer> done) { reportFailure(done); }];
		[sent commit];
		frame.commands = nil;
		return sent;
	}
}

int mu_nothing_recorded(void) { return !frame.commands; }
int mu_done(id<MTLCommandBuffer> sent) { return sent.status >= MTLCommandBufferStatusCompleted; }
void mu_wait(id<MTLCommandBuffer> sent) { [sent waitUntilCompleted]; }
double mu_started(id<MTLCommandBuffer> sent) { return sent.GPUStartTime; }
double mu_ended(id<MTLCommandBuffer> sent) { return sent.GPUEndTime; }

// Timing: four marks for each thing opened (vertex work from and to, pixel work from and to; compute uses the first two)

static MTLTimestamp processorThen, chipThen;

/// Marks the next frame's work, up to so many passes. 0: this chip can't.
int mu_time(int passes) {
	if (![gpu.device supportsCounterSampling:MTLCounterSamplingPointAtStageBoundary]) return 0;
	@autoreleasepool {
		if (!chipThen) [gpu.device sampleTimestamps:&processorThen gpuTimestamp:&chipThen];
		MTLCounterSampleBufferDescriptor *d = [[MTLCounterSampleBufferDescriptor new] autorelease];
		for (id<MTLCounterSet> set in gpu.device.counterSets) {
			if ([set.name isEqualToString:MTLCommonCounterSetTimestamp]) d.counterSet = set;
		}
		d.storageMode = MTLStorageModeShared;
		d.sampleCount = passes * 4;
		frame.marks = d.counterSet ? [gpu.device newCounterSampleBufferWithDescriptor:d error:nil] : nil;
		frame.marked = 0;
		frame.mostMarks = passes * 4;
		return frame.marks != nil;
	}
}

static int fourMarks(void) {
	if (!frame.marks || frame.marked == frame.mostMarks) return -1;
	frame.marked += 4;
	return frame.marked - 4;
}

/// How many passes have marks so far.
int mu_timed(void) { return frame.marked / 4; }

id<MTLCounterSampleBuffer> mu_take_marks(void) {
	id<MTLCounterSampleBuffer> marks = frame.marks;
	frame.marks = nil;
	return marks;
}

/// The marks in microseconds since the first of them; -1 for work there was none of.
void mu_read_marks(id<MTLCounterSampleBuffer> marks, int count, double *out) {
	@autoreleasepool {
		MTLTimestamp processor, chip;
		[gpu.device sampleTimestamps:&processor gpuTimestamp:&chip];
		double micros = (double) (processor - processorThen) / (double) (chip - chipThen) / 1000;
		const MTLCounterResultTimestamp *mark = [marks resolveCounterRange:NSMakeRange(0, count)].bytes;
		uint64_t first = UINT64_MAX;
		for (int i = 0; i < count; i++) {
			if (mark[i].timestamp && mark[i].timestamp < first) first = mark[i].timestamp;
		}
		for (int i = 0; i < count; i++) {
			bool none = !mark[i].timestamp || mark[i].timestamp == MTLCounterErrorValue;
			out[i] = none ? -1 : (double) (mark[i].timestamp - first) * micros;
		}
	}
}

// Passes

/// Vertices come upside down (their y is flipped, so that images keep the row order the game expects), which turns their winding too.
static void wholeView(void) {
	[frame.draw setViewport:(MTLViewport) {0, 0, frame.width, frame.height, 0, 1}];
	[frame.draw setFrontFacingWinding:MTLWindingClockwise];
}

/// Every depth of the open pass replaced, by drawing a triangle over all of it.
static void refillDepth(float value) {
	typedef struct Refill { unsigned long format[COLOURS + 1]; id<MTLRenderPipelineState> pipeline; struct Refill *next; } Refill;
	static Refill *known;
	unsigned long format[COLOURS + 1] = {0};
	for (int i = 0; i < frame.colours; i++) format[i] = frame.colour[i].pixelFormat;
	format[COLOURS] = frame.depth.pixelFormat;
	Refill *use = known;
	while (use && memcmp(use->format, format, sizeof format)) use = use->next;
	if (!use) {
		@autoreleasepool {
			MTLRenderPipelineDescriptor *d = [[MTLRenderPipelineDescriptor new] autorelease];
			d.vertexFunction = [[gpu.pictures newFunctionWithName:@"everywhereAt"] autorelease];
			for (int i = 0; i < COLOURS; i++) {
				d.colorAttachments[i].pixelFormat = format[i];
				d.colorAttachments[i].writeMask = MTLColorWriteMaskNone;
			}
			d.depthAttachmentPixelFormat = format[COLOURS];
			use = malloc(sizeof(Refill));
			memcpy(use->format, format, sizeof format);
			use->pipeline = [gpu.device newRenderPipelineStateWithDescriptor:d error:nil];
			use->next = known;
			known = use;
		}
	}
	wholeView();
	[frame.draw setScissorRect:(MTLScissorRect) {0, 0, frame.width, frame.height}];
	[frame.draw setRenderPipelineState:use->pipeline];
	[frame.draw setDepthStencilState:gpu.replaceDepth];
	[frame.draw setCullMode:MTLCullModeNone];
	[frame.draw setTriangleFillMode:MTLTriangleFillModeFill];
	[frame.draw setDepthBias:0 slopeScale:0 clamp:0];
	[frame.draw setVertexBytes:&value length:sizeof value atIndex:0];
	[frame.draw drawPrimitives:MTLPrimitiveTypeTriangle vertexStart:0 vertexCount:3];
	frame.lost &= ~LOST_DEPTH;
}

/// How an image starts (Targets): 0 as it is, 1 filled with a colour, 2 anything, because all of it is drawn over.
typedef struct { float how, red, green, blue, alpha; } Start;

static int goesOn(int colours, const id<MTLTexture> *colour, const Start *start, id<MTLTexture> depth) {
	if (!frame.draw || colours != frame.colours || depth != frame.depth) return 0;
	for (int i = 0; i < colours; i++) {
		if (colour[i] != frame.colour[i] || (colour[i] && start[i].how != 0)) return 0;
	}
	return 1;
}

/// Draws go into these images from now on. Returns 1 if the open pass simply goes on.
int mu_pass(int colours, const id<MTLTexture> *colour, const Start *start, id<MTLTexture> depth, int fillDepth, float depthValue, int width, int height) {
	if (goesOn(colours, colour, start, depth)) {
		if (fillDepth) refillDepth(depthValue);
		return 1;
	}
	static const MTLLoadAction load[] = {MTLLoadActionLoad, MTLLoadActionClear, MTLLoadActionDontCare};
	@autoreleasepool {
		id<MTLCommandBuffer> into = frameBetweenPasses();
		MTLRenderPassDescriptor *d = [MTLRenderPassDescriptor renderPassDescriptor];
		for (int i = 0; i < colours; i++) {
			frame.colour[i] = colour[i];
			if (!colour[i]) continue;
			MTLRenderPassColorAttachmentDescriptor *a = d.colorAttachments[i];
			a.texture = colour[i];
			a.loadAction = load[(int) start[i].how];
			a.clearColor = MTLClearColorMake(start[i].red, start[i].green, start[i].blue, start[i].alpha);
			a.storeAction = MTLStoreActionUnknown;  // (closeOpen decides)
		}
		if (depth) {
			d.depthAttachment.texture = depth;
			d.depthAttachment.loadAction = fillDepth ? MTLLoadActionClear : MTLLoadActionLoad;
			d.depthAttachment.clearDepth = depthValue;
			d.depthAttachment.storeAction = MTLStoreActionUnknown;
		}
		if (colours == 0 && !depth) {
			d.renderTargetWidth = width;
			d.renderTargetHeight = height;
			d.defaultRasterSampleCount = 1;
		}
		int mark = fourMarks();
		if (mark >= 0) {
			MTLRenderPassSampleBufferAttachmentDescriptor *m = d.sampleBufferAttachments[0];
			m.sampleBuffer = frame.marks;
			m.startOfVertexSampleIndex = mark;
			m.endOfVertexSampleIndex = mark + 1;
			m.startOfFragmentSampleIndex = mark + 2;
			m.endOfFragmentSampleIndex = mark + 3;
		}
		frame.colours = colours;
		frame.depth = depth;
		frame.width = width;
		frame.height = height;
		frame.draw = [[into renderCommandEncoderWithDescriptor:d] retain];
		wholeView();
	}
	return 0;
}

/// What texture holds will not be read any more: if the open pass draws into it, it needn't be put into memory.
void mu_lose(id<MTLTexture> texture) {
	if (!frame.draw) return;
	for (int i = 0; i < frame.colours; i++) {
		if (frame.colour[i] == texture) frame.lost |= 1u << i;
	}
	if (frame.depth == texture) frame.lost |= LOST_DEPTH;
}

void mu_use_pipeline(id<MTLRenderPipelineState> pipeline, id<MTLDepthStencilState> depthTest, int hideBacks, int lines, float bias, float slopeBias, int shape) {
	[frame.draw setRenderPipelineState:pipeline];
	[frame.draw setDepthStencilState:depthTest];
	[frame.draw setCullMode:hideBacks ? MTLCullModeBack : MTLCullModeNone];
	[frame.draw setTriangleFillMode:lines ? MTLTriangleFillModeLines : MTLTriangleFillModeFill];
	[frame.draw setDepthBias:bias slopeScale:slopeBias clamp:0];
	frame.fan = shape == SHAPE_FAN;
	frame.shape = frame.fan ? MTLPrimitiveTypeTriangle : shape;
}

void mu_use_buffer(int slot, id<MTLBuffer> buffer, long offset) {
	[frame.draw setVertexBuffer:buffer offset:offset atIndex:slot];
	[frame.draw setFragmentBuffer:buffer offset:offset atIndex:slot];
}

void mu_use_bytes(int slot, const void *bytes, int length) {
	[frame.draw setVertexBytes:bytes length:length atIndex:slot];
	[frame.draw setFragmentBytes:bytes length:length atIndex:slot];
}

void mu_use_texture(int slot, id<MTLTexture> texture) {
	[frame.draw setVertexTexture:texture atIndex:slot];
	[frame.draw setFragmentTexture:texture atIndex:slot];
}

void mu_use_sampler(int slot, id<MTLSamplerState> sampler) {
	[frame.draw setVertexSamplerState:sampler atIndex:slot];
	[frame.draw setFragmentSamplerState:sampler atIndex:slot];
}

void mu_use_vertices(int slot, id<MTLBuffer> buffer, long offset) { [frame.draw setVertexBuffer:buffer offset:offset atIndex:slot]; }

void mu_use_indices(id<MTLBuffer> buffer, int wide) {
	frame.indices = buffer;
	frame.indexType = wide ? MTLIndexTypeUInt32 : MTLIndexTypeUInt16;
	frame.indexSize = wide ? 4 : 2;
}

void mu_view(int x, int y, int width, int height) { [frame.draw setViewport:(MTLViewport) {x, y, width, height, 0, 1}]; }
void mu_crop(int x, int y, int width, int height) { [frame.draw setScissorRect:(MTLScissorRect) {x, y, width, height}]; }

// Draws. The game may ask for nothing at all, which Metal takes for a mistake.

static void vertices(int first, int count, int firstInstance, int instances) {
	if (count <= 0 || instances <= 0) return;
	if (!frame.fan) {
		[frame.draw drawPrimitives:frame.shape vertexStart:first vertexCount:count instanceCount:instances baseInstance:firstInstance];
	} else if (count >= 3) {
		int triangles = MIN(count, FAN_CORNERS) - 2;
		[frame.draw drawIndexedPrimitives:frame.shape indexCount:triangles * 3 indexType:MTLIndexTypeUInt16 indexBuffer:gpu.fan indexBufferOffset:0
			instanceCount:instances baseVertex:first baseInstance:firstInstance];
	}
}

static void indexed(long offset, int count, int vertexOffset, int firstInstance, int instances) {
	if (count <= 0 || instances <= 0) return;
	if (frame.fan) {
		// (the game's fans have no indices of their own, only its counting ones: 0, 1, 2 and so on)
		vertices(vertexOffset + (int) (offset / frame.indexSize), count, firstInstance, instances);
		return;
	}
	[frame.draw drawIndexedPrimitives:frame.shape indexCount:count indexType:frame.indexType indexBuffer:frame.indices indexBufferOffset:offset
		instanceCount:instances baseVertex:vertexOffset baseInstance:firstInstance];
}

void mu_draw(int first, int count, int firstInstance, int instances) { vertices(first, count, firstInstance, instances); }

void mu_draw_indexed(int first, int count, int vertexOffset, int firstInstance, int instances) {
	indexed((long) first * frame.indexSize, count, vertexOffset, firstInstance, instances);
}

void mu_draws(const struct { int first, count; } *list, int draws, int firstInstance, int instances) {
	for (int i = 0; i < draws; i++) vertices(list[i].first, list[i].count, firstInstance, instances);
}

void mu_draws_indexed(const struct { int first, count, vertexOffset; } *list, int draws, int firstInstance, int instances) {
	for (int i = 0; i < draws; i++) indexed((long) list[i].first * frame.indexSize, list[i].count, list[i].vertexOffset, firstInstance, instances);
}

void mu_draws_apart(const int *first, const int *count, int draws) {
	for (int i = 0; i < draws; i++) vertices(first[i], count[i], 0, 1);
}

void mu_draws_indexed_apart(const long *offset, const int *count, const int *vertexOffset, int draws) {
	for (int i = 0; i < draws; i++) indexed(offset[i], count[i], vertexOffset[i], 0, 1);
}

/// Draws whose numbers are in a buffer.
void mu_draws_from(id<MTLBuffer> list, long offset, int draws, int withIndices) {
	for (int i = 0; i < draws; i++) {
		if (withIndices) {
			[frame.draw drawIndexedPrimitives:frame.shape indexType:frame.indexType indexBuffer:frame.indices indexBufferOffset:0
				indirectBuffer:list indirectBufferOffset:offset + i * sizeof(MTLDrawIndexedPrimitivesIndirectArguments)];
		} else {
			[frame.draw drawPrimitives:frame.shape indirectBuffer:list indirectBufferOffset:offset + i * sizeof(MTLDrawPrimitivesIndirectArguments)];
		}
	}
}

// Compute. One piece of work sees what the one before it wrote.

/// Returns 1 if compute work was open already.
int mu_compute(void) {
	if (frame.compute) return 1;
	@autoreleasepool {
		id<MTLCommandBuffer> into = frameBetweenPasses();
		MTLComputePassDescriptor *d = [MTLComputePassDescriptor computePassDescriptor];
		int mark = fourMarks();
		if (mark >= 0) {
			d.sampleBufferAttachments[0].sampleBuffer = frame.marks;
			d.sampleBufferAttachments[0].startOfEncoderSampleIndex = mark;
			d.sampleBufferAttachments[0].endOfEncoderSampleIndex = mark + 1;
		}
		frame.compute = [[into computeCommandEncoderWithDescriptor:d] retain];
	}
	return 0;
}

void mu_compute_kernel(id<MTLComputePipelineState> kernel) { [frame.compute setComputePipelineState:kernel]; }
void mu_compute_texture(int slot, id<MTLTexture> texture) { [frame.compute setTexture:texture atIndex:slot]; }
void mu_compute_buffer(int slot, id<MTLBuffer> buffer, long offset) { [frame.compute setBuffer:buffer offset:offset atIndex:slot]; }
void mu_compute_bytes(int slot, const void *bytes, int length) { [frame.compute setBytes:bytes length:length atIndex:slot]; }

/// inGroups: x, y and z count groups of threads, else single threads.
void mu_compute_run(int inGroups, int x, int y, int z, int groupX, int groupY, int groupZ) {
	MTLSize size = MTLSizeMake(x, y, z), group = MTLSizeMake(groupX, groupY, groupZ);
	if (inGroups) [frame.compute dispatchThreadgroups:size threadsPerThreadgroup:group];
	else [frame.compute dispatchThreads:size threadsPerThreadgroup:group];
}

// Copies

static id<MTLBlitCommandEncoder> copying(void) {
	if (!frame.copy) {
		@autoreleasepool {
			frame.copy = [[frameBetweenPasses() blitCommandEncoder] retain];
		}
	}
	return frame.copy;
}

void mu_copy(id<MTLBuffer> from, long fromOffset, id<MTLBuffer> to, long toOffset, long length) {
	[copying() copyFromBuffer:from sourceOffset:fromOffset toBuffer:to destinationOffset:toOffset size:length];
}

/// slice: a cube's face or a volume's first layer; depth: how many layers.
void mu_copy_in(id<MTLBuffer> from, long offset, int row, id<MTLTexture> to, int slice, int mip, int x, int y, int width, int height, int depth) {
	bool volume = to.textureType == MTLTextureType3D;
	[copying() copyFromBuffer:from sourceOffset:offset sourceBytesPerRow:row sourceBytesPerImage:(NSUInteger) row * height
		sourceSize:MTLSizeMake(width, height, depth) toTexture:to destinationSlice:volume ? 0 : slice destinationLevel:mip
		destinationOrigin:MTLOriginMake(x, y, volume ? slice : 0)];
}

void mu_copy_out(id<MTLTexture> from, int mip, int x, int y, int width, int height, id<MTLBuffer> to, long offset, int row) {
	[copying() copyFromTexture:from sourceSlice:0 sourceLevel:mip sourceOrigin:MTLOriginMake(x, y, 0) sourceSize:MTLSizeMake(width, height, 1)
		toBuffer:to destinationOffset:offset destinationBytesPerRow:row destinationBytesPerImage:(NSUInteger) row * height];
}

void mu_copy_picture(id<MTLTexture> from, int fromX, int fromY, id<MTLTexture> to, int x, int y, int width, int height, int mip) {
	[copying() copyFromTexture:from sourceSlice:0 sourceLevel:mip sourceOrigin:MTLOriginMake(fromX, fromY, 0) sourceSize:MTLSizeMake(width, height, 1)
		toTexture:to destinationSlice:0 destinationLevel:mip destinationOrigin:MTLOriginMake(x, y, 0)];
}

void mu_make_mips(id<MTLTexture> texture) { [copying() generateMipmapsForTexture:texture]; }

void mu_zero_buffer(id<MTLBuffer> buffer) { [copying() fillBuffer:buffer range:NSMakeRange(0, buffer.length) value:0]; }

/// Zeros all of a texture that has one mip level.
void mu_zero_texture(id<MTLTexture> texture, int pixelSize) {
	static id<MTLBuffer> zeros;
	NSUInteger row = texture.width * pixelSize, layer = row * texture.height;
	if (zeros.length < layer) {
		[zeros release];
		zeros = [gpu.device newBufferWithLength:layer options:MTLResourceStorageModePrivate];
		mu_zero_buffer(zeros);
	}
	for (int z = 0; z < (int) texture.depth; z++) mu_copy_in(zeros, 0, (int) row, texture, z, 0, 0, 0, (int) texture.width, (int) texture.height, 1);
}

// Apple's upscaler

/// Nothing if the chip or these formats don't allow it.
id<MTLFXSpatialScaler> mu_upscaler(id<MTLTexture> from, id<MTLTexture> to) {
	@autoreleasepool {
		if (![MTLFXSpatialScalerDescriptor supportsDevice:gpu.device]) return nil;
		MTLFXSpatialScalerDescriptor *d = [[MTLFXSpatialScalerDescriptor new] autorelease];
		d.colorTextureFormat = from.pixelFormat;
		d.outputTextureFormat = to.pixelFormat;
		d.inputWidth = from.width;
		d.inputHeight = from.height;
		d.outputWidth = to.width;
		d.outputHeight = to.height;
		d.colorProcessingMode = MTLFXSpatialScalerColorProcessingModePerceptual;
		id<MTLFXSpatialScaler> made = [d newSpatialScalerWithDevice:gpu.device];
		if ((~from.usage & made.colorTextureUsage) || (~to.usage & made.outputTextureUsage)) {
			[made release];
			return nil;
		}
		return made;
	}
}

void mu_upscale(id<MTLFXSpatialScaler> scaler, id<MTLTexture> from, id<MTLTexture> to) {
	@autoreleasepool {
		scaler.colorTexture = from;
		scaler.outputTexture = to;
		[scaler encodeToCommandBuffer:frameBetweenPasses()];
	}
}
