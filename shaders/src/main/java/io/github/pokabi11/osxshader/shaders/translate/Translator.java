// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import io.github.pokabi11.osxshader.shaders.translate.Item.Kind;
import io.github.pokabi11.osxshader.shaders.translate.Item.Variable;
import io.github.pokabi11.osxshader.shaders.translate.Translated.Extra;
import io.github.pokabi11.osxshader.shaders.translate.Translated.Sampler;
import io.github.pokabi11.osxshader.shaders.library.pack.AlphaTest;
import io.github.pokabi11.osxshader.shaders.library.pack.PackException;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * Turns the programs of a shader pack, written for OpenGL in the last twenty years, into the language that the game compiles today.
 * The pack's functions stay as they are but for some names; what a program gets and gives is declared anew around them. Any thread.
 */
public final class Translator {
	/** The pack's own pictures that programs write to: the format of each, and the names they are read by. */
	public record Pictures(Map<String, String> formats, Set<String> samplers) {
		public Pictures {
			formats = new TreeMap<>(formats);
			samplers = new TreeSet<>(samplers);
		}
	}

	private static final int MOST_COLOURS = 8;
	private static final Set<String> FLAT_PICTURES = Set.of("sampler2D", "sampler2DShadow", "samplerCube", "isampler2D", "usampler2D"), MATERIAL = Set.of("texture", "gtexture", "tex");
	private static final Map<String, String> MATRICES = Map.of("gl_ModelViewMatrix", "mat4", "gl_ProjectionMatrix", "mat4", "gl_ModelViewProjectionMatrix", "mat4", "gl_NormalMatrix", "mat3", "gl_TextureMatrix", "mat4");
	private static final int TEXTURE_MATRICES = 8;
	/** They are the same for all corners of a thing; some packs ask for them as if they weren't. */
	private static final Set<String> OF_THE_THING = Set.of("blockEntityId", "entityId", "currentRenderedItemId");
	/** Goes from the corners to the pixels by names that OpenGL has for it. In the program for pixels the colour has the name it had before. */
	private static final Map<String, Variable> OLD_WAYS = Map.of("gl_FogFragCoord", new Variable("gl_FogFragCoord", "float", 0, null), "gl_TexCoord", new Variable("gl_TexCoord", "vec4", 8, null),
		"gl_FrontColor", new Variable("gl_FrontColor", "vec4", 0, null));
	private static final Map<String, String> FOG = Map.of("gl_Fog_color", "vec4", "gl_Fog_density", "float", "gl_Fog_start", "float", "gl_Fog_end", "float", "gl_Fog_scale", "float");
	private static final String FOG_TEXT = """
		struct osx_FogKind { vec4 color; float density; float start; float end; float scale; };
		osx_FogKind osx_Fog = osx_FogKind(osx_Fog_color, osx_Fog_density, osx_Fog_start, osx_Fog_end, osx_Fog_scale);
		""", VERSION = "#version 450\n";

	private final Pictures own;
	/** What was read, as long as there is room: the game draws in many ways with one program. */
	private final Map<String, SoftReference<Half>> known = new ConcurrentHashMap<>();

	public Translator(Pictures own) {
		this.own = own;
	}

	/** Pixels that leftOut doesn't keep aren't drawn. */
	public Translated program(String name, String corners, String pixels, Supply supply, AlphaTest leftOut) {
		return TranslationCache.get(new Object[] {name, corners, pixels, supply, leftOut, this.own}, () -> {
			try {
				return new Program(name, supply, leftOut, this.half(corners, true), this.half(pixels, false)).translated();
			} catch (NotMeant e) {
				throw new NotMeant(name + ": " + e.getMessage());
			} catch (PackException e) {
				throw new UnsupportedOperationException(name + ": " + e.getMessage(), e);
			}
		});
	}

	public Translated compute(String name, String code) {
		return TranslationCache.get(new Object[] {name, code, this.own}, () -> {
			try {
				return new Program(name, Supply.SCREEN, AlphaTest.OFF, null, Half.read(code, false)).computing();
			} catch (NotMeant e) {
				throw new NotMeant(name + ": " + e.getMessage());
			} catch (PackException e) {
				throw new UnsupportedOperationException(name + ": " + e.getMessage(), e);
			}
		});
	}

