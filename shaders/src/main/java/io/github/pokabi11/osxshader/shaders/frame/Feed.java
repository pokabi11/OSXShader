// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.pokabi11.osxshader.metal.backend.Compute;
import io.github.pokabi11.osxshader.metal.backend.PackLink;
import io.github.pokabi11.osxshader.metal.backend.Resources;
import io.github.pokabi11.osxshader.shaders.translate.Translated;
import io.github.pokabi11.osxshader.shaders.translate.ValueList;
import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import io.github.pokabi11.osxshader.shaders.mobs.Who;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Gives a pack's programs what they read: pictures, the values of the frame, and the pack's own memory. */
final class Feed {
	private static final Pattern COLOUR_IMAGE = Pattern.compile("(shadow)?colorimg(\\d+)");
	private static final String LIGHT = "Sampler2";
	private static final int SUN = PackMacros.stage("SUN"), MOON = PackMacros.stage("MOON");
	private static final Values.Draw FOR_KERNELS = new Values.Draw(0, 0, Who.OTHER, -1, true, false);
	/** {@link #sheet} when nobody asks. */
	private static final long NOT_ASKED = -1;

	/** A picture that the game shows, and how it is to be read. */
	record Shown(GpuTextureView picture, GpuSampler how) {
	}

	/** What a program's values depend on within a frame. */
	record State(ReadyProgram program, Values.Draw draw) {
	}

	/** The game draws the moon in the same way as the sun, right after it. */
	static boolean moon;

	private final ActivePack pack;
	private final Map<State, GpuBufferSlice> values = new HashMap<>();
	/** Colours whose smaller levels were made for the world in this frame: once is enough, though it goes on drawing into them. */
	private final Set<Integer> levelsForWorld = new HashSet<>();
	/** What the world's programs read, those for the player and those for the shadow map. */
	private final List<Map<Input.Place, Set<Integer>>> readByWorld = List.of(new HashMap<>(), new HashMap<>());
	/** The game's sheets with many pictures on them. */
	private final Set<GpuTexture> sheets = Collections.newSetFromMap(new IdentityHashMap<>());
	private @Nullable GpuTexture blocks;

	Feed(ActivePack pack) {
		this.pack = pack;
	}

	void beginFrame(GpuTexture blocks, List<GpuTexture> sheets) {
		this.blocks = blocks;
		this.sheets.clear();
		this.sheets.addAll(sheets);
		this.levelsForWorld.clear();
		this.valuesChanged();
	}

	/** What programs are told from now on is something else, for instance how the sun sees the world. */
	void valuesChanged() {
		this.values.clear();
	}

	/** The programs are gone. */
	void forget() {
		this.valuesChanged();
		this.readByWorld.forEach(Map::clear);
	}

	void know(ReadyProgram world) {
		for (Input input : world.inputs) this.readByWorld.get(world.shadow ? 1 : 0).computeIfAbsent(input.place(), place -> new HashSet<>()).add(input.number());
	}

	/** One of the pack's; null for what the game shows. */
	private @Nullable Picture picture(Input.Place place, int number, @Nullable Picture file) {
		PackPictures pictures = this.pack.pictures();
		return switch (place) {
			case FILE -> file;
			case COLOUR -> pictures.colour(number);
			case DEPTH -> pictures.depth(number);
			case SHADOW_COLOUR -> pictures.shadowColour(number);
			case SHADOW_DEPTH -> pictures.shadowDepth(number);
			case COLOUR_COPY -> pictures.copy(pictures.colour(number), false);
			case DEPTH_COPY -> pictures.copy(pictures.depth(number), false);
			case SHADOW_COLOUR_COPY -> pictures.copy(pictures.shadowColour(number), false);
			case MATERIAL, BUMPS, SHINE, LIGHT -> null;
		};
	}

	private @Nullable Picture picture(Input input) {
		return this.picture(input.place(), input.number(), input.file());
	}

