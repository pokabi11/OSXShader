// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import io.github.pokabi11.osxshader.shaders.translate.GameDraws;
import io.github.pokabi11.osxshader.shaders.translate.NotMeant;
import io.github.pokabi11.osxshader.shaders.translate.Supply;
import io.github.pokabi11.osxshader.shaders.translate.Translated;
import io.github.pokabi11.osxshader.shaders.translate.Translator;
import io.github.pokabi11.osxshader.shaders.library.ShadowReach;
import io.github.pokabi11.osxshader.shaders.library.pack.AlphaTest;
import io.github.pokabi11.osxshader.shaders.library.pack.CodeStage;
import io.github.pokabi11.osxshader.shaders.library.pack.Formulas;
import io.github.pokabi11.osxshader.shaders.library.pack.Pack;
import io.github.pokabi11.osxshader.shaders.library.pack.PackException;
import io.github.pokabi11.osxshader.shaders.library.pack.PackProgram;
import io.github.pokabi11.osxshader.shaders.library.pack.PackProperties;
import io.github.pokabi11.osxshader.shaders.library.pack.PassConstants;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/** A pack's programs for one dimension, translated. Making this takes a while and needs nothing of the graphics chip: any thread. */
public final class Programs {
	/** The steps of a frame that are full-screen or compute programs; each can have many, which run by number. */
	static final List<String> PHASES = List.of("setup", "begin", "shadowcomp", "prepare", "deferred", "composite");
	private static final Pattern STEP = Pattern.compile("(" + String.join("|", PHASES) + ")(\\d*)(_[a-z])?"), COLOUR = Pattern.compile("colortex\\d+|gcolor|gdepth|gnormal|composite|gaux[1-4]"),
		COLOUR_IMAGE = Pattern.compile("(shadow)?colorimg(\\d+)");
	/** For packs without a last program: what is there is shown. */
	private static final String SHOW_VERTEX = """
		#version 120
		varying vec2 place;
		void main() {
			gl_Position = ftransform();
			place = gl_MultiTexCoord0.xy;
		}
		""", SHOW_FRAGMENT = """
		#version 120
		uniform sampler2D colortex0;
		varying vec2 place;
		void main() {
			gl_FragData[0] = vec4(texture2D(colortex0, place).rgb, 1.0);
		}
		""";
	/** For what a pack has no program for at all: about as the game draws it. The sun has no light on it, and isn't darkened. */
	private static final String GAME_VERTEX = """
		#version 120
		varying vec2 place;
		varying vec2 light;
		varying vec4 tint;
		void main() {
			gl_Position = ftransform();
			place = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
			light = gl_MultiTexCoord1.xy == vec2(0.0) ? vec2(-1.0) : (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
			tint = gl_Color;
		}
		""", GAME_FRAGMENT = """
		#version 120
		uniform sampler2D gtexture;
		uniform sampler2D lightmap;
		varying vec2 place;
		varying vec2 light;
		varying vec4 tint;
		/* DRAWBUFFERS:0 */
		void main() {
			vec4 colour = texture2D(gtexture, place) * tint;
			if (light.x >= 0.0) colour *= texture2D(lightmap, light);
			gl_FragData[0] = colour;
		}
		""";

	/** One that waits to be translated. */
	private record Draft(PackProgram file, String vertex, String fragment, boolean compute) {
	}

	/** A program made to fit one of the game's ways to draw. alpha: pixels below it are left out. */
	record Fitted(Program program, Translated text, float alpha) {
	}

	private final String folder;
	public final PackProperties properties;
	/** What the pack says in all of its programs together. */
	public final PassConstants globals;
	public final ShadowReach.Answer shadowReach;
	final Blending blending;
	private final Translator translator;
	private final Map<String, Program> drawing = new HashMap<>();
	private final Map<String, List<Program>> steps = new HashMap<>();
	private final Set<String> read = new HashSet<>(), readAtTheEnd = new HashSet<>(), asked = new HashSet<>();
	private final Set<Integer> shadowImages;
	private final Program show;
	private @Nullable Program likeTheGame;

