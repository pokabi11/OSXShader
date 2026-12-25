// Original code of this project.
import java.io.*; import java.net.*; import java.nio.file.*; import java.util.*; import java.util.jar.*;
import org.objectweb.asm.*; import org.objectweb.asm.tree.*;

/**
 * What MixinCheck doesn't look at: that each @Inject, @Redirect and @WrapOperation handler takes the arguments its target has. A
 * mismatch compiles, and crashes the game when the target class loads. Usage: MixinArgsCheck LIBS CLASSES_DIR...
 */
public class MixinArgsCheck {
	static final Map<String, ClassNode> CACHE = new HashMap<>(); static final List<JarFile> JARS = new ArrayList<>(); static int checked, errors;
	static ClassNode load(String n) throws IOException {
		if (CACHE.containsKey(n)) return CACHE.get(n);
		ClassNode c = null;
		for (JarFile j : JARS) { JarEntry e = j.getJarEntry(n + ".class"); if (e != null) { c = new ClassNode(); try (InputStream in = j.getInputStream(e)) { new ClassReader(in.readAllBytes()).accept(c, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG); } break; } }
		CACHE.put(n, c); return c;
	}
	static Object val(AnnotationNode a, String k) { if (a.values != null) for (int i = 0; i < a.values.size(); i += 2) if (a.values.get(i).equals(k)) return a.values.get(i + 1); return null; }
	static List<?> list(Object o) { return o == null ? List.of() : o instanceof List<?> l ? l : List.of(o); }
	static boolean sugar(MethodNode m, int p) { for (var arr : Arrays.asList(m.visibleParameterAnnotations, m.invisibleParameterAnnotations)) { if (arr == null) continue; int off = Type.getArgumentTypes(m.desc).length - arr.length, i = p - off; if (i >= 0 && arr[i] != null) for (AnnotationNode a : arr[i]) if (a.desc.contains("/sugar/") || a.desc.contains("Coerce")) return true; } return false; }
	static void err(String s) { errors++; System.out.println("ERROR " + s); }
	public static void main(String[] a) throws Exception {
		for (String p : a[0].split(":")) if (p.endsWith(".jar") && new File(p).exists()) JARS.add(new JarFile(p));
		for (int d = 1; d < a.length; d++) try (var w = Files.walk(Path.of(a[d]))) { for (Path p : (Iterable<Path>) w.filter(x -> x.toString().endsWith(".class"))::iterator) {
			ClassNode c = new ClassNode(); new ClassReader(Files.readAllBytes(p)).accept(c, ClassReader.SKIP_FRAMES);
			List<String> targets = new ArrayList<>();
			for (var l : Arrays.asList(c.invisibleAnnotations, c.visibleAnnotations)) if (l != null) for (AnnotationNode n : l) if (n.desc.endsWith("mixin/Mixin;")) { for (Object o : list(val(n, "value"))) targets.add(((Type) o).getInternalName()); for (Object o : list(val(n, "targets"))) targets.add(o.toString().replace('.', '/')); }
			for (String t : targets) { ClassNode tc = load(t); if (tc == null) continue; for (MethodNode m : c.methods) for (var l : Arrays.asList(m.visibleAnnotations, m.invisibleAnnotations)) if (l != null) for (AnnotationNode n : l) check(c, tc, m, n); }
		} }
		System.out.println("mixin args check: " + checked + " handlers checked, " + errors + " errors");
	}
	/** @WrapMethod: the method's own arguments, then the Operation. @ModifyReturnValue: its return value first. */
	static void whole(ClassNode tc, MethodNode m, AnnotationNode n, Type[] h, String who, boolean wrapMethod) {
		for (Object o : list(val(n, "method"))) { String s = o.toString(); if (s.startsWith("/")) continue; if (s.startsWith("L") && s.contains(";") && s.indexOf(';') < (s.contains("(") ? s.indexOf('(') : s.length())) s = s.substring(s.indexOf(';') + 1);
			String name = s.contains("(") ? s.substring(0, s.indexOf('(')) : s.replaceAll("[*+]$", ""), desc = s.contains("(") ? s.substring(s.indexOf('(')) : null; boolean any = false, ok = false; String want = "";
			for (MethodNode t : tc.methods) if (t.name.equals(name) && (desc == null || t.desc.equals(desc)) && (t.access & Opcodes.ACC_BRIDGE) == 0) { any = true; want = t.desc; Type[] args = Type.getArgumentTypes(t.desc); Type ret = Type.getReturnType(t.desc);
				if (wrapMethod) { boolean fits = h.length > args.length && h[args.length].getClassName().endsWith(".Operation") && Type.getReturnType(m.desc).equals(ret); for (int i = 0; fits && i < args.length; i++) if (!h[i].equals(args[i]) && !sugar(m, i)) fits = false; ok |= fits; }
				else ok |= h.length > 0 && (h[0].equals(ret) || sugar(m, 0)) && Type.getReturnType(m.desc).equals(ret); }
			if (any) { checked++; if (!ok) err(who + ": " + m.desc + " doesn't fit " + name + want); } }
	}
	/** @ModifyExpressionValue on a call: its result first. @ModifyArg: one of the call's arguments (the one at index, if given). */
	static void value(MethodNode m, AnnotationNode n, Type[] h, String who, boolean expression) {
		for (Object at : list(val(n, "at"))) { AnnotationNode an = (AnnotationNode) at; if (!"INVOKE".equals(val(an, "value")) || val(an, "target") == null) continue; String t = val(an, "target").toString(); if (!t.startsWith("L") || !t.contains("(")) continue; checked++;
			String desc = t.substring(t.indexOf('(')); Type[] args = Type.getArgumentTypes(desc); boolean ok; Type first = h.length == 0 ? Type.VOID_TYPE : h[0];
			if (expression) ok = first.equals(Type.getReturnType(desc)); else { Object ix = val(n, "index"); ok = first.equals(Type.getReturnType(m.desc)) && (ix instanceof Integer i && i >= 0 ? i < args.length && (args[i].equals(first) || Arrays.equals(h, args)) : List.of(args).contains(first)); }
			if (!ok) err(who + ": " + m.desc + " doesn't fit " + t); }
	}
	static void check(ClassNode c, ClassNode tc, MethodNode m, AnnotationNode n) throws IOException {
		boolean inject = n.desc.endsWith("injection/Inject;"), redirect = n.desc.endsWith("injection/Redirect;"), wrap = n.desc.endsWith("/WrapOperation;");
		String who = c.name.substring(c.name.lastIndexOf("mixin/") + 6) + "." + m.name; Type[] h = Type.getArgumentTypes(m.desc);
		boolean wrapMethod = n.desc.endsWith("/WrapMethod;"), returnValue = n.desc.endsWith("/ModifyReturnValue;"), condition = n.desc.contains("/WrapWithCondition;"), expression = n.desc.endsWith("/ModifyExpressionValue;"), arg = n.desc.endsWith("injection/ModifyArg;");
		if (wrapMethod || returnValue) { whole(tc, m, n, h, who, wrapMethod); return; }
		if (expression || arg) { value(m, n, h, who, expression); return; }
		if (!inject && !redirect && !wrap && !condition) return;
		if (inject) {
			List<Type> before = new ArrayList<>(); int i = 0; for (; i < h.length && !h[i].getClassName().contains("CallbackInfo"); i++) before.add(h[i]);
			boolean returnable = i < h.length && h[i].getClassName().endsWith("Returnable");
			for (Object o : list(val(n, "method"))) { String s = o.toString(); if (s.startsWith("/")) continue; if (s.startsWith("L") && s.contains(";")) s = s.substring(s.indexOf(';') + 1); String name = s.contains("(") ? s.substring(0, s.indexOf('(')) : s.replaceAll("[*+]$", ""), desc = s.contains("(") ? s.substring(s.indexOf('(')) : null;
				List<MethodNode> hits = new ArrayList<>(); for (MethodNode t : tc.methods) if (t.name.equals(name) && (desc == null || t.desc.equals(desc)) && (t.access & Opcodes.ACC_BRIDGE) == 0) hits.add(t);
				if (hits.isEmpty()) continue; checked++; boolean ok = false; String want = "";
				for (MethodNode t : hits) { List<Type> args = List.of(Type.getArgumentTypes(t.desc)); boolean isVoid = Type.getReturnType(t.desc) == Type.VOID_TYPE; want = t.desc; if ((before.isEmpty() || before.equals(args)) && returnable == !isVoid) { ok = true; if ((t.access & Opcodes.ACC_STATIC) != 0 != ((m.access & Opcodes.ACC_STATIC) != 0) && (t.access & Opcodes.ACC_STATIC) != 0) { ok = false; want += " (static)"; } } }
				if (!ok) err(who + ": @Inject takes " + before + (returnable ? " + returnable" : "") + " but " + name + " is " + want); }
			return;
		}
		for (Object at : list(val(n, "at"))) { AnnotationNode an = (AnnotationNode) at; if (!"INVOKE".equals(val(an, "value")) || val(an, "target") == null) continue; String t = val(an, "target").toString(); if (!t.startsWith("L") || !t.contains("(")) continue;
			String owner = t.substring(1, t.indexOf(';')), name = t.substring(t.indexOf(';') + 1, t.indexOf('(')), desc = t.substring(t.indexOf('(')); if (name.equals("<init>")) continue; checked++;
			List<Type> need = new ArrayList<>(); boolean isStatic = false; ClassNode oc = load(owner); for (MethodNode x : oc == null ? List.<MethodNode>of() : oc.methods) if (x.name.equals(name) && x.desc.equals(desc)) isStatic = (x.access & Opcodes.ACC_STATIC) != 0;
			need.addAll(List.of(Type.getArgumentTypes(desc))); if (h.length < need.size()) { err(who + ": takes fewer arguments than " + name + desc); continue; }
			int off = isStatic ? 0 : 1; boolean ok = h.length >= need.size() + off; for (int i = 0; ok && i < need.size(); i++) if (!h[i + off].equals(need.get(i)) && !sugar(m, i + off)) ok = false;
			if (ok && !condition && !Type.getReturnType(m.desc).equals(Type.getReturnType(desc)) && Type.getReturnType(desc).getSort() < Type.ARRAY) ok = false;
			if (!ok) err(who + ": handler " + m.desc + " doesn't fit " + name + desc); }
	}
}