	private Half half(String code, boolean corners) throws PackException {
		String name = (corners ? "corners " : "pixels ") + code;
		SoftReference<Half> held = this.known.get(name);
		Half half = held == null ? null : held.get();
		if (half == null) this.known.put(name, new SoftReference<>(half = Half.read(code, corners)));
		return half;
	}

	/** One program at work. */
	private final class Program {
		private final String name;
		private final Supply supply;
		private final AlphaTest leftOut;
		private final @Nullable Side corners;
		private final Side pixels;
		private final List<Side> sides = new ArrayList<>();

		private final List<ValueList.Field> wanted = new ArrayList<>();
		private final Map<String, String> samplers = new TreeMap<>();
		private final Map<String, Extra> extras = new TreeMap<>();

		Program(String name, Supply supply, AlphaTest leftOut, @Nullable Half corners, Half pixels) {
			this.name = name;
			this.supply = supply;
			this.leftOut = leftOut;
			this.corners = corners == null ? null : new Side(corners, true, supply.taken());
			this.pixels = new Side(pixels, false, supply.taken());
			if (this.corners != null) this.sides.add(this.corners);
			this.sides.add(this.pixels);
		}

		Translated translated() throws PackException {
			for (Side side : this.sides) this.asked(side);
			this.fromCorners();
			List<Integer> colours = this.colours();
			return this.finished(colours, List.of());
		}

		Translated computing() throws PackException {
			this.asked(this.pixels);
			List<Integer> group = null;
			for (Item item : this.pixels.half.all(Kind.SETTING)) {
				if (!item.layout().containsKey("local_size_x")) continue;
				group = new ArrayList<>();
				for (String way : new String[] {"x", "y", "z"}) group.add(Integer.parseInt(item.layout().getOrDefault("local_size_" + way, "1")));
			}
			if (group == null) throw new PackException("it doesn't say how many run together (local_size_x)");
			return this.finished(List.of(), List.copyOf(group));
		}

		private Translated finished(List<Integer> colours, List<Integer> group) throws PackException {
			ValueList values = ValueList.of(this.wanted);
			// (the numbers in set 1 go by name, and both sides have the same)
			int binding = 0;
			for (var extra : this.extras.entrySet()) {
				Extra e = extra.getValue();
				extra.setValue(new Extra(e.name(), e.kind(), e.type(), binding++, e.number()));
			}
			List<Sampler> samplers = this.samplers.entrySet().stream().map(sampler -> new Sampler(sampler.getKey(), sampler.getValue())).toList();
			boolean compute = this.corners == null;
			String constants = (compute ? "" : this.corners.half.constants()) + this.pixels.half.constants();
			return new Translated(this.name, compute ? this.pixels.text(values, samplers, true) : this.corners.text(values, samplers, false), compute ? "" : this.pixels.text(values, samplers, false),
				values, samplers, List.copyOf(this.extras.values()), colours, constants, group);
		}

		/** What one side wants of the game. */
		private void asked(Side side) throws PackException {
			Half half = side.half;
			for (Item item : half.items()) {
				for (Variable variable : item.variables()) {
					String name = variable.name(), type = variable.type();
					switch (item.kind()) {
						case VALUE -> {
							if (Words.NEWER.containsKey(name)) side.newer(name);
							else this.value(side, name, type, variable.length(), variable.start() == null ? null : start(variable));
						}
						case SAMPLER -> {
							if (variable.length() > 0) throw new PackException("it has a list of samplers (" + name + ")");
							if (type.endsWith("3D") || type.endsWith("2DArray") || Translator.this.own.samplers.contains(name)) this.extras.putIfAbsent(name, new Extra(name, Translated.Kind.TEXTURE, type, 0, -1));
							else if (!FLAT_PICTURES.contains(type)) throw new PackException("it reads " + name + " in a way that isn't known here (" + type + ")");
							else if (!type.equals(this.samplers.getOrDefault(name, type))) throw new PackException("its two halves read " + name + " in different ways");
							else this.samplers.put(name, type);
						}
						case IMAGE -> this.extras.putIfAbsent(name, new Extra(name, Translated.Kind.IMAGE, type, 0, -1));
						case IN -> {
							if (side.corners) this.input(side, variable);
						}
						default -> {
						}
					}
				}
				if (item.kind() == Kind.BUFFER) this.extras.putIfAbsent(buffer(item), new Extra(item.code().get(item.head()).text(), Translated.Kind.BUFFER, "buffer", 0, number(item)));
			}
			// words nobody has to declare
			for (String name : new TreeSet<>(half.used()))
				if (Words.NEWER.containsKey(name) && !side.has(name) && !half.makes(name)) side.newer(name);
			for (String word : new TreeSet<>(side.wordsOfOld())) this.old(side, word);
			if (side.corners) this.supply.values().forEach((name, type) -> this.value(side, name, type, 0, null));
		}

