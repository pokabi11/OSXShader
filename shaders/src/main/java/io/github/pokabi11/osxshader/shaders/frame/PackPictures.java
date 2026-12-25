// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.IntPredicate;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

/**
 * What a pack draws into: colours (colortex0 to 31), depth and the shadow map. Each colour has two sides. The world is drawn into the
 * front one; a full-screen program reads the fronts and draws into the back, and then the two change places.
 */
public final class PackPictures implements AutoCloseable {
	private static final int COLOURS = 32, SHADOW_COLOURS = 8;
	private static final Vector4fc NOTHING = new Vector4f(0, 0, 0, 0), WHITE = new Vector4f(1);

	/**
	 * What the pack wants of one of them.
	 *
	 * @param cleared before every frame; otherwise it remembers
	 * @param colour what it is cleared to, null for the usual
	 * @param size across and down, and 1 if these are parts of the screen, 0 if pixels; null for the whole screen
	 * @param sharp read pixel by pixel
	 * @param pixelwise programs write single pixels of it
	 */
	record Wish(GpuFormat format, boolean cleared, @Nullable Vector4f colour, boolean levels, float @Nullable [] size, boolean sharp, boolean pixelwise) {
		static final Wish USUAL = new Wish(GpuFormat.RGBA8_UNORM, true, null, false, null, false, false);
	}

	private static final class Sides {
		private final Picture[] both;
		private int front;

		Sides(Picture front, Picture back) {
			this.both = new Picture[] {front, back};
		}
	}

	/** A copy for programs that read what they draw into. The chip has no order for that: they see how it was before. */
	private static final class Copy {
		private Picture picture;
		private int phase = -1;
	}

	private final GpuDevice device;
	private final Mips mips;
	private final Map<Integer, Wish> wishes, shadowWishes;
	private final IntPredicate shadowColourRead;
	public final int width, height;
	private final int shadowSize;
	private final Sides[] colours = new Sides[COLOURS];
	/** All that is solid with what comes after it; without water and glass, but with the hand; without either. */
	private final Picture[] depths = new Picture[3];
	/** The shadow map, and the one without water and glass. */
	private final Picture[] shadowDepths = new Picture[2];
	private final Picture[] shadowColours = new Picture[SHADOW_COLOURS];
	private final Map<Picture, Copy> copies = new HashMap<>();
	private @Nullable Picture together;
	private @Nullable ScreenShader nearest;
	private Vector4fc fog = NOTHING;
	private int phase;

	PackPictures(GpuDevice device, Mips mips, Programs programs, int width, int height) {
		this.device = device;
		this.mips = mips;
		this.wishes = programs.wishes();
		this.shadowWishes = programs.shadowWishes();
		this.shadowColourRead = programs::readsShadowColour;
		this.width = width;
		this.height = height;
		this.shadowSize = Math.max(1, (int) programs.globals.number("shadowMapResolution", 1024));
		// (all at once, before anything is drawn; the rest when it is needed, which many packs never do)
		this.wishes.keySet().forEach(this::sides);
		for (int i = 0; i < 2; i++) {
			this.depth(i);
			this.shadowDepth(i);
			this.shadowColour(i);
		}
	}

	private CommandEncoder encoder() {
		return this.device.createCommandEncoder();
	}

	private Picture make(String name, Wish wish, int width, int height) {
		if (wish.levels) this.mips.expect(wish.format);
		return new Picture(this.device, name, wish.format, width, height, wish.levels ? Picture.levels(width, height) : 1, wish.pixelwise);
	}

	private Picture makeDepth(String name, int width, int height) {
		Picture made = new Picture(this.device, name, GpuFormat.D32_FLOAT, width, height, 1, false);
		this.encoder().clearDepthTexture(made.texture, 1);
		return made;
	}

	private Wish wish(int number) {
		return this.wishes.getOrDefault(number, Wish.USUAL);
	}

