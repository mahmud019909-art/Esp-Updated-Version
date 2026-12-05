package dev.fx.blockesp.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Persistent settings, stored as JSON in {@code config/fx-block-esp.json}.
 *
 * <p>Everything runs on the client thread, so no locking is needed. Changes are flagged dirty and written
 * to disk shortly afterwards (and when the GUI closes / the game stops).
 */
public final class EspConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("FX Block ESP");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** Virtual ids for the two vault variants (they share one block in the registry). */
	public static final String VAULT_NORMAL = "fx_block_esp:vault_normal";
	public static final String VAULT_OMINOUS = "fx_block_esp:vault_ominous";

	public static final int MIN_DISTANCE = 8;
	public static final int MAX_DISTANCE = 256;
	public static final float MIN_THICKNESS = 0.5f;
	public static final float MAX_THICKNESS = 8.0f;
	public static final int MIN_FILL_OPACITY = 5;
	public static final int MAX_FILL_OPACITY = 100;

	private static final List<String> DEFAULT_SELECTED = List.of(
			"minecraft:diamond_ore", "minecraft:deepslate_diamond_ore", "minecraft:ancient_debris");

	private static final Map<String, Integer> DEFAULT_COLORS = Map.ofEntries(
			Map.entry("minecraft:diamond_ore", 0x00E5FF),
			Map.entry("minecraft:deepslate_diamond_ore", 0x00B0FF),
			Map.entry("minecraft:ancient_debris", 0xFF7043),
			Map.entry("minecraft:nether_gold_ore", 0xFFC400),
			Map.entry("minecraft:gold_ore", 0xFFD600),
			Map.entry("minecraft:iron_ore", 0xD7A98C),
			Map.entry("minecraft:emerald_ore", 0x00E676),
			Map.entry("minecraft:redstone_ore", 0xFF1744),
			Map.entry("minecraft:lapis_ore", 0x2979FF),
			Map.entry("minecraft:coal_ore", 0xB0BEC5),
			Map.entry(VAULT_NORMAL, 0xFFFFFF),
			Map.entry(VAULT_OMINOUS, 0xB388FF),
			Map.entry("minecraft:chest", 0xFF9100),
			Map.entry("minecraft:ender_chest", 0xD500F9),
			Map.entry("minecraft:spawner", 0x1DE9B6));

	// ---- Saved settings (field names are the JSON keys) ----
	public boolean enabled = true;
	public boolean outline = true;
	public boolean fill = true;
	public int distance = 64;
	public float thickness = 2.5f;
	public int fillOpacity = 30;
	/** Hard cap on boxes drawn per frame (nearest first). Raise it in the JSON if you really need more. */
	public int maxBlocks = 1500;
	public Set<String> selected = new LinkedHashSet<>(DEFAULT_SELECTED);
	/** Block id -> "#RRGGBB". Blocks without an entry use a default / generated color. */
	public Map<String, String> colors = new LinkedHashMap<>();

	// ---- Runtime-only state ----
	private static EspConfig instance = new EspConfig();
	private static Path file;
	private transient boolean dirty;
	private transient long lastChangeMillis;
	/** Bumped when the set of selected blocks changes (forces a rescan). */
	private transient int selectionVersion;
	/** Bumped when anything that affects how boxes look changes (forces a render-list rebuild). */
	private transient int styleVersion;

	private EspConfig() {
	}

	public static EspConfig get() {
		return instance;
	}

	private static Path path() {
		if (file == null) {
			file = FabricLoader.getInstance().getConfigDir().resolve("fx-block-esp.json");
		}
		return file;
	}

	// ------------------------------------------------------------------ persistence

	public static void load() {
		Path p = path();
		if (Files.exists(p)) {
			try (Reader reader = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
				EspConfig loaded = GSON.fromJson(reader, EspConfig.class);
				if (loaded != null) {
					loaded.sanitize();
					instance = loaded;
					return;
				}
			} catch (Exception e) {
				LOGGER.warn("Could not read {} - using defaults", p, e);
			}
		}
		instance = new EspConfig();
		instance.saveNow();
	}

	private void sanitize() {
		if (selected == null) {
			selected = new LinkedHashSet<>(DEFAULT_SELECTED);
		}
		if (colors == null) {
			colors = new LinkedHashMap<>();
		}
		distance = Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, distance));
		thickness = Math.max(MIN_THICKNESS, Math.min(MAX_THICKNESS, thickness));
		fillOpacity = Math.max(MIN_FILL_OPACITY, Math.min(MAX_FILL_OPACITY, fillOpacity));
		maxBlocks = Math.max(50, Math.min(20000, maxBlocks));
	}

	public void saveNow() {
		Path p = path();
		Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
		try {
			Files.createDirectories(p.getParent());
			try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
			Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
			dirty = false;
		} catch (IOException e) {
			LOGGER.warn("Could not save {}", p, e);
		}
	}

	/** Called every client tick; writes the file about a second after the last change. */
	public void saveIfDue() {
		if (dirty && System.currentTimeMillis() - lastChangeMillis > 1000L) {
			saveNow();
		}
	}

	private void markDirty() {
		dirty = true;
		lastChangeMillis = System.currentTimeMillis();
	}

	// ------------------------------------------------------------------ versions

	public int selectionVersion() {
		return selectionVersion;
	}

	public int styleVersion() {
		return styleVersion;
	}

	/** Call after changing any simple setting (toggle, slider) so renderers pick it up and the file is saved. */
	public void touch() {
		styleVersion++;
		markDirty();
	}

	// ------------------------------------------------------------------ selection

	public boolean isSelected(String id) {
		return selected.contains(id);
	}

	public void setSelected(String id, boolean value) {
		boolean changed = value ? selected.add(id) : selected.remove(id);
		if (changed) {
			selectionVersion++;
			styleVersion++;
			markDirty();
		}
	}

	public void clearSelection() {
		if (!selected.isEmpty()) {
			selected.clear();
			selectionVersion++;
			styleVersion++;
			markDirty();
		}
	}

	// ------------------------------------------------------------------ colors

	/** @return 0xRRGGBB */
	public int getColor(String id) {
		String hex = colors.get(id);
		if (hex != null) {
			try {
				String h = hex.startsWith("#") ? hex.substring(1) : hex;
				return Integer.parseInt(h, 16) & 0xFFFFFF;
			} catch (NumberFormatException ignored) {
				// fall through to the default
			}
		}
		return defaultColor(id);
	}

	public void setColor(String id, int rgb) {
		colors.put(id, String.format("#%06X", rgb & 0xFFFFFF));
		styleVersion++;
		markDirty();
	}

	public static int defaultColor(String id) {
		Integer known = DEFAULT_COLORS.get(id);
		if (known != null) {
			return known;
		}
		// Stable, well separated color generated from the id.
		int h = id.hashCode();
		float hue = ((h >>> 3) & 0x3FF) / 1023.0f;
		return hsvToRgb(hue, 0.65f, 1.0f);
	}

	private static int hsvToRgb(float h, float s, float v) {
		float hh = (h - (float) Math.floor(h)) * 6.0f;
		int sector = (int) hh;
		float f = hh - sector;
		float p = v * (1 - s);
		float q = v * (1 - s * f);
		float t = v * (1 - s * (1 - f));
		float r;
		float g;
		float b;
		switch (sector) {
			case 0 -> { r = v; g = t; b = p; }
			case 1 -> { r = q; g = v; b = p; }
			case 2 -> { r = p; g = v; b = t; }
			case 3 -> { r = p; g = q; b = v; }
			case 4 -> { r = t; g = p; b = v; }
			default -> { r = v; g = p; b = q; }
		}
		return (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
	}

	// ------------------------------------------------------------------ reset

	public void resetToDefaults() {
		enabled = true;
		outline = true;
		fill = true;
		distance = 64;
		thickness = 2.5f;
		fillOpacity = 30;
		maxBlocks = 1500;
		selected.clear();
		selected.addAll(DEFAULT_SELECTED);
		colors.clear();
		selectionVersion++;
		styleVersion++;
		markDirty();
		saveNow();
	}
}