		private void value(Side side, String name, String type, int length, float @Nullable [] start) {
			if (!ValueList.knows(type)) throw new UnsupportedOperationException(this.name + ": it asks the game for a " + type + " (" + name + ")");
			this.wanted.add(new ValueList.Field(name, type, length, 0, 0, start));
			side.values.put(name, type + " " + length);
		}

		private static float @Nullable [] start(Variable variable) throws PackException {
			float[] start = FirstValue.of(variable.type(), Part.write(variable.start()).replace('\n', ' '));
			if (start == null) throw new PackException("the first value of " + variable.name() + " can't be read: " + Part.write(variable.start()));
			return start;
		}

		/** Something each corner has, under a name of OptiFine or Iris. */
		private void input(Side side, Variable asked) throws PackException {
			String name = asked.name();
			if (Words.NEWER.containsKey(name)) side.newer(name);
			else if (OF_THE_THING.contains(name)) this.value(side, name, asked.type(), asked.length(), null);
			else if (asked.list() || !ValueList.knows(asked.type()) || asked.type().startsWith("mat")) throw new PackException("no corner has a " + asked.as(name));
			else side.make(name, asked.type(), Supply.as(asked.type(), this.supply.corner(name)));
		}

		/** One of OpenGL's own words. */
		private void old(Side side, String word) throws PackException {
			if (Words.builtIn(word) || side.made.containsKey(word)) return;
			boolean inverse = word.endsWith("Inverse");
			String matrix = inverse ? word.substring(0, word.length() - "Inverse".length()) : word, type = MATRICES.get(matrix);
			if (type != null) {
				String given = side.corners ? this.supply.matrices().get(matrix) : null;
				int length = matrix.equals("gl_TextureMatrix") ? TEXTURE_MATRICES : 0;
				if (inverse && length == 0) {
					if (given == null) this.value(side, matrix, type, 0, null);
					side.make(word, type, "inverse(" + (given == null ? Words.inShader(matrix) : given) + ")");
				} else if (given == null) this.value(side, matrix, type, length, null);
				else side.make(word, type + (length > 0 ? "[" + length + "]" : ""), given);
			} else if (word.equals("gl_Fog")) {
				FOG.forEach((name, kind) -> this.value(side, name, kind, 0, null));
				side.fog = true;
			} else if (side.corners && word.matches("gl_(Vertex|Color|Normal|MultiTexCoord[0-7])")) {
				String kind = word.equals("gl_Normal") ? "vec3" : "vec4";
				side.make(word, kind, Supply.as(kind, this.supply.corner(word)));
			} else if (!OLD_WAYS.containsKey(word) && !(!side.corners && (word.equals("gl_Color") || word.equals("gl_FragColor") || word.equals("gl_FragData"))))
				throw new PackException("it uses " + word + ", which isn't known here");
		}

