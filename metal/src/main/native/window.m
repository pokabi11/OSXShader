// Original code of this project.
// The window: its Metal layer, which frames are worth showing, and the screen it is on.
#import "osxshader.h"
#import <AppKit/AppKit.h>
#import <CoreVideo/CoreVideo.h>
#include <stdatomic.h>
#include <sys/event.h>
#include <time.h>

// The screen the window is on. AppKit tells when that changes; the answers are kept, because other threads ask too.

static _Atomic int screenRate = 60, screenScale = 200;
static CVDisplayLinkRef refreshes;

static void lookAtScreen(void) {
	NSScreen *screen = NSScreen.mainScreen;
	for (NSWindow *window in NSApp.windows) {
		if (window.visible && window.screen) {
			screen = window.screen;
			break;
		}
	}
	if (!screen) return;
	screenRate = screen.maximumFramesPerSecond > 0 ? (int) screen.maximumFramesPerSecond : 60;
	screenScale = (int) lround(screen.backingScaleFactor * 100);
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"  // (what replaces it reports to a run loop, which the game doesn't have)
	if (refreshes) CVDisplayLinkSetCurrentCGDisplay(refreshes, [screen.deviceDescription[@"NSScreenNumber"] unsignedIntValue]);
#pragma clang diagnostic pop
}

static void watchScreen(void) {
	static dispatch_once_t once;
	dispatch_once(&once, ^{
		void (^look)(NSNotification *) = ^(NSNotification *n) { lookAtScreen(); };
		for (NSNotificationName name in @[NSWindowDidChangeScreenNotification, NSWindowDidChangeBackingPropertiesNotification,
			NSWindowDidBecomeMainNotification, NSApplicationDidChangeScreenParametersNotification]) {
			[NSNotificationCenter.defaultCenter addObserverForName:name object:nil queue:nil usingBlock:look];
		}
		if (NSThread.isMainThread) lookAtScreen();
	});
}

/// The most pictures a second the screen can show.
int mu_screen_rate(void) {
	@autoreleasepool {
		watchScreen();
	}
	return screenRate;
}

/// Pixels to a point, times 100: 200 on a Retina screen.
int mu_screen_scale(void) {
	@autoreleasepool {
		watchScreen();
	}
	return screenScale;
}

// When the screen refreshes

static _Atomic double nextRefresh, refreshTime;

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
static CVReturn refreshed(CVDisplayLinkRef link, const CVTimeStamp *now, const CVTimeStamp *next, CVOptionFlags in, CVOptionFlags *out, void *unused) {
	nextRefresh = (double) next->hostTime / CVGetHostClockFrequency();
	refreshTime = (double) next->videoRefreshPeriod / next->videoTimeScale;
	return kCVReturnSuccess;
}

static void followRefreshes(void) {
	static dispatch_once_t once;
	dispatch_once(&once, ^{
		if (CVDisplayLinkCreateWithActiveCGDisplays(&refreshes) != kCVReturnSuccess) return;
		CVDisplayLinkSetOutputCallback(refreshes, refreshed, NULL);
		CVDisplayLinkSetCurrentCGDisplay(refreshes, CGMainDisplayID());
		if (NSThread.isMainThread) lookAtScreen();
		CVDisplayLinkStart(refreshes);
	});
}
#pragma clang diagnostic pop

// Which frames to show. Without vertical sync there are more frames than refreshes. Showing one costs time on both sides, and a
// frame that is replaced before the screen refreshes was never seen; so only the last one in time for each refresh is shown.

static double shownFor;                // the refresh the last shown frame was meant for
static double lastFrame, frameTime;    // when the last frame came, and how far apart they usually are
static _Atomic double workTime;        // from showing a frame to the chip having drawn it
static _Atomic double extraTime;       // learned: how much earlier than that the screen wants it

static void average(_Atomic double *value, double sample) { *value += (sample - *value) / 8; }

/// Whether to show the frame that is ready now. spare: seconds it should be early.
int mu_worth_showing(double spare) {
	followRefreshes();
	double now = CACurrentMediaTime(), known = nextRefresh, period = refreshTime;
	if (lastFrame > 0) frameTime += (now - lastFrame - frameTime) / 8;
	lastFrame = now;
	if (period <= 0 || now > known + 0.25) {
		shownFor = 0;
		return 1;  // (the screen is asleep or only just found: no refreshes to go by)
	}
	double ready = now + workTime + extraTime + spare;
	double refresh = known + ceil((ready - known) / period) * period;
	bool taken = refresh - shownFor < period / 2;
	bool anotherWillMakeIt = refresh - ready > 2 * frameTime;  // (twice: frames don't come evenly)
	if (taken || anotherWillMakeIt) return 0;
	shownFor = refresh;
	return 1;
}