	Wish shadowWish(int number) {
		return this.shadowWishes.getOrDefault(number, Wish.USUAL);
	}

	GpuFormat format(int number, boolean shadow) {
		return (shadow ? this.shadowWish(number) : this.wish(number)).format;
	}

	private Vector4fc clear(int number) {
		Vector4fc wanted = this.wish(number).colour;
		return wanted != null ? wanted : number == 0 ? this.fog : number == 1 ? WHITE : NOTHING;
	}

	private void clear(Picture picture, Vector4fc colour) {
		this.encoder().clearColorTexture(picture.texture, colour);
		picture.levelsFit = false;
	}

	private Sides sides(int number) {
		if (number < 0 || number >= COLOURS) throw new UnsupportedOperationException("There is no colortex" + number);
		if (this.colours[number] == null) {
			Wish wish = this.wish(number);
			float[] size = wish.size;
			int across = size == null ? this.width : Math.max(1, Math.round(size[0] * (size[2] == 1 ? this.width : 1)));
			int down = size == null ? this.height : Math.max(1, Math.round(size[1] * (size[2] == 1 ? this.height : 1)));
			Sides made = new Sides(this.make("colortex" + number + " A", wish, across, down), this.make("colortex" + number + " B", wish, across, down));
			for (Picture side : made.both) this.clear(side, this.clear(number));
			this.colours[number] = made;
		}
		return this.colours[number];
	}

	/** The front. */
	Picture colour(int number) {
		Sides sides = this.sides(number);
		return sides.both[sides.front];
	}

	private Picture back(int number) {
		Sides sides = this.sides(number);
		return sides.both[1 - sides.front];
	}

	void turn(Collection<Integer> numbers) {
		for (int number : numbers) this.sides(number).front ^= 1;
	}

	Picture depth(int number) {
		if (this.depths[number] == null) this.depths[number] = this.makeDepth("depthtex" + number, this.width, this.height);
		return this.depths[number];
	}

	Picture shadowDepth(int number) {
		if (this.shadowDepths[number] == null) this.shadowDepths[number] = this.makeDepth("shadowtex" + number, this.shadowSize, this.shadowSize);
		return this.shadowDepths[number];
	}

	Picture shadowColour(int number) {
		if (this.shadowColours[number] == null) {
			Wish wish = this.shadowWish(number);
			this.shadowColours[number] = this.make("shadowcolor" + number, wish, this.shadowSize, this.shadowSize);
			this.clear(this.shadowColours[number], wish.colour == null ? WHITE : wish.colour);
		}
		return this.shadowColours[number];
	}

	/** Whether a program's output number {@code slot} is kept. The first always is: a pass gets its size from it. */
	boolean kept(int number, int slot, boolean shadow) {
		return number >= 0 && (!shadow || slot == 0 || this.shadowColourRead.test(number));
	}

	/** newShadows: whether the shadow map is drawn in this frame, too. */
	void beginFrame(Vector4fc fog, boolean newShadows) {
		this.fog = new Vector4f(fog);
		this.nextPhase();
		for (int i = 0; i < COLOURS; i++) if (this.colours[i] != null && this.wish(i).cleared) this.clear(this.colour(i), this.clear(i));
		for (Picture depth : this.depths) if (depth != null) this.encoder().clearDepthTexture(depth.texture, 1);
		if (!newShadows) return;
		for (Picture depth : this.shadowDepths) this.encoder().clearDepthTexture(depth.texture, 1);
		for (int i = 0; i < SHADOW_COLOURS; i++)
			if (this.shadowColours[i] != null && this.shadowWish(i).cleared) this.clear(this.shadowColours[i], this.shadowWish(i).colour == null ? WHITE : this.shadowWish(i).colour);
	}

	/** Nothing of the frames before may be seen again: the player is somewhere else. */
	void forgetHistory() {
		for (int i = 0; i < COLOURS; i++) if (this.colours[i] != null) for (Picture side : this.colours[i].both) this.clear(side, this.clear(i));
	}