		/** What goes from the corners to the pixels: all that the pixels read. */
		private void fromCorners() throws PackException {
			Map<String, Item> sent = new HashMap<>();
			Map<String, Variable> sentAs = new HashMap<>();
			for (Item item : this.corners.half.all(Kind.OUT)) for (Variable variable : item.variables()) {
				sent.put(variable.name(), item);
				sentAs.put(variable.name(), variable);
			}
			for (Variable old : OLD_WAYS.values()) if (this.corners.half.used().contains(old.name())) sentAs.put(old.name(), old);
			Set<String> read = new HashSet<>();
			int place = 0;
			for (Item item : this.pixels.half.all(Kind.IN))
				for (Variable variable : item.variables()) {
					read.add(variable.name());
					place = this.way(variable, sentAs.get(variable.name()), item.between(), place);
				}
			for (Variable old : OLD_WAYS.values()) {
				if (!this.pixels.half.used().contains(old.name().equals("gl_FrontColor") ? "gl_Color" : old.name())) continue;
				read.add(old.name());
				place = this.way(old, sentAs.get(old.name()), "", place);
			}
			// (what nobody reads needn't be sent)
			for (Variable variable : new TreeMap<>(sentAs).values()) if (!read.contains(variable.name()) && ValueList.knows(variable.type())) this.corners.header.append(variable.as(this.corners.word(variable.name()))).append(";\n");
		}

		/** One of them. sent: null if the corners don't know it. Returns the next free place. */
		private int way(Variable read, @Nullable Variable sent, String between, int place) throws PackException {
			if (sent != null && (!sent.type().equals(read.type()) || sent.length() != read.length())) throw new PackException("its halves don't agree about " + read.name());
			if (ValueList.knows(read.type())) {
				String name = sent == null ? Words.OURS + "missing_" + read.name() : this.corners.word(read.name());
				return this.send(read, name, this.pixels.word(read.name()), between, place);
			}
			// The game's pipelines don't take whole structs: its members go by themselves.
			Item struct = this.pixels.half.struct(read.type());
			if (struct == null || read.list()) throw new PackException("a " + read.type() + " can't go from the corners to the pixels (" + read.name() + ")");
			List<String> parts = new ArrayList<>();
			for (Variable member : struct.members()) {
				if (!ValueList.knows(member.type()) || member.length() < 0) throw new PackException("a " + member.type() + " in a struct can't go from the corners to the pixels (" + read.name() + ")");
				String name = Words.OURS + "of_" + read.name() + "_" + member.name();
				place = this.send(member, name, name, between, place);
				if (sent != null) this.corners.after.append(name).append(" = ").append(this.corners.word(read.name())).append('.').append(this.corners.word(member.name())).append(";\n");
				parts.add(name);
			}
			this.pixels.whole.put(read.name(), " = " + this.pixels.word(read.type()) + "(" + String.join(", ", parts) + ")");
			return place;
		}

		private int send(Variable what, String from, String to, String between, int place) {
			boolean whole = what.type().matches("[iu].*");
			String how = "layout(location = " + place + ") " + (whole && !between.contains("flat") ? "flat " : between);
			this.corners.header.append(how).append("out ").append(what.as(from)).append(";\n");
			this.pixels.header.append(how).append("in ").append(what.as(to)).append(";\n");
			// (a pack may forget to set it, and count on 0)
			String zero = what.type() + "(0)";
			if (what.list()) this.corners.before.append("for (int i = 0; i < ").append(what.length()).append("; i++) ").append(from).append("[i] = ").append(zero).append(";\n");
			else this.corners.before.append(from).append(" = ").append(zero).append(";\n");
			return place + ValueList.columnsOf(what.type()) * Math.max(1, what.length());
		}

