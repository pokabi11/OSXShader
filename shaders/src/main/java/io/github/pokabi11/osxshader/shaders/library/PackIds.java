// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import io.github.pokabi11.osxshader.shaders.library.pack.Pack;
import io.github.pokabi11.osxshader.shaders.library.pack.PackException;
import io.github.pokabi11.osxshader.shaders.library.pack.PackProperties;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.ToIntFunction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * The numbers a pack gives blocks, items and entities ({@code block.10009=oak_leaves birch_leaves:persistent=false}), by
 * which its programs tell water from glass. -1: has none. Read once when the pack is loaded; the threads that build chunks
 * only look numbers up. Names the game doesn't have, and entries that make no sense, are passed over.
 */
public final class PackIds implements ToIntFunction<BlockState> {
  private static final String TRIM = "trim_";

  private final Reference2IntOpenHashMap<BlockState> blocks = numbers();
  private final Reference2IntOpenHashMap<Item> items = numbers();
  private final Reference2IntOpenHashMap<EntityType<?>> entities = numbers();
  /** Armour trims stand among the items as trim_gold, by their material. */
  private final Map<String, Integer> trims = new HashMap<>();

  private static <T> Reference2IntOpenHashMap<T> numbers() {
    Reference2IntOpenHashMap<T> map = new Reference2IntOpenHashMap<>();
    map.defaultReturnValue(-1);
    return map;
  }

  public static PackIds load(Pack pack, Map<String, String> options, Map<String, String> environment) throws PackException {
    Map<String, String> macros = pack.definitions(options, environment);
    PackIds ids = new PackIds();
    // how many properties the entry named that gave a state its number: the most exact entry counts, of equal ones the first
    Reference2IntOpenHashMap<BlockState> exactness = numbers();
    entries(pack, "block", macros, (id, entry) -> ids.block(id, entry, exactness));
    entries(pack, "item", macros, (id, entry) -> {
      if (entry.startsWith(TRIM)) ids.trims.putIfAbsent(entry.substring(TRIM.length()), id);
      else first(ids.items, find(BuiltInRegistries.ITEM, entry), id);
    });
    entries(pack, "entity", macros, (id, entry) -> first(ids.entities, find(BuiltInRegistries.ENTITY_TYPE, entry), id));
    ids.blocks.trim();
    return ids;
  }

  /** Every entry of KIND.properties with the number in front of it, in the order of its lines. */
  private static void entries(Pack pack, String kind, Map<String, String> macros, BiConsumer<Integer, String> each) throws PackException {
    String file = kind + ".properties";
    if (!pack.contains(file)) return;
    PackProperties.parse(pack.text(file), macros).values().forEach((key, value) -> {
      if (!key.matches(kind + "\\.\\d{1,9}")) return;
      int id = Integer.parseInt(key.substring(kind.length() + 1));
      for (String entry : value.strip().split("\\s+")) each.accept(id, entry);
    });
  }

  private static <T> T find(Registry<T> registry, String name) {
    Identifier id = Identifier.tryParse(name);
    return id == null ? null : registry.getOptional(id).orElse(null);
  }

  private static <T> void first(Reference2IntOpenHashMap<T> map, T thing, int id) {
    if (thing != null) map.putIfAbsent(thing, id);
  }

  /** NAME, MOD:NAME, and behind either any number of :PROPERTY=VALUE,VALUE. */
  private void block(int id, String entry, Reference2IntOpenHashMap<BlockState> exactness) {
    if (id > Short.MAX_VALUE) return; // (Iris keeps them in two bytes as well)
    String[] parts = entry.split(":");
    int named = parts.length > 1 && parts[1].indexOf('=') < 0 ? 2 : 1;
    Block block = find(BuiltInRegistries.BLOCK, named == 2 ? parts[0] + ":" + parts[1] : parts[0]);
    if (block == null) return;
    int exact = parts.length - named;
    for (BlockState state : block.getStateDefinition().getPossibleStates()) {
      if (exactness.getInt(state) >= exact || !fits(state, parts, named)) continue;
      exactness.put(state, exact);
      blocks.put(state, id);
    }
  }

  private static boolean fits(BlockState state, String[] parts, int from) {
    for (int i = from; i < parts.length; i++) {
      int equals = parts[i].indexOf('=');
      Property<?> property = equals < 0 ? null : state.getBlock().getStateDefinition().getProperty(parts[i].substring(0, equals));
      if (property == null || !List.of(parts[i].substring(equals + 1).split(",")).contains(value(state, property))) return false;
    }
    return true;
  }

  private static <T extends Comparable<T>> String value(BlockState state, Property<T> property) {
    return property.getName(state.getValue(property));
  }

  @Override
  public int applyAsInt(BlockState state) {
    return blocks.getInt(state);
  }

  public int item(ItemStack stack) {
    return stack.isEmpty() ? -1 : items.getInt(stack.getItem());
  }

  public int trim(String material) {
    return trims.getOrDefault(material, -1);
  }

  public int entity(EntityType<?> type) {
    return entities.getInt(type);
  }

  /** How many block states have a number. */
  public int blockStates() {
    return blocks.size();
  }

  /** How many block states have another number in the other list; chunks built with one fit the other when it is 0. */
  public int differences(PackIds other) {
    int count = 0;
    for (var one : blocks.reference2IntEntrySet()) if (other.blocks.getInt(one.getKey()) != one.getIntValue()) count++;
    for (BlockState state : other.blocks.keySet()) if (!blocks.containsKey(state)) count++;
    return count;
  }
}
