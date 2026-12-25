// Original code of this project.
// Which chunk sections of the terrain are hidden behind other terrain (Occlusion.java). A section is a cube of 16 blocks; each
// has a draw command, and one that is not to be drawn gets 0 instances.
#include <metal_stdlib>
using namespace metal;

/// A draw command as Metal reads it. section: the number of its section in the game's list.
struct Command { uint indices, instances, firstIndex; int firstVertex; uint section; };

/// What the game's own shaders know about a section. We need its corner, in blocks.
struct Section { packed_int3 corner; float visibility; int faces, baked; };

struct View {
	float4x4 toClip;   // from blocks, counted from the camera's block
	int3 camera;       // that block
	uint frame;
	int2 pixels;       // the depth image's size
	int levels;        // how often it was halved
};

/// The frame in which a section was last visible. Sections 64 apart (32 in height) share a place, which only costs time.
static device uint &lastSeen(device uint *seen, int3 corner) {
	int3 s = (corner >> 4) & int3(63, 31, 63);
	return seen[(s.y << 6 | s.z) << 6 | s.x];
}

/// First draw: what was visible in the last frame.
kernel void seenLately(device Command *commands [[buffer(0)]], const device Section *sections [[buffer(1)]], device uint *seen [[buffer(2)]],
		constant View &view [[buffer(3)]], uint i [[thread_position_in_grid]]) {
	commands[i].instances = lastSeen(seen, sections[commands[i].section].corner) == view.frame - 1;
}

/// Halves an image; each pixel gets the farthest depth of those it stands for. The last ones also stand for an odd row or column.
kernel void farthest(texture2d<float> from [[texture(0)]], texture2d<float, access::write> to [[texture(1)]], uint2 at [[thread_position_in_grid]]) {
	uint2 size = uint2(from.get_width(), from.get_height()), last = uint2(to.get_width(), to.get_height()) - 1;
	uint2 begin = at * 2, end = select(min(begin + 2, size), size, at == last);
	float depth = 0;
	for (uint y = begin.y; y < end.y; y++) {
		for (uint x = begin.x; x < end.x; x++) depth = max(depth, from.read(uint2(x, y)).r);
	}
	to.write(depth, at);
}

/// Whether something of the section could be seen. When in doubt, yes.
static bool visible(Section section, constant View &view, texture2d<float> depths) {
	float3 corner = float3(int3(section.corner) - view.camera);
	float2 low = INFINITY, high = -INFINITY;
	float nearest = 1;
	for (int i = 0; i < 8; i++) {
		float4 p = view.toClip * float4(corner + 16 * float3(i & 1, i >> 1 & 1, i >> 2), 1);
		if (!(p.w > 0.05)) return true;  // (beside or behind the eye)
		float3 q = p.xyz / p.w * 0.5 + 0.5;
		low = min(low, q.xy);
		high = max(high, q.xy);
		nearest = min(nearest, q.z);
	}
	if (any(high < 0) || any(low > 1)) return false;
	if (!(nearest > 0)) return true;
	// The pixels it may cover, with one more on each side; in the level where that is at most four by four.
	int2 first = max(int2(floor(clamp(low, 0, 1) * float2(view.pixels))) - 1, 0), last = min(int2(ceil(clamp(high, 0, 1) * float2(view.pixels))) + 1, view.pixels - 1);
	int level = 0;
	while (level < view.levels - 1 && any((last >> level + 1) - (first >> level + 1) > 3)) level++;
	int2 edge = int2(depths.get_width(level), depths.get_height(level)) - 1;
	first = min(first >> level + 1, edge);
	last = min(last >> level + 1, edge);
	for (int y = first.y; y <= last.y; y++) {
		for (int x = first.x; x <= last.x; x++) {
			if (nearest <= depths.read(uint2(x, y), level).r + 1e-6) return true;
		}
	}
	return false;
}

/// Second draw: what is visible and wasn't in the first.
kernel void newlySeen(device Command *commands [[buffer(0)]], const device Section *sections [[buffer(1)]], device uint *seen [[buffer(2)]],
		constant View &view [[buffer(3)]], texture2d<float> depths [[texture(0)]], uint i [[thread_position_in_grid]]) {
	Section section = sections[commands[i].section];
	bool drawn = commands[i].instances != 0, now = visible(section, view, depths);
	if (now) lastSeen(seen, section.corner) = view.frame;
	commands[i].instances = now && !drawn;
}

/// Second draw when there is no depth to test against: all that wasn't in the first.
kernel void notDrawn(device Command *commands [[buffer(0)]], uint i [[thread_position_in_grid]]) {
	commands[i].instances = commands[i].instances == 0;
}

/// Water and glass, after everything solid.
kernel void notHidden(device Command *commands [[buffer(0)]], const device Section *sections [[buffer(1)]], constant View &view [[buffer(3)]],
		texture2d<float> depths [[texture(0)]], uint i [[thread_position_in_grid]]) {
	commands[i].instances = visible(sections[commands[i].section], view, depths);
}