		/** The colours that are drawn. What a program has no picture for goes nowhere, as in OptiFine and Iris. */
		private List<Integer> colours() throws PackException {
			Side side = this.pixels;
			Map<Integer, String> names = new TreeMap<>(), kinds = new HashMap<>();
			for (int number : side.numbered()) {
				names.put(number, Words.OURS + "Colour" + number);
				kinds.put(number, "vec4");
			}
			List<Item> own = new ArrayList<>();
			for (Item item : side.half.all(Kind.OUT)) if (!item.names().contains("gl_FragDepth")) own.add(item);
			int next = 0;
			record Written(Variable variable, int number) {
			}
			List<Written> written = new ArrayList<>();
			for (Item item : own)
				for (Variable variable : item.variables()) {
					int number = item.layout().containsKey("location") ? Integer.parseInt(item.layout().get("location")) : next;
					next = number + 1;
					if (variable.list() || variable.type().startsWith("mat") || variable.type().startsWith("b") || !ValueList.knows(variable.type())) throw new PackException("it draws a " + variable.as(variable.name()));
					written.add(new Written(variable, number));
				}
			int count = 0;
			for (int number : names.keySet()) count = Math.max(count, number + 1);
			for (Written one : written) count = Math.max(count, one.number + 1);
			if (count > MOST_COLOURS) throw new PackException("it draws more than " + MOST_COLOURS + " colours at once");
			List<Integer> colours = side.half.colours();
			if (colours == null) {
				List<Integer> all = new ArrayList<>();
				for (int i = 0; i < count; i++) all.add(i);
				colours = List.copyOf(all);
			}
			int kept = Math.min(count, colours.size());

			for (Written one : written) {
				String type = one.variable.type(), kind = type.startsWith("u") ? "uvec4" : type.startsWith("i") ? "ivec4" : "vec4", name = side.word(one.variable.name());
				kinds.put(one.number, kind);
				if (type.equals(kind)) {
					names.put(one.number, name);
					continue;
				}
				// (the others are 0, and alpha is 1)
				names.put(one.number, Words.OURS + "Colour" + one.number);
				side.header.append(type).append(' ').append(name).append(";\n");
				String filled = kind + "(" + name + (switch (ValueList.rowsOf(type)) {
					case 1 -> ", 0, 0, 1)";
					case 2 -> ", 0, 1)";
					default -> ", 1)";
				});
				side.after.append(names.get(one.number)).append(" = ").append(filled).append(";\n");
			}
			for (int i = 0; i < count; i++) {
				String name = names.getOrDefault(i, Words.OURS + "Colour" + i), kind = kinds.getOrDefault(i, "vec4");
				side.header.append(i < kept ? "layout(location = " + i + ") out " : "").append(kind).append(' ').append(name).append(";\n");
			}

			if (this.leftOut.on() && names.containsKey(0) && kinds.get(0).equals("vec4")) {
				this.value(side, "alphaTestRef", "float", 0, null);
				side.after.append("if (!(").append(this.leftOut.keeps(names.get(0) + ".a", "alphaTestRef")).append(")) discard;\n");
			}
			if (this.supply.world() && side.half.used().contains("gl_FragDepth") && !side.has("gl_FragDepth")) {
				// A program that sets the depth itself makes the chip draw everything that is hidden, too. With the promise that it only
				// moves things away it doesn't have to; packs do that to give blocks a deeper surface.
				side.header.append("layout(depth_greater) out float gl_FragDepth;\n");
				side.before.append("gl_FragDepth = gl_FragCoord.z;\n");
				side.after.append("gl_FragDepth = max(gl_FragDepth, gl_FragCoord.z);\n");
			}
			return colours;
		}

		private static String buffer(Item item) throws PackException {
			return "buffer " + number(item);
		}

		private static int number(Item item) throws PackException {
			try {
				return Integer.parseInt(item.layout().getOrDefault("binding", "0"));
			} catch (NumberFormatException e) {
				throw new PackException("the number of a buffer can't be read");
			}
		}

		/** The text for corners, or for pixels, as it grows. */
		private final class Side {
			final Half half;
			final boolean corners;
			private final Set<String> taken, functions = new HashSet<>(), declared = new HashSet<>();
			/** Names it reads from the game, with their types. */
			final Map<String, String> values = new HashMap<>();
			/** Variables of ours that hold what the pack knows by that name. */
			final Map<String, String> made = new java.util.LinkedHashMap<>();
			/** Structs that were sent in pieces, put together again. */
			final Map<String, String> whole = new HashMap<>();
			private final Set<String> newer = new TreeSet<>();
			final StringBuilder header = new StringBuilder(), before = new StringBuilder(), after = new StringBuilder();
			boolean fog;

			Side(Half half, boolean corners, Set<String> taken) {
				this.half = half;
				this.corners = corners;
				this.taken = taken;
				for (Item item : half.items()) {
					this.declared.addAll(item.names());
					if (item.kind() == Kind.FUNCTION) this.functions.addAll(item.names());
				}
			}

			boolean has(String name) {
				return this.declared.contains(name);
			}