/// A shown frame that came a refresh late asks for more time, one that was on time for a little less.
static void learnFrom(double shown, double wanted, double period) {
	double extra = extraTime + (shown - wanted > period / 2 ? 250e-6 : -5e-6);
	extraTime = MIN(MAX(extra, 0), 6e-3);
}

// Showing

static _Atomic double shortest;  // seconds a picture stays at least (a frame limit), 0 for no matter
static _Atomic int counting;
static _Atomic long shows, lateShows;

void mu_show_at_least(double seconds) { shortest = seconds; }

/// Counts from now on how many pictures the screen showed, and how many of them more than one refresh after the one before.
void mu_count_shows(void) {
	followRefreshes();
	shows = lateShows = 0;
	counting = 1;
}

long mu_shows(void) { return shows; }
long mu_late_shows(void) { return lateShows; }

static void watch(id<CAMetalDrawable> image) {
	double wanted = shownFor, period = refreshTime;
	if (period <= 0 || (wanted <= 0 && !counting)) return;
	[image addPresentedHandler:^(id<MTLDrawable> done) {
		static double before;
		double shown = done.presentedTime;
		if (shown <= 0) return;  // (not every screen tells)
		if (wanted > 0) learnFrom(shown, wanted, period);
		if (counting) {
			if (before > 0) shows++;
			if (before > 0 && shown - before > 1.5 * period) lateShows++;
		}
		before = shown;
	}];
}

/// wait: pictures change only with a refresh. sharp: one pixel for each of the screen's.
void mu_window(CAMetalLayer *layer, int width, int height, int wait, int sharp) {
	@autoreleasepool {
		watchScreen();
		layer.device = gpu.device;
		layer.pixelFormat = MTLPixelFormatBGRA8Unorm;
		layer.framebufferOnly = YES;
		layer.opaque = YES;  // (macOS needn't mix it with what is behind, and can hand it straight to the screen)
		layer.drawableSize = CGSizeMake(width, height);
		layer.displaySyncEnabled = wait != 0;
		layer.magnificationFilter = sharp ? kCAFilterLinear : kCAFilterNearest;
		shownFor = 0;
	}
}

id<CAMetalDrawable> mu_window_image(CAMetalLayer *layer) {
	@autoreleasepool {
		return [[layer nextDrawable] retain];
	}
}

void mu_show(id<CAMetalDrawable> image, id<MTLTexture> picture) {
	@autoreleasepool {
		id<MTLCommandBuffer> into = frameBetweenPasses();
		MTLRenderPassDescriptor *d = [MTLRenderPassDescriptor renderPassDescriptor];
		d.colorAttachments[0].texture = image.texture;
		d.colorAttachments[0].loadAction = MTLLoadActionDontCare;
		d.colorAttachments[0].storeAction = MTLStoreActionStore;
		id<MTLRenderCommandEncoder> draw = [into renderCommandEncoderWithDescriptor:d];
		[draw setRenderPipelineState:gpu.show];
		[draw setFragmentTexture:picture atIndex:0];
		[draw drawPrimitives:MTLPrimitiveTypeTriangle vertexStart:0 vertexCount:3];
		[draw endEncoding];
		double start = CACurrentMediaTime();
		[into addCompletedHandler:^(id<MTLCommandBuffer> done) { average(&workTime, CACurrentMediaTime() - start); }];
		watch(image);
		if (shortest > 0) [into presentDrawable:image afterMinimumDuration:shortest];
		else [into presentDrawable:image];
	}
}

// Other

/// Sleeps on a timer macOS may not put off to save power, as it does with ordinary ones.
void mu_sleep(long nanos) {
	static _Thread_local int queue = -1;
	if (nanos <= 0) return;
	if (queue < 0) queue = kqueue();
	struct kevent64_s timer = {.ident = 1, .filter = EVFILT_TIMER, .flags = EV_ADD | EV_ONESHOT, .fflags = NOTE_NSECONDS | NOTE_CRITICAL, .data = nanos}, rang;
	if (kevent64(queue, &timer, 1, &rang, 1, 0, NULL) < 0) nanosleep(&(struct timespec) {nanos / 1000000000, nanos % 1000000000}, NULL);
}

/// While on, macOS doesn't slow the game down when its window is in the background (others may be playing in its world).
void mu_stay_awake(int on) {
	static id<NSObject> reason;
	@autoreleasepool {
		if (on && !reason) {
			reason = [[NSProcessInfo.processInfo beginActivityWithOptions:NSActivityUserInitiatedAllowingIdleSystemSleep reason:@"Others play in this world"] retain];
		} else if (!on && reason) {
			[NSProcessInfo.processInfo endActivity:reason];
			[reason release];
			reason = nil;
		}
	}
}