	/** After a change of size: what a pack remembers from frame to frame comes along, or it would flicker until it has collected it again. */
	void takeHistory(PackPictures before) {
		for (int i = 0; i < COLOURS; i++) if (before.colours[i] != null && !this.wish(i).cleared) this.mips.stretch(before.colour(i), this.colour(i));
	}

	/** What is drawn from here on may read the world as it is now. */
	void nextPhase() {
		this.phase++;
	}

	boolean copied(Picture picture) {
		Copy copy = this.copies.get(picture);
		return copy != null && copy.phase == this.phase;
	}

	/** Its copy, as old as the phase; again: as it is now. Not while something is drawn, unless it is {@link #copied} already. */
	Picture copy(Picture picture, boolean again) {
		Copy copy = this.copies.computeIfAbsent(picture, p -> new Copy());
		if (copy.phase == this.phase && !again) return copy.picture;
		if (copy.picture == null) copy.picture = new Picture(this.device, "copy", picture.texture.getFormat(), picture.width(), picture.height(), 1, false);
		copy.phase = this.phase;
		this.copy(picture, copy.picture);
		return copy.picture;
	}

	private void copy(Picture from, Picture to) {
		this.encoder().copyTextureToTexture(from.texture, to.texture, 0, 0, 0, 0, 0, from.width(), from.height());
	}

	/** The world is solid so far. */
	void keepSolidDepth(boolean alsoWithoutHand) {
		this.copy(this.depth(0), this.depth(1));
		if (alsoWithoutHand) this.copy(this.depth(0), this.depth(2));
	}

	public void keepSolidShadows() {
		this.copy(this.shadowDepth(0), this.shadowDepth(1));
	}

	/** The hand was drawn into the second depth only. The full-screen programs find it in the first as well: whichever is nearer. */
	void addHandDepth(Samplers samplers) {
		if (this.together == null) this.together = this.makeDepth("depth with hand", this.width, this.height);
		if (this.nearest == null) this.nearest = new ScreenShader(this.device, "hand_depth", null, GpuFormat.D32_FLOAT, """
				ivec2 at = ivec2(gl_FragCoord.xy);
				gl_FragDepth = min(texelFetch(World, at, 0).r, texelFetch(Hand, at, 0).r);
			""", "World", "Hand");
		var into = Passes.builder(() -> "Shader pack hand depth").withDepthAttachment(this.together.level(0), OptionalDouble.of(1)).build();
		this.nearest.draw(into, samplers.exact, this.depth(0).whole, this.depth(1).whole);
		Picture world = this.depths[0];
		this.depths[0] = this.together;
		this.together = world;
	}

	/** Where a program draws. */
	RenderPassDescriptor into(ReadyProgram program) {
		Passes.Builder into = Passes.builder(() -> "Shader pack " + program.name());
		for (int slot = 0; slot < program.drawn.size(); slot++) {
			int number = program.drawn.get(slot);
			if (!this.kept(number, slot, program.shadow)) {
				into.withUnusedColorAttachment();
				continue;
			}
			Picture picture = program.shadow ? this.shadowColour(number) : program.screen ? this.back(number) : this.colour(number);
			picture.levelsFit = false;
			into.withColorAttachment(picture.level(0));
		}
		if (program.depth >= 0) into.withDepthAttachment((program.shadow ? this.shadowDepth(0) : this.depth(program.depth)).level(0));
		return into.build();
	}

	@Override
	public void close() {
		for (Sides sides : this.colours) if (sides != null) for (Picture side : sides.both) side.close();
		for (Picture[] some : new Picture[][] {this.depths, this.shadowDepths, this.shadowColours, {this.together}}) for (Picture picture : some) if (picture != null) picture.close();
		for (Copy copy : this.copies.values()) if (copy.picture != null) copy.picture.close();
		if (this.nearest != null) this.nearest.close();
	}
}