			void newer(String name) {
				this.newer.add(name);
			}

			void make(String name, String type, String value) {
				this.made.put(name, type + " " + this.word(name) + " = " + value + ";\n");
			}

			/** Those of OpenGL's words that are used, here or by what stands for a newer one. */
			Set<String> wordsOfOld() {
				Set<String> words = new HashSet<>();
				for (String name : this.half.used()) if (name.startsWith("gl_")) words.add(name);
				for (String name : this.newer) for (Part part : Part.all(Words.NEWER.get(name)[1])) if (part.text().startsWith("gl_")) words.add(part.text());
				if (this.half.used().contains("ftransform") && !this.functions.contains("ftransform")) words.addAll(Set.of("gl_ModelViewProjectionMatrix", "gl_Vertex"));
				return words;
			}

			/** The numbers of the colours it writes to by OpenGL's names. */
			Set<Integer> numbered() throws PackException {
				Set<Integer> numbers = new TreeSet<>();
				if (this.half.used().contains("gl_FragColor")) numbers.add(0);
				if (!this.half.used().contains("gl_FragData")) return numbers;
				for (Item item : this.half.items())
					for (int i = 0; i < item.code().size(); i++) {
						if (!item.code().get(i).is("gl_FragData")) continue;
						if (i + 3 >= item.code().size() || item.code().get(i + 2).kind() != Part.Kind.NUMBER || !item.code().get(i + 3).is("]")) throw new PackException("it calculates which colour it draws");
						numbers.add(Integer.parseInt(item.code().get(i + 2).text()));
					}
				return numbers;
			}

			/** The name of a variable or type of the pack in the translated text. */
			String word(String name) {
				return this.taken.contains(name) ? Words.OURS + name : name.equals("gl_Color") && !this.corners ? Words.inShader("gl_FrontColor") : name.equals("gl_FragColor") ? Words.OURS + "Colour0" : Words.inShader(name);
			}

			private String word(List<Part> code, int i) {
				String name = code.get(i).text();
				if (!code.get(i).name()) return name;
				if (i + 1 >= code.size() || !code.get(i + 1).is("(") || this.taken.contains(name)) return this.word(name);
				if (name.equals("main") && Program.this.corners != null) return Words.OURS + "main";
				if (this.functions.contains(name)) return Words.ADDED.contains(name) || !Words.function(name).equals(name) ? Words.OURS + name : name;
				return Words.function(name);
			}

			/** from: where to begin; what comes before stays as it is. */
			private void write(StringBuilder out, List<Part> code, int from) throws PackException {
				Set<Integer> grey = Program.this.supply.grey() && !this.corners ? this.ofMaterial(code) : Set.of();
				for (int i = 0; i < code.size(); i++) {
					Part part = code.get(i);
					if (part.is("gl_FragData")) {
						part.write(out, Words.OURS + "Colour" + code.get(i + 2).text());
						i += 3;
						continue;
					}
					part.write(out, i < from ? part.text() : this.word(code, i));
					if (grey.contains(i)) out.append(".rrrr");
				}
				out.append('\n');
			}

			/** Where reading the picture of what is drawn ends. */
			private Set<Integer> ofMaterial(List<Part> code) {
				Set<Integer> ends = new HashSet<>();
				for (int i = 0; i + 2 < code.size(); i++) {
					String function = code.get(i).name() && code.get(i + 1).is("(") ? this.word(code, i) : "";
					if (!function.startsWith("texture") && !function.equals("texelFetch") || function.startsWith("textureSize") || function.startsWith("textureQuery") || !MATERIAL.contains(code.get(i + 2).text())) continue;
					int end = i + 1;
					for (int depth = 0; end < code.size(); end++) {
						if (code.get(end).is("(")) depth++;
						else if (code.get(end).is(")") && --depth == 0) break;
					}
					ends.add(end);
				}
				return ends;
			}