	/** threads: how many may work on it. */
	Programs(Pack pack, Map<String, String> settings, String dimension, int threads) throws PackException {
		Map<String, String> macros = PackMacros.all(), chosen = pack.optionValues(settings);
		this.folder = pack.dimensionFolder(dimension);
		this.properties = pack.properties(settings, macros);
		this.shadowReach = ShadowReach.assess(pack.contentFingerprint(), chosen, dimension);
		this.blending = new Blending(this.properties);
		this.translator = new Translator(OwnMemory.declared(this.properties));
		List<Draft> drafts = this.drafts(pack, settings, macros);
		Translated[] texts = new Translated[drafts.size()];
		RuntimeException[] failures = new RuntimeException[drafts.size()];
		each(drafts.size(), threads, i -> {
			try {
				texts[i] = this.translate(drafts.get(i));
			} catch (NotMeant left) {
				// (without a program for something of the world another one does it, a step is left out)
				LoggerFactory.getLogger("osxshader").info("Left out: {}", left.getMessage());
			} catch (RuntimeException failure) {
				failures[i] = failure;
			}
		});
		for (RuntimeException failure : failures) if (failure != null) throw failure;
		PassConstants globals = PassConstants.NONE;
		for (int i = 0; i < texts.length; i++) if (texts[i] != null) globals = this.add(drafts.get(i), texts[i], globals);
		this.globals = globals;
		this.show = new Program("final", SHOW_VERTEX, SHOW_FRAGMENT, this.onScreen("final (OSXShader)", SHOW_VERTEX, SHOW_FRAGMENT), PassConstants.NONE, false, null);
		this.steps.values().forEach(some -> some.sort(Comparator.comparingInt(Programs::number).thenComparing(program -> !program.compute()).thenComparing(Program::name)));
		this.shadowImages = this.images(true);
		this.all().forEach(program -> program.text().values().fields().forEach(field -> this.asked.add(field.name())));
		this.asked.addAll(Formulas.compile(this.properties).requiredInputs());
	}

	/** Those the game will use: a pack may have others, for other mods or put aside. */
	private List<Draft> drafts(Pack pack, Map<String, String> settings, Map<String, String> macros) throws PackException {
		Map<String, String> definitions = pack.definitions(settings, macros);
		List<Draft> drafts = new ArrayList<>();
		for (PackProgram file : pack.programs(this.folder)) {
			String name = file.name();
			Matcher step = STEP.matcher(name);
			boolean known = step.matches(), world = WorldDraw.INSTEAD.containsKey(name) || name.equals("gbuffers_basic") || name.equals("shadow");
			if (!known && !world && !name.equals("final") || !this.properties.programEnabled(file.identifier(), definitions)) continue;
			Set<CodeStage> stages = file.paths().keySet();
			if (known && stages.contains(CodeStage.COMPUTE))
				drafts.add(new Draft(file, pack.source(file.paths().get(CodeStage.COMPUTE), settings, macros), "", true));
			// (one with a letter is a compute program of another; before the first frame there is nothing to draw into)
			if (known && (step.group(3) != null || step.group(1).equals("setup")) || !stages.contains(CodeStage.VERTEX) && !stages.contains(CodeStage.FRAGMENT)) continue;
			if (stages.contains(CodeStage.GEOMETRY) || stages.contains(CodeStage.TESS_CONTROL) || stages.contains(CodeStage.TESS_EVALUATION))
				throw new UnsupportedOperationException("it needs geometry or tessellation shaders, which Metal doesn't have (" + file.identifier() + ")");
			if (!stages.contains(CodeStage.VERTEX) || !stages.contains(CodeStage.FRAGMENT)) throw new PackException("half of the program " + file.identifier() + " is missing");
			drafts.add(new Draft(file, pack.source(file.paths().get(CodeStage.VERTEX), settings, macros), pack.source(file.paths().get(CodeStage.FRAGMENT), settings, macros), false));
		}
		return drafts;
	}

	/** One for the world is translated again for each way the game draws; until then this tells what it reads and which colours it draws. */
	private Translated translate(Draft draft) {
		if (draft.compute) return this.translator.compute(draft.file.identifier(), draft.vertex);
		return this.onScreen(draft.file.identifier(), draft.vertex, draft.fragment);
	}

	private Translated onScreen(String name, String vertex, String fragment) {
		return this.translator.program(name, vertex, fragment, Supply.SCREEN, AlphaTest.OFF);
	}

	private PassConstants add(Draft draft, Translated text, PassConstants globals) {
		String name = draft.file.name();
		Matcher step = STEP.matcher(name);
		PassConstants own = PassConstants.in(text.constants());
		if (!draft.compute) {
			for (var sampler : text.samplers()) {
				this.read.add(sampler.name());
				if (name.startsWith("composite") || name.equals("final")) this.readAtTheEnd.add(sampler.name());
			}
		}
		Program program = new Program(name, draft.vertex, draft.fragment, text, own, draft.compute, this.part(draft.file));
		if (step.matches()) this.steps.computeIfAbsent(step.group(1), phase -> new ArrayList<>()).add(program);
		else this.drawing.put(name, program);
		return draft.compute ? globals : globals.and(own);
	}

