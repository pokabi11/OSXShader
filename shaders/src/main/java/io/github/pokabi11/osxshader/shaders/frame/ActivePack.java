// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.pokabi11.osxshader.metal.backend.Upscaler;
import io.github.pokabi11.osxshader.shaders.translate.SpirvCache;
import io.github.pokabi11.osxshader.shaders.translate.Translated;
import io.github.pokabi11.osxshader.shaders.translate.TranslationCache;
import io.github.pokabi11.osxshader.shaders.shadow.ShadowPace;
import io.github.pokabi11.osxshader.shaders.shadow.SunView;
import io.github.pokabi11.osxshader.shaders.library.FrameTimes;
import io.github.pokabi11.osxshader.shaders.library.PackIds;
import io.github.pokabi11.osxshader.shaders.library.WorldSize;
import io.github.pokabi11.osxshader.shaders.library.pack.Formulas;
import io.github.pokabi11.osxshader.shaders.library.pack.Pack;
import io.github.pokabi11.osxshader.shaders.library.pack.PackProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.data.AtlasIds;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The shader pack that is on, and how a frame is drawn with it:
 * <pre>
 * beginFrame      setup (once), begin, the sky behind everything
 * shadows         the world from the sun, shadowcomp; then prepare
 * solidDone       the solid world is drawn: deferred
 * beginHand       water and glass are drawn
 * endFrame        composite, final, and to the size of the window
 * </pre>
 * All on the render thread, except making it.
 */
public final class ActivePack implements AutoCloseable {
	private static final Logger LOG = LoggerFactory.getLogger("osxshader");
	private static final List<String> DIMENSIONS = List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end");
	private static final int CORES = Runtime.getRuntime().availableProcessors(), COMPILING = Math.clamp(CORES / 2, 1, 4);
	/** Seconds, for the game to know its own pipelines while it starts. */
	private static final int MOST_WAITING = 20;
	/** Until the game has settled. */
	private static final long BEFORE_OTHER_DIMENSIONS = 20_000;
	/** For tests: programs that draw nothing. */
	public static volatile Set<String> skip = Set.of();
	private static volatile @Nullable ActivePack active;

	/** What can be done beforehand, on another thread. */
	private record Loaded(String dimension, Programs programs, Map<PackFiles.Line, PackFiles.Pixels> files) {
	}

	private final Pack pack;
	private final Map<String, String> settings;
	private final PackProperties properties;
	private final Values values;
	private final Feed feed = new Feed(this);
	private @Nullable CompletableFuture<Loaded> loading;
	private boolean othersLoaded;
	private volatile boolean closed;

	/** For the dimension the player is in. */
	private @Nullable String dimension;
	private Programs programs;
	private PackFiles files;
	private Samplers samplers;
	private Mips mips;
	private OwnMemory memory;
	private CentreDepth centre;
	private boolean setUp;
	private @Nullable PackPictures pictures;
	private @Nullable SurfaceMaps surfaces;
	/** By the draw of the game's, or the name of a full-screen program. */
	private final Map<Object, ReadyProgram> ready = new HashMap<>();
	private final Map<String, PackKernel> kernels = new HashMap<>();

	/** The finished picture, if it has to be brought to the size of the window. */
	private @Nullable Picture small;
	private @Nullable Enlarge enlarge;
	private int width, height;

	private boolean drawing, shadow, solidDone, hand;
	/** While one of our own passes is opened: those go to Metal as they are. */
	private boolean opening;
	private @Nullable WorldPass open;

	/** Begins to load it in the background, for the dimension the player is in. */
	public ActivePack(Pack pack, Map<String, String> settings, PackProperties properties, PackIds numbers) {
		this.pack = pack;
		this.settings = settings;
		this.properties = properties;
		this.values = new Values(numbers, properties.get("endFlashShadows", "false").strip().equalsIgnoreCase("true"));
		var level = Minecraft.getInstance().level;
		String dimension = level == null ? DIMENSIONS.getFirst() : level.dimension().identifier().toString();
		CompletableFuture<Loaded> loading = this.loading = new CompletableFuture<>();
		Thread.ofPlatform().daemon().name("osxshader-pack-load").start(() -> {
			try {
				Loaded loaded = this.load(dimension);
				SeenPipelines.await(MOST_WAITING);
				loaded.programs.expect(CORES - 1);
				loading.complete(loaded);
			} catch (Throwable failure) {
				loading.completeExceptionally(failure);
			}
		});
	}

