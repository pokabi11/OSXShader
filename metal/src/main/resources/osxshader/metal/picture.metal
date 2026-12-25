// Original code of this project.
#include <metal_stdlib>
using namespace metal;

// One triangle that covers the whole picture.
static float2 corner(uint number) {
	return float2(number == 1 ? 3 : -1, number == 2 ? 3 : -1);
}

vertex float4 everywhere(uint number [[vertex_id]]) {
	return float4(corner(number), 0, 1);
}

vertex float4 everywhereAt(uint number [[vertex_id]], constant float &depth [[buffer(0)]]) {
	return float4(corner(number), depth, 1);
}

// The game's pictures start with the bottom row, the window with the top one.
fragment float4 upright(float4 at [[position]], texture2d<float> picture [[texture(0)]]) {
	uint2 pixel = min(uint2(at.xy), uint2(picture.get_width(), picture.get_height()) - 1);
	return picture.read(uint2(pixel.x, picture.get_height() - 1 - pixel.y));
}