	/** scale.PROGRAM = SIZE, or SIZE LEFT BOTTOM; one for this dimension (scale.world0/composite) before one for all. */
	private float @Nullable [] part(PackProgram file) {
		String text = this.properties.get("scale." + file.identifier(), this.properties.get("scale." + file.name(), ""));
		if (text.isBlank()) return null;
		float[] part = numbers(text, 3);
		if (part == null || !(part[0] > 0 && part[0] <= 1)) throw new UnsupportedOperationException("scale." + file.name() + " can't be " + text);
		return part;
	}

	/** As many as there are, up to most; null if something else is among them. */
	private static float @Nullable [] numbers(String text, int most) {
		String[] words = text.strip().split("\\s+");
		float[] numbers = new float[most];
		if (words.length > most) return null;
		try {
			for (int i = 0; i < words.length; i++) numbers[i] = Float.parseFloat(words[i]);
			return numbers;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static int number(Program program) {
		Matcher step = STEP.matcher(program.name());
		return step.matches() && !step.group(2).isEmpty() ? Integer.parseInt(step.group(2)) : 0;
	}

	/** Does tasks 0, 1, 2 ... on several threads. Returns when all are done. */
	private static void each(int tasks, int threads, IntConsumer task) {
		AtomicInteger next = new AtomicInteger();
		List<Thread> working = new ArrayList<>();
		for (int i = 0; i < Math.min(tasks, threads); i++)
			working.add(Thread.ofPlatform().daemon().name("osxshader-translate-" + i).priority(Thread.currentThread().getPriority()).start(() -> {
				for (int at = next.getAndIncrement(); at < tasks; at = next.getAndIncrement()) task.accept(at);
			}));
		try {
			for (Thread thread : working) thread.join();
		} catch (InterruptedException e) {
			throw new IllegalStateException("The game ends", e);
		}
	}

	/** One of the world's programs or the last one; null if the pack has none of that name. */
	public @Nullable Program find(String name) {
		return this.drawing.get(name);
	}

	Program last() {
		return this.drawing.getOrDefault("final", this.show);
	}

	/** In the order they run. */
	List<Program> steps(String phase) {
		return this.steps.getOrDefault(phase, List.of());
	}

	private Stream<Program> all() {
		return Stream.concat(this.drawing.values().stream(), this.steps.values().stream().flatMap(Collection::stream));
	}

	/** Whether one that draws has a sampler of that name. */
	public boolean reads(String sampler) {
		return this.read.contains(sampler);
	}

	/** Whether one asks for a value of the game by that name, itself or in a formula. */
	boolean asks(String value) {
		return this.asked.contains(value);
	}

	boolean readsAtTheEnd(String sampler) {
		return this.readAtTheEnd.contains(sampler);
	}

	boolean readsShadowColour(int number) {
		return this.read.contains("shadowcolor" + number) || number == 0 && this.read.contains("shadowcolor") || this.shadowImages.contains(number);
	}

	/** Colours that a full-screen program finds drawn already in the same frame. */
	Set<Integer> drawnBefore(Program program) {
		Set<Integer> drawn = new HashSet<>();
		for (String phase : PHASES)
			for (Program step : this.steps(phase)) {
				if (step.name().equals(program.name())) return drawn;
				if (!step.compute() && !step.onShadows()) drawn.addAll(step.text().colours());
			}
		return program.last() ? drawn : Set.of();
	}

	/** Colours that change sides after a full-screen program: those it draws, unless the pack says otherwise (flip.PROGRAM.COLOUR). */
	Set<Integer> turned(Program program) {
		Set<Integer> turned = new HashSet<>(program.last() || program.compute() ? List.of() : program.text().colours());
		turned.remove(-1);
		String own = "flip." + program.name() + ".";
		this.properties.values().forEach((name, value) -> {
			if (!name.startsWith(own)) return;
			int colour = PassConstants.buffer(name.substring(own.length()));
			if (PassConstants.yes(value.strip(), false)) turned.add(colour);
			else turned.remove(colour);
		});
		return turned;
	}

	/** What the game has drawn with packs before and would draw with this one. */
	List<WorldDraw> expected() {
		boolean shadows = this.drawing.containsKey("shadow");
		return SeenPipelines.all().stream().filter(draw -> shadows || !draw.shadow()).toList();
	}

	/** Translated for that, so that the game doesn't have to stop later. */
	void expect(int threads) {
		List<WorldDraw> all = this.expected();
		each(all.size(), threads, i -> {
			try {
				this.fit(all.get(i));
			} catch (RuntimeException later) {
				// (reported if it is really needed)
			}
		});
	}

	Fitted fit(WorldDraw draw) {
		Program program = this.program(draw.program());
		boolean keepsWaterOut = draw.keepsWaterOut();
		AlphaTest leftOut;
		try {
			leftOut = keepsWaterOut ? AlphaTest.OFF : AlphaTest.read(this.properties.get("alphaTest." + program.name(), ""), draw.leftOut());
		} catch (PackException e) {
			throw new UnsupportedOperationException(e.getMessage(), e);
		}
		Translated text = this.translator.program(this.folder + "/" + program.name(), program.vertex(), program.fragment(), GameDraws.supply(draw.original(), draw.shadow(), draw.hand()), leftOut);
		return new Fitted(program, keepsWaterOut ? text.withoutPixels() : text, leftOut.reference());
	}

	/** The program for the sky, made to cover the whole screen behind the world. */
	Translated behind(Program sky) {
		return this.translator.program(this.folder + "/" + sky.name(), sky.vertex(), sky.fragment(), Supply.BEHIND, AlphaTest.OFF);
	}

	/** Or what does its work. */
	private Program program(String name) {
		for (String next = name; next != null; next = WorldDraw.INSTEAD.get(next)) if (this.drawing.containsKey(next)) return this.drawing.get(next);
		synchronized (this) {
			if (this.likeTheGame == null)
				this.likeTheGame = new Program("gbuffers_basic", GAME_VERTEX, GAME_FRAGMENT, this.onScreen("gbuffers_basic (OSXShader)", GAME_VERTEX, GAME_FRAGMENT),
					PassConstants.NONE, false, null);
			return this.likeTheGame;
		}
	}

	/** Numbers of the colours that programs write pixel by pixel. */
	private Set<Integer> images(boolean shadow) {
		Set<Integer> numbers = new HashSet<>();
		this.all().flatMap(program -> program.text().extras().stream()).map(own -> COLOUR_IMAGE.matcher(own.name())).filter(Matcher::matches)
			.filter(name -> name.group(1) != null == shadow).forEach(name -> numbers.add(Integer.parseInt(name.group(2))));
		return numbers;
	}

	/** For each colour that some program uses. */
	Map<Integer, PackPictures.Wish> wishes() {
		Set<Integer> images = this.images(false), used = new HashSet<>(images), levels = new HashSet<>();
		this.all().forEach(program -> {
			if (!program.compute() && !program.onShadows() && !program.name().equals("shadow")) used.addAll(program.text().colours());
			for (var sampler : program.text().samplers()) if (COLOUR.matcher(sampler.name()).matches()) used.add(PassConstants.buffer(sampler.name()));
			levels.addAll(program.constants().mipmapped());
		});
		Map<Integer, float[]> sizes = new HashMap<>();
		this.properties.values().forEach((name, value) -> {
			if (!name.startsWith("size.buffer.")) return;
			float[] size = numbers(value, 2);
			if (size == null || !(size[0] > 0) || !(size[1] > 0)) throw new UnsupportedOperationException(name + " can't be " + value);
			// (with a point it is a part of the screen, without one it is pixels)
			sizes.put(PassConstants.buffer(name.substring("size.buffer.".length())), new float[] {size[0], size[1], value.contains(".") ? 1 : 0});
		});
		Map<Integer, PackPictures.Wish> wishes = new TreeMap<>();
		for (int number : used) {
			if (number < 0) continue;
			float[] colour = PassConstants.colour(this.globals.buffers("ClearColor").get(number));
			wishes.put(number, new PackPictures.Wish(Formats.of(this.globals.buffers("Format").getOrDefault(number, "RGBA8")), PassConstants.yes(this.globals.buffers("Clear").get(number), true),
				colour == null ? null : new Vector4f(colour), levels.contains(number), sizes.get(number), false, images.contains(number)));
		}
		return wishes;
	}

	Map<Integer, PackPictures.Wish> shadowWishes() {
		Map<Integer, PackPictures.Wish> wishes = new HashMap<>();
		for (int number = 0; number < 8; number++) {
			float[] colour = PassConstants.colour(this.globals.shadowBuffers("ClearColor").get(number));
			wishes.put(number, new PackPictures.Wish(Formats.of(this.globals.shadowBuffers("Format").getOrDefault(number, "RGBA8")), PassConstants.yes(this.globals.shadowBuffers("Clear").get(number), true),
				colour == null ? null : new Vector4f(colour), PassConstants.yes(this.globals.shadowBuffers("Mipmap").get(number), this.globals.yes("generateShadowColorMipmap")), null,
				PassConstants.yes(this.globals.shadowBuffers("Nearest").get(number), false), this.shadowImages.contains(number)));
		}
		return wishes;
	}
}