	public static @Nullable ActivePack get() {
		return active;
	}

	public static void use(@Nullable ActivePack pack) {
		active = pack;
	}

	/** Whether a frame is being drawn with a pack right now. */
	public static boolean drawing() {
		ActivePack pack = active;
		return pack != null && pack.drawing;
	}

	/** Whether the pack leaves this part of the sky to the game: sun, moon, stars, clouds. */
	public static boolean wants(String part) {
		String wish = drawing() ? active.programs.properties.get(part, "true") : "true";
		return !wish.equalsIgnoreCase("false") && !wish.equalsIgnoreCase("off");
	}

	/** Whether the pack turns something of the game's off, having its own. */
	public static boolean unwanted(String setting) {
		return active != null && Minecraft.getInstance().level != null && active.properties.get(setting, "true").equals("false");
	}

	/** The game draws the moon now. */
	public static void moon(boolean now) {
		Feed.moon = now;
	}

	private Loaded load(String dimension) throws IOException {
		Programs programs = new Programs(this.pack, this.settings, dimension, CORES - 1);
		return new Loaded(dimension, programs, PackFiles.read(this.pack, programs.properties));
	}

	/** Any other thread: returns when loading is done or has failed. The first frame tells what went wrong. */
	public void await() {
		CompletableFuture<Loaded> loading = this.loading;
		if (loading != null) loading.handle((loaded, failure) -> null).join();
	}

	/** Other dimensions, too: the way through a portal would take many seconds longer the first time. What comes of it is in the cache. */
	private void loadOthers() {
		if (this.othersLoaded) return;
		this.othersLoaded = true;
		String here = this.dimension;
		Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("osxshader-pack-other-dimensions").start(() -> {
			try {
				Thread.sleep(BEFORE_OTHER_DIMENSIONS);
				for (String other : DIMENSIONS) if (!other.equals(here) && !this.closed) new Programs(this.pack, this.settings, other, 2);
			} catch (InterruptedException | IOException | RuntimeException later) {
				// (reported when the player goes there)
			}
		});
	}

	public GpuDevice device() {
		return RenderSystem.getDevice();
	}

	/** What the programs are told about the game. */
	public Values values() {
		return this.values;
	}

	/** null before the first frame. */
	public @Nullable Programs programs() {
		return this.programs;
	}

	public PackPictures pictures() {
		return this.pictures;
	}

	Feed feed() {
		return this.feed;
	}

	PackFiles files() {
		return this.files;
	}

	Samplers samplers() {
		return this.samplers;
	}

	Mips mips() {
		return this.mips;
	}

	OwnMemory memory() {
		return this.memory;
	}

	@Nullable Picture surface(GpuTexture colours, boolean bumps) {
		return this.surfaces == null ? null : bumps ? this.surfaces.normals(colours) : this.surfaces.shine(colours);
	}

	private static RenderTarget screen() {
		return Minecraft.getInstance().gameRenderer.mainRenderTarget();
	}

	GpuFormat screenFormat() {
		return screen().getColorTexture().getFormat();
	}

	/** How far the path of the sun and the moon is tilted. */
	public float sunPathDegrees() {
		return this.programs.globals.number("sunPathRotation", 0);
	}

	public boolean hasShadows() {
		return this.programs != null && this.programs.find("shadow") != null;
	}

