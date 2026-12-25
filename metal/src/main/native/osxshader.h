// Original code of this project.
// What the parts of the native library share. There is one graphics chip, one queue and one frame being recorded, so nothing
// here takes a handle to them. Objects cross to Java as addresses, owned (+1) by whoever asked for them.
#import <Metal/Metal.h>
#import <QuartzCore/CAMetalLayer.h>

#define COLOURS 8

typedef struct {
	id<MTLDevice> device;
	id<MTLCommandQueue> queue;
	id<MTLLibrary> pictures;               // picture.metal
	id<MTLRenderPipelineState> show;       // the finished picture onto the window
	id<MTLDepthStencilState> replaceDepth; // writes every depth
	id<MTLBuffer> fan;                     // corners of a fan as single triangles
} Gpu;
extern Gpu gpu;

#define FAN_CORNERS 65535

/// Why something failed, for Java.
void explain(NSError *problem, char *text, int room);

/// The frame's command buffer with nothing open in it.
id<MTLCommandBuffer> frameBetweenPasses(void);
