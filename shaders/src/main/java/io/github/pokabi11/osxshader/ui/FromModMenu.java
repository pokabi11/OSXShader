// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import java.util.Map;

/** The settings button in Mod Menu's list of mods. Only loaded when Mod Menu is there. */
public final class FromModMenu implements ModMenuApi {
  private static final ConfigScreenFactory<SettingsScreen> OURS = before -> new SettingsScreen(before, SettingsScreen.Tab.PACKS);

  @Override
  public ConfigScreenFactory<?> getModConfigScreenFactory() {
    return OURS;
  }

  @Override
  public Map<String, ConfigScreenFactory<?>> getProvidedConfigScreenFactories() {
    return Map.of("osxshader", OURS);
  }
}