	/** The game is about to draw the world, as seen through this. */
	public void beginFrame(Matrix4fc projection) {
		Minecraft game = Minecraft.getInstance();
		if (game.level == null) return;
		var camera = game.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
		FrameTimes.frame();
		List<GpuTexture> sheets = new ArrayList<>();
		game.getAtlasManager().forEach((id, sheet) -> sheets.add(sheet.getTexture().texture()));
		this.feed.beginFrame(game.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView().texture(), sheets);
		try {
			this.fitDimension(game.level.dimension().identifier().toString());
			this.fitSize();
			if (this.programs.reads("normals") || this.programs.reads("specular")) {
				if (this.surfaces == null) this.surfaces = new SurfaceMaps(this.device());
				this.surfaces.update(game.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS), game.getResourceManager());
			}
			SeenPipelines.writeWhenQuiet();
			this.values.begin(game, projection, this.width, this.height, this.programs.globals);
			// (a pack that also writes down in its memory what the sun sees needs that every frame)
			boolean writes = this.hasShadows() && this.programs.find("shadow").text().extras().stream().anyMatch(own -> own.kind() != Translated.Kind.TEXTURE);
			boolean keepShadows = this.hasShadows() && !writes && ShadowPace.keep(this.pictures, camera.pos, this.values.light());
			this.pictures.beginFrame(camera.fogData.color, !keepShadows);
			if (this.values.fresh()) this.pictures.forgetHistory();
			if (keepShadows) {
				this.values.sunSees(ShadowPace.projection(), ShadowPace.view(camera.pos));
			} else {
				SunView.aim(this);
				if (writes) ShadowPace.forget();
				else ShadowPace.drew(this.pictures, camera.pos, this.values.light(), this.values.sunProjection(), this.values.sunView());
			}
			this.shadow = this.solidDone = this.hand = false;
			this.drawing = true;
			this.memory.beginFrame(this.width, this.height);
			if (!this.setUp) this.run("setup");
			this.setUp = true;
			this.run("begin");
			Program sky = this.programs.find("gbuffers_skybasic");
			if (sky != null) this.draw(this.ready("behind the world", () -> ReadyProgram.sky(this, sky)));
		} catch (IOException failure) {
			throw new UncheckedIOException(failure);
		}
	}

	private void fitDimension(String now) throws IOException {
		if (now.equals(this.dimension)) return;
		this.release();
		long start = System.nanoTime();
		Loaded loaded = this.loaded(now);
		this.programs = loaded.programs;
		this.values.use(Formulas.compile(this.programs.properties));
		this.samplers = new Samplers(this.device());
		this.mips = new Mips(this.device(), this.samplers);
		this.files = new PackFiles(this.device(), this.samplers, this.pack, this.programs.properties, loaded.files, (int) this.programs.globals.number("noiseTextureResolution", 256));
		this.memory = new OwnMemory(this.programs.properties);
		this.centre = new CentreDepth(this.device());
		this.setUp = false;
		this.dimension = now;
		LOG.info("Pack {} initialized in {}: programs {} ms (translated: {})", this.pack.name(), now, millis(start), TranslationCache.DISK);
		this.loadOthers();
	}

	private Loaded loaded(String dimension) throws IOException {
		CompletableFuture<Loaded> loading = this.loading;
		this.loading = null;
		if (loading != null) {
			try {
				Loaded loaded = loading.join();
				if (loaded.dimension.equals(dimension)) return loaded;
			} catch (CompletionException failed) {
				// (once more here, where it is reported)
			}
		}
		return this.load(dimension);
	}

	private static long millis(long since) {
		return (System.nanoTime() - since) / 1_000_000;
	}

	private void fitSize() {
		RenderTarget screen = screen();
		this.width = Math.max(1, Math.round(screen.width * WorldSize.get()));
		this.height = Math.max(1, Math.round(screen.height * WorldSize.get()));
		boolean full = this.width == screen.width && this.height == screen.height;
		if (this.small != null && (full || this.small.width() != this.width || this.small.height() != this.height)) {
			this.small.close();
			this.small = null;
		}
		if (!full && this.small == null) this.small = new Picture(this.device(), "finished", this.screenFormat(), this.width, this.height, 1, false);
		PackPictures before = this.pictures;
		if (before != null && before.width == this.width && before.height == this.height) return;
		this.pictures = new PackPictures(this.device(), this.mips, this.programs, this.width, this.height);
		if (before == null) {
			this.makeAllReady();
		} else {
			this.pictures.takeHistory(before);
			before.close();
		}
	}

	/** All full-screen programs, and what the game has drawn with packs before: several at once, because each takes Metal a while. */
	private void makeAllReady() {
		long start = System.nanoTime();
		Map<Object, Supplier<ReadyProgram>> wanted = new LinkedHashMap<>();
		for (WorldDraw draw : this.programs.expected()) wanted.put(draw, () -> ReadyProgram.world(this, draw));
		List<Program> steps = new ArrayList<>(List.of(this.programs.last()));
		for (String phase : Programs.PHASES) steps.addAll(this.programs.steps(phase));
		for (Program step : steps) {
			if (step.compute()) this.kernel(step);
			else wanted.put(step.name(), () -> ReadyProgram.screen(this, step));
		}
		try (var threads = Executors.newFixedThreadPool(COMPILING, Thread.ofPlatform().daemon().name("osxshader-compile-", 0).factory())) {
			Map<Object, Future<ReadyProgram>> making = new LinkedHashMap<>();
			wanted.forEach((what, make) -> making.put(what, threads.submit(make::get)));
			making.forEach((what, one) -> {
				try {
					this.know(what, one.get());
				} catch (ExecutionException later) {
					// (tried again when it is needed, and then it is reported)
				} catch (InterruptedException e) {
					throw new IllegalStateException("The game ends", e);
				}
			});
		}
		LOG.info("Pack {} at {}x{}: {} pipelines {} ms (compiled: {})", this.pack.name(), this.width, this.height, this.ready.size(), millis(start), SpirvCache.DISK);
	}

	private ReadyProgram know(Object what, ReadyProgram made) {
		this.ready.put(what, made);
		if (!made.screen) this.feed.know(made);
		return made;
	}

	private ReadyProgram ready(Object what, Supplier<ReadyProgram> make) {
		ReadyProgram there = this.ready.get(what);
		return there != null ? there : this.know(what, make.get());
	}

	/** The pack's program for one of the game's ways to draw. */
	ReadyProgram world(WorldDraw draw) {
		return this.ready(draw, () -> {
			SeenPipelines.add(draw);
			return ReadyProgram.world(this, draw);
		});
	}

	private PackKernel kernel(Program program) {
		PackKernel there = this.kernels.get(program.name());
		if (there == null) this.kernels.put(program.name(), there = this.feed.kernel(program));
		return there;
	}

	/** The full-screen and compute programs of a step. */
	private void run(String phase) {
		for (Program program : this.programs.steps(phase)) {
			if (skip.contains(program.name())) continue;
			if (program.compute()) this.feed.run(this.kernel(program), this.width, this.height);
			else this.draw(this.ready(program.name(), () -> ReadyProgram.screen(this, program)));
		}
	}

	private void draw(ReadyProgram program) {
		if (!program.draws()) return;
		RenderPassDescriptor into = this.into(program);
		try (RenderPass pass = this.open(program, into)) {
			pass.setPipeline(program.pipeline);
			float[] part = program.program.part();
			if (part != null) {
				int across = into.renderArea().width(), down = into.renderArea().height();
				pass.setViewport((int) (across * part[1]), (int) (down * part[2]), (int) (across * part[0]), (int) (down * part[0]));
			}
			this.feed.pictures(program, pass, Map.of());
			this.feed.values(this.feed.state(program, Map.of()), pass);
			pass.draw(6, 1, 0, 0);
		}
		if (!program.shadow) this.pictures.turn(program.turned);
	}

	private RenderPassDescriptor into(ReadyProgram program) {
		if (!program.program.last()) return this.pictures.into(program);
		GpuTextureView screen = this.small != null ? this.small.whole : screen().getColorTextureView();
		return Passes.builder(() -> "Shader pack final").withColorAttachment(screen).build();
	}

	/** A pass for a program of the world's. */
	RenderPass open(ReadyProgram program) {
		return this.open(program, this.into(program));
	}

	private RenderPass open(ReadyProgram program, RenderPassDescriptor into) {
		this.feed.prepare(program, into);
		this.opening = true;
		try {
			return this.device().createCommandEncoder().createRenderPass(into);
		} finally {
			this.opening = false;
		}
	}

	/** Whether the game wants to draw into its picture of the world, which is the pack's part. */
	public boolean takes(RenderPassDescriptor pass) {
		if (!this.drawing || this.opening || pass.layout().subpasses().size() != 1) return false;
		var colours = pass.layout().subpass(0).colorAttachments();
		if (colours.isEmpty() || colours.getByte(0) < 0) return false;
		return pass.attachments().get(colours.getByte(0)).textureView().texture() == screen().getColorTexture();
	}

	void opened(WorldPass pass) {
		if (this.open != null) throw new IllegalStateException("The world is being drawn already");
		this.open = pass;
	}

	void closed(WorldPass pass) {
		if (this.open == pass) this.open = null;
	}

	private void suspend() {
		if (this.open != null) this.open.suspend();
	}

	public boolean inShadow() {
		return this.shadow;
	}

	boolean inHand() {
		return this.hand;
	}

	/** What is drawn until {@link #endShadows} goes into the shadow map. */
	public void beginShadows() {
		this.suspend();
		this.shadow = true;
		this.feed.valuesChanged();
	}

	/** drawn: false if the map of the last frame stays, or if there is none. */
	public void endShadows(boolean drawn) {
		this.suspend();
		this.shadow = false;
		this.feed.valuesChanged();
		if (drawn) {
			this.run("shadowcomp");
			for (int i = 0; i < 8; i++) if (this.pictures.shadowWish(i).levels()) this.mips.make(this.pictures.shadowColour(i));
		}
		this.run("prepare");
	}

	/** Everything solid in the world is drawn. */
	public void solidDone() {
		if (!this.drawing || this.shadow || this.solidDone) return;
		this.suspend();
		this.pictures.keepSolidDepth(this.programs.reads("depthtex2"));
		this.run("deferred");
		this.pictures.nextPhase();
		this.solidDone = true;
	}

	public void beginHand() {
		if (!this.drawing) return;
		this.solidDone();
		this.suspend();
		this.hand = true;
	}

	public void endFrame() {
		if (!this.drawing) return;
		try {
			this.solidDone();
			this.suspend();
			// (before the hand comes into it: nobody looks at that)
			float centre = this.programs.asks("centerDepthSmooth") ? this.centre.next(this.pictures.depth(0)) : 1;
			if (this.hand && this.programs.readsAtTheEnd("depthtex0")) this.pictures.addHandDepth(this.samplers);
			this.run("composite");
			Program last = this.programs.last();
			this.draw(this.ready(last.name(), () -> ReadyProgram.screen(this, last)));
			if (this.small != null) this.toWindow();
			this.values.end(centre);
		} finally {
			this.drawing = this.shadow = this.hand = false;
		}
	}

	private void toWindow() {
		GpuTextureView screen = screen().getColorTextureView();
		this.opening = true;
		try {
			if (WorldSize.metalFx() && Upscaler.run(this.small.whole, screen)) return;
			this.enlarge = Enlarge.fitting(this.enlarge, this.device(), this.screenFormat(), null);
			this.enlarge.run(this.small.whole, screen, null);
		} finally {
			this.opening = false;
		}
	}

	/** Something went wrong in it. */
	public void abortFrame() {
		this.drawing = this.shadow = this.hand = false;
		this.suspend();
		this.open = null;
	}

	/** All that belongs to a dimension. */
	private void release() {
		this.dimension = null;
		this.feed.forget();
		this.ready.values().forEach(ReadyProgram::close);
		this.ready.clear();
		this.kernels.values().forEach(PackKernel::close);
		this.kernels.clear();
		for (AutoCloseable one : new AutoCloseable[] {this.pictures, this.files, this.mips, this.samplers, this.memory, this.centre}) {
			try {
				if (one != null) one.close();
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}
		this.pictures = null;
		this.programs = null;
	}

	@Override
	public void close() {
		this.closed = true;
		SeenPipelines.write();
		this.loading = null;
		this.abortFrame();
		this.release();
		for (AutoCloseable one : new AutoCloseable[] {this.surfaces, this.small, this.enlarge}) {
			try {
				if (one != null) one.close();
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}
	}
}
