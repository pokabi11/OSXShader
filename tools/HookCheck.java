// Original code of this project.
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Whether each of our hooks finds its place in the game's code. Otherwise that only shows when the game starts, or later, when it
 * needs the class for the first time. HookCheck LIBRARIES FOLDER...: the game and all it needs, then our compiled classes. What the
 * hooks are given there is MixinArgsCheck's business.
 */
public class HookCheck {
	/** "Lnet/minecraft/Thing;name(I)V" or "Lnet/minecraft/Thing;name:I"; only the name has to be there. */
	private static final Pattern MEMBER = Pattern.compile("(?:L([^;(]+);)?([^(:]+?)([*+]?)(?::(.+)|(\\(.*))?");
	private static final Pattern GIVEN_NAME = Pattern.compile("(?:\\w+\\$)?(?:get|set|is|invoke|call)([A-Z].*)");

	private static final Map<String, ClassNode> KNOWN = new HashMap<>();
	private static ClassLoader libraries;
	private static int found, absent, wrong;

	public static void main(String[] args) throws IOException {
		List<URL> jars = new ArrayList<>();
		for (String jar : args[0].split(":")) jars.add(Path.of(jar).toUri().toURL());
		libraries = new URLClassLoader(jars.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
		for (int i = 1; i < args.length; i++) {
			List<Path> files;
			try (Stream<Path> all = Files.walk(Path.of(args[i]))) {
				files = all.filter(file -> file.toString().endsWith(".class")).sorted().toList();
			}
			for (Path file : files) hooks(parsed(Files.readAllBytes(file)));
		}
		System.out.printf("hook check: %d places found, %d aren't here to be looked at, %d errors%n", found, absent, wrong);
		if (wrong > 0) System.exit(1);
	}

	private static ClassNode parsed(byte[] code) {
		ClassNode node = new ClassNode();
		new ClassReader(code).accept(node, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
		return node;
	}

	/** null if there is none. */
	private static ClassNode theirs(String name) {
		return KNOWN.computeIfAbsent(name, n -> {
			try (InputStream in = libraries.getResourceAsStream(n + ".class")) {
				return in == null ? null : parsed(in.readAllBytes());
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		});
	}

	/** What is written in an annotation; empty if it isn't there. */
	private static List<?> said(AnnotationNode annotation, String word) {
		if (annotation.values == null) return List.of();
		int at = annotation.values.indexOf(word);
		if (at < 0) return List.of();
		return annotation.values.get(at + 1) instanceof List<?> several ? several : List.of(annotation.values.get(at + 1));
	}

	private static Map<String, AnnotationNode> annotations(List<AnnotationNode> seen, List<AnnotationNode> hidden) {
		Map<String, AnnotationNode> all = new HashMap<>();
		for (List<AnnotationNode> some : java.util.Arrays.asList(seen, hidden))
			if (some != null) for (AnnotationNode one : some) all.put(one.desc.substring(one.desc.lastIndexOf('/') + 1, one.desc.length() - 1), one);
		return all;
	}

	private static void hooks(ClassNode ours) {
		AnnotationNode mixin = annotations(ours.visibleAnnotations, ours.invisibleAnnotations).get("Mixin");
		if (mixin == null) return;
		List<String> names = new ArrayList<>();
		for (Object type : said(mixin, "value")) names.add(((Type) type).getInternalName());
		for (Object name : said(mixin, "targets")) names.add(name.toString().replace('.', '/'));
		for (String name : names) {
			ClassNode theirs = theirs(name);
			if (theirs == null) {
				// (of another mod, which may not be installed; the game's own have to be there)
				if (name.startsWith("net/minecraft/") || name.startsWith("com/mojang/")) tell(ours, name, false, "there is no such class");
				else absent++;
				continue;
			}
			for (var field : ours.fields)
				if (annotations(field.visibleAnnotations, field.invisibleAnnotations).containsKey("Shadow")) tell(ours, field.name, hasField(theirs, field.name, field.desc), "it has no such field: " + field.desc);
			for (MethodNode method : ours.methods) annotations(method.visibleAnnotations, method.invisibleAnnotations).forEach((kind, how) -> hook(ours, theirs, method, kind, how));
		}
	}

	private static void tell(ClassNode ours, String member, boolean fits, String otherwise) {
		if (fits) {
			found++;
			return;
		}
		wrong++;
		System.out.println("ERROR " + ours.name + " " + member + ": " + otherwise);
	}

	private static void hook(ClassNode ours, ClassNode theirs, MethodNode method, String kind, AnnotationNode how) {
		switch (kind) {
			case "Shadow", "Overwrite" -> tell(ours, method.name, hasMethod(theirs, method.name.replaceFirst("^shadow\\$", ""), method.desc), "it has no such method: " + method.desc);
			case "Accessor" -> {
				Type returned = Type.getReturnType(method.desc);
				String type = returned == Type.VOID_TYPE ? Type.getArgumentTypes(method.desc)[0].getDescriptor() : returned.getDescriptor(), name = meant(method, how);
				tell(ours, method.name, hasField(theirs, name, type), "it has no field " + name + ": " + type);
			}
			case "Invoker" -> {
				String name = meant(method, how), desc = name.equals("<init>") ? method.desc.replaceFirst("\\).*", ")V") : method.desc;
				tell(ours, method.name, hasMethod(theirs, name, desc), "it has no method " + name + desc);
			}
			default -> {
				for (Object where : said(how, "method")) {
					// (a method that Fabric API adds while the game starts)
					if (where.toString().contains("net/fabricmc/")) absent++;
					else inside(ours, theirs, method, where.toString(), how);
				}
			}
		}
	}

	/** Written down, or else what follows get, set and so on in its own name. */
	private static String meant(MethodNode method, AnnotationNode how) {
		if (!said(how, "value").isEmpty()) return said(how, "value").getFirst().toString();
		Matcher given = GIVEN_NAME.matcher(method.name);
		if (!given.matches()) return method.name;
		String name = given.group(1);
		return name.equals(name.toUpperCase(java.util.Locale.ROOT)) ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
	}

	private static void inside(ClassNode ours, ClassNode theirs, MethodNode method, String where, AnnotationNode how) {
		Matcher wanted = MEMBER.matcher(where);
		if (!wanted.matches()) throw new IllegalArgumentException(ours.name + " " + method.name + ": " + where);
		List<MethodNode> places = theirs.methods.stream().filter(one -> wanted.group(3).equals("*") ? one.name.startsWith(wanted.group(2)) : one.name.equals(wanted.group(2)))
			.filter(one -> wanted.group(5) == null || one.desc.equals(wanted.group(5))).toList();
		tell(ours, method.name, !places.isEmpty(), theirs.name + " has no method " + where);
		if (places.isEmpty()) return;
		for (Object one : said(how, "at")) {
			AnnotationNode at = (AnnotationNode) one;
			if (said(at, "target").isEmpty()) continue;
			String point = said(at, "value").getFirst().toString(), target = said(at, "target").getFirst().toString();
			Predicate<Object> there = there(point, target);
			if (there == null) continue;
			boolean any = places.stream().anyMatch(place -> Stream.of(place.instructions.toArray()).anyMatch(there));
			tell(ours, method.name, any, where + " doesn't do this: " + point + " " + target);
		}
	}

	/** null for points that aren't about one thing in the code. */
	private static Predicate<Object> there(String point, String target) {
		if (point.equals("NEW")) {
			String type = target.replaceFirst("^\\(.*\\)", "").replaceFirst("^L(.*);$", "$1").replace('.', '/');
			return step -> step instanceof TypeInsnNode made && made.getOpcode() == Opcodes.NEW && made.desc.equals(type);
		}
		Matcher member = MEMBER.matcher(target);
		if (!member.matches()) throw new IllegalArgumentException(target);
		String owner = member.group(1), name = member.group(2), type = member.group(4) != null ? member.group(4) : member.group(5);
		if (point.startsWith("INVOKE"))
			return step -> step instanceof MethodInsnNode call && call.name.equals(name) && (owner == null || call.owner.equals(owner)) && (type == null || call.desc.equals(type));
		if (point.equals("FIELD"))
			return step -> step instanceof FieldInsnNode use && use.name.equals(name) && (owner == null || use.owner.equals(owner)) && (type == null || use.desc.equals(type));
		return null;
	}

	private static boolean hasField(ClassNode theirs, String name, String desc) {
		return family(theirs).stream().anyMatch(one -> one.fields.stream().anyMatch(field -> field.name.equals(name) && field.desc.equals(desc)));
	}

	private static boolean hasMethod(ClassNode theirs, String name, String desc) {
		return family(theirs).stream().anyMatch(one -> one.methods.stream().anyMatch(method -> method.name.equals(name) && method.desc.equals(desc)));
	}

	/** The class and all it inherits from. */
	private static List<ClassNode> family(ClassNode of) {
		List<ClassNode> all = new ArrayList<>(List.of(of));
		for (int i = 0; i < all.size(); i++) {
			ClassNode one = all.get(i);
			for (String parent : Stream.concat(Stream.ofNullable(one.superName), one.interfaces.stream()).toList()) {
				ClassNode node = theirs(parent);
				if (node != null && !all.contains(node)) all.add(node);
			}
		}
		return all;
	}
}
