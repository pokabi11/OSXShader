// Original code of this project.
package io.github.pokabi11.osxshader.start;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Asked by the mod loader about each of our hooks before it goes in. It is also the first of our classes to run, so the switches in the
 * config folder are set from here.
 *
 * <p>The hooks in a package named "speed" only do faster what the game does anyway. Where another mod has changed the same class, they
 * stay out: that mod counts on the game's own code there.
 */
public final class Hooks implements IMixinConfigPlugin {
  private static final Set<String> CHANGED_BY_OTHERS = new HashSet<>();

  static {
    Saved.read(Saved.file(Saved.SWITCHES)).forEach((name, value) -> {
      if (name.startsWith("osxshader.") && System.getProperty(name) == null) System.setProperty(name, value);
    });
    // (our native code is for Apple's own chips; anywhere else the game draws with its own renderers)
    if (!System.getProperty("os.name").startsWith("Mac") || !System.getProperty("os.arch").equals("aarch64"))
      System.setProperty("osxshader.metal", "false");
    for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
      String id = mod.getMetadata().getId();
      if (!id.startsWith("osxshader") && !id.startsWith("fabric")) HookList.of(mod).forEach(hook -> CHANGED_BY_OTHERS.addAll(hook.targets()));
    }
  }

  /** Whether the game draws with our renderer (when it was not told otherwise). */
  public static boolean metal() {
    return !"false".equals(System.getProperty("osxshader.metal"));
  }

  @Override
  public boolean shouldApplyMixin(String target, String hook) {
    if (hook.contains(".fabric.")) return FabricLoader.getInstance().isModLoaded("fabric-renderer-indigo");
    if (!hook.contains(".speed.") || !CHANGED_BY_OTHERS.contains(target)) return true;
    System.out.println("[osxshader] " + hook.substring(hook.lastIndexOf('.') + 1) + " stays out: another mod changes " + target);
    return false;
  }

  @Override public void onLoad(String hooks) {}
  @Override public String getRefMapperConfig() { return null; }
  @Override public void acceptTargets(Set<String> ours, Set<String> others) {}
  @Override public List<String> getMixins() { return null; }
  @Override public void preApply(String target, ClassNode code, String hook, IMixinInfo info) {}
  @Override public void postApply(String target, ClassNode code, String hook, IMixinInfo info) {}
}