	private Picture copied(Input input) {
		PackPictures pictures = this.pack.pictures();
		return input.place() == Input.Place.COLOUR_COPY ? pictures.colour(input.number()) : input.place() == Input.Place.DEPTH_COPY ? pictures.depth(input.number()) : pictures.shadowColour(input.number());
	}

	/** Whether something has to be done before it can draw, which can't be done while others are drawing. */
	boolean mustPrepare(ReadyProgram next) {
		for (Input input : next.inputs)
			if (input.place().copy() && !this.pack.pictures().copied(this.copied(input)) || input.levels() && !this.levelsForWorld.contains(input.number())) return true;
		return false;
	}

	/** Before its pass is opened: once that is open, nothing else can be written. */
	void prepare(ReadyProgram program, RenderPassDescriptor into) {
		for (Input input : program.inputs) {
			if (input.levels() && (program.screen || this.levelsForWorld.add(input.number()))) this.pack.mips().make(this.picture(input));
			if (input.place().copy()) this.pack.pictures().copy(this.copied(input), program.shadow);
			Picture picture = this.picture(input);
			if (picture != null) Resources.settle(picture.texture);
		}
		if (program.screen) return;
		// (others will draw in the same pass: what they read is written now as well, or it would have to be interrupted for that)
		Set<GpuTexture> drawnInto = Collections.newSetFromMap(new IdentityHashMap<>());
		into.attachments().forEach(one -> drawnInto.add(one.textureView().texture()));
		this.readByWorld.get(program.shadow ? 1 : 0).forEach((place, numbers) -> {
			if (place == Input.Place.FILE || place.copy()) return;
			for (int number : numbers) {
				Picture picture = this.picture(place, number, null);
				if (picture != null && !drawnInto.contains(picture.texture)) Resources.settle(picture.texture);
			}
		});
	}

	State state(ReadyProgram program, Map<String, Shown> shown) {
		return new State(program, new Values.Draw(moon && program.stage == SUN ? MOON : program.stage, program.alpha, program.screen ? Who.OTHER : Drawing.drawn(),
			program.asksForSheet ? this.sheet(shown.get(program.material)) : NOT_ASKED, program.screen, program.shadow));
	}

	/** 0 for a picture that has no others beside it, as a mob's. */
	private long sheet(@Nullable Shown shown) {
		if (shown == null) return NOT_ASKED;
		GpuTexture texture = shown.picture.texture();
		return this.sheets.contains(texture) ? (long) texture.getWidth(0) << 32 | texture.getHeight(0) : 0;
	}

	void values(State state, RenderPass pass) {
		if (state.program.values.isEmpty()) return;
		pass.setUniform(ValueList.BLOCK, this.values.computeIfAbsent(state, s -> {
			try (var room = this.pack.device().createCommandEncoder().transientMemory().allocateGpuMapped(s.program.values.size(), 256, GpuBuffer.USAGE_UNIFORM)) {
				this.pack.values().write(s.program.values, s.draw, room.data());
				return room.slice();
			}
		}));
	}

	void pictures(ReadyProgram program, RenderPass pass, Map<String, Shown> shown) {
		for (Input input : program.inputs) this.picture(input, program, pass, shown);
	}

	/** The game shows another picture: only what depends on it. */
	void picturesOf(String changed, ReadyProgram program, RenderPass pass, Map<String, Shown> shown) {
		for (Input input : program.inputs)
			if (switch (input.place()) {
				case MATERIAL, BUMPS, SHINE -> changed.equals(program.material);
				case LIGHT -> changed.equals(LIGHT);
				default -> false;
			}) this.picture(input, program, pass, shown);
	}

