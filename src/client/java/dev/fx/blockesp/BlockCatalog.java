package dev.fx.blockesp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import dev.fx.blockesp.config.EspConfig;

/**
 * The list of blocks shown in the GUI: the "common" blocks first (in a fixed order), then every other block
 * from the block registry sorted by display name. The two vault variants are virtual entries because both are
 * the same registry block ({@code minecraft:vault}) distinguished by a block state property.
 */
public final class BlockCatalog {
	public record Entry(String id, String name, String searchKey, boolean common) {
	}

	private static final String[] COMMON_IDS = {
			"minecraft:diamond_ore",
			"minecraft:deepslate_diamond_ore",
			"minecraft:ancient_debris",
			"minecraft:nether_gold_ore",
			"minecraft:gold_ore",
			"minecraft:iron_ore",
			"minecraft:emerald_ore",
			"minecraft:redstone_ore",
			"minecraft:lapis_ore",
			"minecraft:coal_ore",
			EspConfig.VAULT_NORMAL,
			EspConfig.VAULT_OMINOUS,
			"minecraft:chest",
			"minecraft:ender_chest",
			"minecraft:spawner"
	};

	private static List<Entry> entries;
	private static Map<String, Block> blocksById;

	private BlockCatalog() {
	}

	public static List<Entry> all() {
		ensureBuilt();
		return entries;
	}

	/** @return the registry block for an id, or null for virtual / unknown ids. */
	public static Block blockById(String id) {
		ensureBuilt();
		return blocksById.get(id);
	}

	public static String displayName(String id) {
		ensureBuilt();
		for (Entry e : entries) {
			if (e.id().equals(id)) {
				return e.name();
			}
		}
		return id;
	}

	private static void ensureBuilt() {
		if (entries != null) {
			return;
		}
		Map<String, Block> byId = new HashMap<>();
		List<Entry> rest = new ArrayList<>();
		for (Block block : BuiltInRegistries.BLOCK) {
			if (block.defaultBlockState().isAir()) {
				continue;
			}
			String id = BuiltInRegistries.BLOCK.getKey(block).toString();
			byId.put(id, block);
			if (block == Blocks.VAULT) {
				continue; // represented by the two virtual vault entries
			}
			rest.add(makeEntry(id, displayNameOf(block, id), false));
		}
		rest.sort(Comparator.comparing(Entry::searchKey));

		List<Entry> common = new ArrayList<>();
		List<Entry> remaining = new ArrayList<>(rest);
		for (String id : COMMON_IDS) {
			if (id.equals(EspConfig.VAULT_NORMAL)) {
				common.add(makeEntry(id, "Normal Vault", true));
			} else if (id.equals(EspConfig.VAULT_OMINOUS)) {
				common.add(makeEntry(id, "Ominous Vault", true));
			} else {
				Block block = byId.get(id);
				if (block != null) {
					common.add(makeEntry(id, displayNameOf(block, id), true));
					remaining.removeIf(e -> e.id().equals(id));
				}
			}
		}

		List<Entry> result = new ArrayList<>(common.size() + remaining.size());
		result.addAll(common);
		result.addAll(remaining);
		blocksById = byId;
		entries = List.copyOf(result);
	}

	private static String displayNameOf(Block block, String id) {
		String name = block.getName().getString();
		if (name == null || name.isEmpty() || name.startsWith("block.")) {
			String path = id.substring(id.indexOf(':') + 1).replace('_', ' ');
			return Character.toUpperCase(path.charAt(0)) + path.substring(1);
		}
		return name;
	}

	private static Entry makeEntry(String id, String name, boolean common) {
		return new Entry(id, name, (name + " " + id).toLowerCase(Locale.ROOT), common);
	}
}
