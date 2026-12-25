// Original code of this project.
package io.github.pokabi11.osxshader.start;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

/**
 * The hooks a mod puts into the game, read from its files: which class each one changes.
 *
 * <p>As a start-up step it is a check for development, -Dosxshader.checkHooks=true: every class we change is loaded once, what fails is
 * named, and the game closes. A broken hook shows otherwise only when the game first needs its class, one crash at a time.
 */
public final class HookList implements ClientModInitializer {
  record Hook(String name, Set<String> targets) {}

  static List<Hook> of(ModContainer mod) {
    List<Hook> hooks = new ArrayList<>();
    try {
      for (JsonElement entry : list(json(mod, "fabric.mod.json"), "mixins")) {
        JsonObject config = json(mod, entry.isJsonObject() ? entry.getAsJsonObject().get("config").getAsString() : entry.getAsString());
        for (String side : List.of("mixins", "client"))
          for (JsonElement name : list(config, side)) {
            String full = config.get("package").getAsString() + "." + name.getAsString();
            Path file = mod.findPath(full.replace('.', '/') + ".class").orElse(null);
            if (file != null) hooks.add(new Hook(full, targets(Files.readAllBytes(file))));
          }
      }
    } catch (IOException | RuntimeException e) {
      System.out.println("[osxshader] The hooks of " + mod.getMetadata().getId() + " could not be read: " + e);
    }
    return hooks;
  }

  private static JsonObject json(ModContainer mod, String name) throws IOException {
    Path file = mod.findPath(name).orElse(null);
    return file == null ? new JsonObject() : JsonParser.parseString(Files.readString(file)).getAsJsonObject();
  }

  private static JsonArray list(JsonObject from, String name) {
    return from.has(name) ? from.getAsJsonArray(name) : new JsonArray();
  }

  private static Set<String> targets(byte[] code) {
    ClassNode hook = new ClassNode();
    new ClassReader(code).accept(hook, ClassReader.SKIP_CODE);
    Set<String> targets = new TreeSet<>();
    if (hook.invisibleAnnotations == null) return targets;
    for (AnnotationNode mark : hook.invisibleAnnotations) {
      if (!mark.desc.endsWith("/mixin/Mixin;")) continue;
      // (names and values take turns; classes come as types, those not visible to the compiler as text)
      for (Object value : mark.values)
        if (value instanceof List<?> several)
          for (Object one : several) targets.add((one instanceof Type type ? type.getClassName() : one.toString()).replace('/', '.'));
    }
    return targets;
  }

  @Override
  public void onInitializeClient() {
    if (!Boolean.getBoolean("osxshader.checkHooks")) return;
    Set<String> changed = new TreeSet<>();
    for (ModContainer mod : FabricLoader.getInstance().getAllMods())
      if (mod.getMetadata().getId().startsWith("osxshader")) of(mod).forEach(hook -> changed.addAll(hook.targets()));
    int broken = 0;
    for (String name : changed)
      try {
        Class.forName(name, false, HookList.class.getClassLoader());
      } catch (Throwable e) {
        broken++;
        Throwable reason = e;
        while (reason.getCause() != null) reason = reason.getCause();
        System.out.println("[hooks] BROKEN " + name + ": " + reason);
      }
    System.out.println("[hooks] " + changed.size() + " changed classes loaded, " + broken + " broken");
    System.out.flush();
    Runtime.getRuntime().halt(Math.min(broken, 1));
  }
}