	private void picture(Input input, ReadyProgram program, RenderPass pass, Map<String, Shown> shown) {
		PackFiles files = this.pack.files();
		Picture picture = this.picture(input);
		if (picture != null) {
			pass.setUniform(input.inShader(), picture.whole, input.how());
			return;
		}
		Shown now = shown.get(input.place() == Input.Place.LIGHT ? LIGHT : program.material);
		GpuSampler how = now == null ? this.pack.samplers().smooth : now.picture.texture() == this.blocks && input.place() != Input.Place.LIGHT ? this.pack.samplers().sharpUpClose(now.how) : now.how;
		GpuTextureView view = now == null ? files.white.picture().whole : now.picture;
		if (input.place() == Input.Place.BUMPS || input.place() == Input.Place.SHINE) {
			boolean bumps = input.place() == Input.Place.BUMPS;
			Picture surface = now == null ? null : this.pack.surface(view.texture(), bumps);
			view = (surface != null ? surface : (bumps ? files.even : files.black).picture()).whole;
		}
		pass.setUniform(input.inShader(), view, how);
	}

	/** The images, buffers and pictures with depth that a program uses. They have places of their own. */
	List<PackLink.Extra> extras(Program program, Translated text) {
		if (text.extras().stream().anyMatch(own -> own.binding() >= PackLink.MOST_EXTRAS))
			throw new UnsupportedOperationException(text.name() + " uses more than " + PackLink.MOST_EXTRAS + " images and buffers");
		return text.extras().stream().map(own -> {
			PackFiles.Made file = own.kind() == Translated.Kind.TEXTURE ? this.pack.files().instead(program.name(), own.name(), true) : null;
			PackLink.Kind kind = switch (own.kind()) {
				case BUFFER -> PackLink.Kind.BUFFER;
				case IMAGE -> PackLink.Kind.IMAGE;
				case TEXTURE -> PackLink.Kind.TEXTURE;
			};
			boolean exact = file == null ? wholeNumbers(own.type()) : exact(file.how()), repeated = file != null && Samplers.repeated(file.how());
			return new PackLink.Extra(own.binding(), kind, exact, repeated, () -> file != null ? file.picture().handle() : this.own(own));
		}).toList();
	}

	/** Metal's handle, 0 if there is nothing. */
	private long own(Translated.Extra wanted) {
		OwnMemory memory = this.pack.memory();
		if (wanted.kind() == Translated.Kind.BUFFER) return memory.buffer(wanted.number());
		if (memory.hasImage(wanted.name())) return memory.image(wanted.name());
		Matcher colour = COLOUR_IMAGE.matcher(wanted.name());
		if (!colour.matches()) return 0;
		int number = Integer.parseInt(colour.group(2));
		Picture picture = colour.group(1) != null ? this.pack.pictures().shadowColour(number) : this.pack.pictures().colour(number);
		Resources.settle(picture.texture);
		picture.levelsFit = false;
		return picture.handle();
	}

	/** For compute programs, which read as the full-screen ones do. */
	PackKernel kernel(Program program) {
		Translated text = program.text();
		var reader = new Input.Reader(program, true, false, List.of(), -1);
		List<Input> inputs = text.samplers().stream().map(sampler -> Input.of(sampler, reader, this.pack)).toList();
		List<Compute.Sampler> ways = new java.util.ArrayList<>();
		for (int i = 0; i < inputs.size(); i++) {
			var sampler = text.samplers().get(i);
			GpuSampler how = inputs.get(i).how();
			ways.add(new Compute.Sampler(exact(how) || wholeNumbers(sampler.type()), Samplers.repeated(how), sampler.compares()));
		}
		return new PackKernel(program, inputs, new Block(text.values(), this.pack.values()), ways, this.extras(program, text));
	}

	void run(PackKernel kernel, int width, int height) {
		if (!kernel.block.isEmpty()) this.pack.values().write(kernel.block, FOR_KERNELS, kernel.values);
		long[] pictures = kernel.inputs.stream().map(this::picture).peek(picture -> Resources.settle(picture.texture)).mapToLong(Picture::handle).toArray();
		kernel.run(pictures, width, height);
	}

	private static boolean exact(GpuSampler how) {
		return how.getMinFilter() == FilterMode.NEAREST;
	}

	/** isampler2D, uimage3D and so on can't be smoothed. */
	private static boolean wholeNumbers(String type) {
		return type.startsWith("i") || type.startsWith("u");
	}
}