			String text(ValueList values, List<Sampler> samplers, boolean compute) throws PackException {
				StringBuilder out = new StringBuilder(VERSION);
				if (values.size() > 0) {
					out.append(compute ? "layout(std140, set = 0, binding = 0)" : "layout(std140)").append(" uniform ").append(ValueList.BLOCK).append(" {\n");
					int number = 0;
					for (ValueList.Field field : values.fields()) {
						// (what only the other side reads can't be in the way of a name here)
						boolean mine = (field.type() + " " + field.length()).equals(this.values.get(field.name()));
						out.append(field.type()).append(' ').append(mine ? this.word(field.name()) : Words.OURS + "other" + number++).append(field.length() > 0 ? "[" + field.length() + "]" : "").append(";\n");
					}
					out.append("};\n");
				}
				int binding = 1;
				for (Sampler sampler : samplers) {
					if (compute) out.append("layout(set = 0, binding = ").append(binding++).append(") ");
					if (compute || this.has(sampler.name())) out.append("uniform ").append(sampler.type()).append(' ').append(sampler.inShader()).append(";\n");
				}
				for (Item item : this.half.items()) this.extra(out, item);
				if (this.corners) out.append(Program.this.supply.header());
				out.append(this.header);
				if (this.fog) out.append(FOG_TEXT);
				this.made.values().forEach(out::append);
				for (String name : this.newer) {
					String[] means = Words.NEWER.get(name);
					out.append(means[0]).append(' ').append(this.word(name)).append(" = ");
					this.write(out, Part.all(means[1] + ";"), 0);
				}
				if (this.half.used().contains("ftransform") && !this.functions.contains("ftransform")) out.append("vec4 osx_ftransform() { return osx_ModelViewProjectionMatrix * osx_Vertex; }\n");
				if (this.half.used().stream().anyMatch(name -> name.startsWith("shadow2D"))) out.append(Words.SHADOW_FUNCTIONS);

				for (Item item : this.half.items()) this.item(out, item);
				if (compute) return out.toString();
				out.append("void main() {\n").append(this.before);
				if (this.corners) out.append(Program.this.supply.begin());
				out.append("osx_main();\n").append(this.after);
				// (OpenGL has depths from -1 to 1, Metal from 0)
				if (this.corners) out.append("gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;\n");
				return out.append("}\n").toString();
			}

			/** Pictures that the game's pipelines don't know. */
			private void extra(StringBuilder out, Item item) {
				if (item.kind() != Kind.IMAGE && item.kind() != Kind.SAMPLER) return;
				for (Variable variable : item.variables()) {
					Extra extra = Program.this.extras.get(variable.name());
					if (extra == null) continue;
					String format = "", access = "";
					if (item.kind() == Kind.IMAGE) {
						format = Translator.this.own.formats.get(variable.name());
						for (var said : item.layout().entrySet()) if (said.getValue().isEmpty()) format = said.getKey();
						format = format == null ? "" : ", " + format;
						for (String word : item.words()) if (!word.equals("uniform") && !word.endsWith("p")) access += word + " ";
					}
					out.append("layout(set = 1, binding = ").append(extra.binding()).append(format).append(") ").append(access).append("uniform ").append(variable.type()).append(' ').append(this.word(variable.name())).append(";\n");
				}
			}

			private void item(StringBuilder out, Item item) throws PackException {
				switch (item.kind()) {
					case VALUE, SAMPLER, IMAGE -> {
					}
					case IN, OUT -> {
						if (item.names().contains("gl_FragDepth")) this.write(out, item.code(), item.head());
						for (Variable variable : item.variables())
							if (!ValueList.knows(variable.type())) out.append(variable.as(this.word(variable.name())).replaceFirst("^\\w+", this.word(variable.type()))).append(this.whole.getOrDefault(variable.name(), "")).append(";\n");
					}
					case BUFFER -> {
						StringBuilder layout = new StringBuilder("layout(set = 1, binding = ").append(Program.this.extras.get(buffer(item)).binding());
						item.layout().forEach((name, value) -> {
							if (!name.equals("binding")) layout.append(", ").append(name).append(value.isEmpty() ? "" : " = " + value);
						});
						out.append(layout).append(") ").append(String.join(" ", item.words())).append(' ');
						this.write(out, item.code().subList(item.head(), item.code().size()), 0);
					}
					default -> this.write(out, item.code(), item.head());
				}
			}
		}
	}
}
