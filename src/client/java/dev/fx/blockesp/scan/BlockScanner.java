package dev.fx.blockesp.scan;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

import dev.fx.blockesp.BlockCatalog;
import dev.fx.blockesp.config.EspConfig;

/**
 * Finds the selected blocks in loaded chunks without hurting frame rate.
 *
 * <ul>
 *   <li>Chunks are tracked through Fabric's client chunk load/unload events, so nothing outside the loaded area
 *       is ever stored and unloaded chunks are dropped immediately.</li>
 *   <li>Scanning is time-sliced: at most about 1.5 ms of work per client tick, nearest chunks first.</li>
 *   <li>Whole chunk sections are skipped when their palette cannot contain a selected block
 *       ({@link LevelChunkSection#maybeHas}) or when they only hold air.</li>
 *   <li>Chunks are re-scanned every few seconds so placed blocks show up; hits are re-validated against the
 *       world a few times per second so broken blocks disappear quickly.</li>
 *   <li>The render list is rebuilt a few times per second, distance-filtered and capped; per frame the
 *       renderer only walks that prepared list.</li>
 *   <li>Nothing runs while the ESP is off or no block is selected.</li>
 * </ul>
 */
public final class BlockScanner {
	/** A matched block position inside a chunk. */
	private record Hit(int x, int y, int z, String id) {
	}

	/** One prepared box for the renderer. */
	public record RenderEntry(AABB box, double cx, double cy, double cz, GizmoStyle style) {
	}

	private static final class ChunkData {
		final ChunkPos pos;
		final LevelChunk chunk;
		final int centerX;
		final int centerZ;
		List<Hit> hits = List.of();
		long lastScanTick = Long.MIN_VALUE / 2;
		boolean queued;
		boolean removed;
		// state of a scan in progress
		List<Hit> building;
		int nextSection;

		ChunkData(ChunkPos pos, LevelChunk chunk) {
			this.pos = pos;
			this.chunk = chunk;
			this.centerX = pos.getMinBlockX() + 8;
			this.centerZ = pos.getMinBlockZ() + 8;
		}
	}

	/** Snapshot of the selected blocks. */
	private static final class Matcher {
		final Map<Block, String> blockIds = new HashMap<>();
		boolean vaultNormal;
		boolean vaultOminous;

		boolean isEmpty() {
			return blockIds.isEmpty() && !vaultNormal && !vaultOminous;
		}

		/** @return the selection id this state belongs to, or null. */
		String match(BlockState state) {
			Block block = state.getBlock();
			if (block == Blocks.VAULT) {
				if (!vaultNormal && !vaultOminous) {
					return null;
				}
				boolean ominous = state.hasProperty(BlockStateProperties.OMINOUS)
						&& state.getValue(BlockStateProperties.OMINOUS);
				if (ominous) {
					return vaultOminous ? EspConfig.VAULT_OMINOUS : null;
				}
				return vaultNormal ? EspConfig.VAULT_NORMAL : null;
			}
			return blockIds.get(block);
		}

		boolean matches(BlockState state) {
			return match(state) != null;
		}
	}

	private static final int RESCAN_INTERVAL_TICKS = 100;
	private static final int RENDER_REBUILD_TICKS = 5;
	private static final long TICK_BUDGET_NANOS = 1_500_000L;
	private static final int MAX_HITS_PER_CHUNK = 4096;
	private static final int RANGE_MARGIN = 4;

	private final Map<ChunkPos, ChunkData> chunks = new HashMap<>();
	private final ArrayDeque<ChunkData> queue = new ArrayDeque<>();
	private Matcher matcher = new Matcher();
	private ClientLevel level;
	private long tick;
	private int appliedSelectionVersion = -1;
	private int appliedStyleVersion = -1;
	private boolean renderDirty = true;
	private volatile List<RenderEntry> renderList = List.of();

	// ------------------------------------------------------------------ chunk events

	public void onChunkLoad(ClientLevel lvl, LevelChunk chunk) {
		adoptLevel(lvl);
		ChunkData old = chunks.remove(chunk.getPos());
		if (old != null) {
			old.removed = true;
		}
		chunks.put(chunk.getPos(), new ChunkData(chunk.getPos(), chunk));
		renderDirty = true;
	}

	public void onChunkUnload(ClientLevel lvl, LevelChunk chunk) {
		ChunkData data = chunks.remove(chunk.getPos());
		if (data != null) {
			data.removed = true;
			renderDirty = true;
		}
	}

	// ------------------------------------------------------------------ tick

	public void tick(Minecraft mc) {
		ClientLevel lvl = mc.level;
		adoptLevel(lvl);
		if (lvl == null || mc.player == null) {
			return;
		}

		EspConfig cfg = EspConfig.get();
		if (!cfg.enabled) {
			if (!renderList.isEmpty()) {
				renderList = List.of();
			}
			return;
		}

		tick++;

		if (cfg.selectionVersion() != appliedSelectionVersion) {
			applySelection(cfg);
		}
		if (matcher.isEmpty()) {
			if (!renderList.isEmpty()) {
				renderList = List.of();
			}
			return;
		}

		if (tick % 10 == 0) {
			enqueueStaleChunks(mc, cfg);
		}
		runQueue();

		if (renderDirty || cfg.styleVersion() != appliedStyleVersion || tick % RENDER_REBUILD_TICKS == 0) {
			rebuildRenderList(mc, cfg);
			appliedStyleVersion = cfg.styleVersion();
			renderDirty = false;
		}
	}

	/** The prepared boxes; safe to read from the render thread. */
	public List<RenderEntry> renderList() {
		return renderList;
	}

	/** Forgets everything when the player changes dimension / joins another world. */
	private void adoptLevel(ClientLevel lvl) {
		if (lvl != level) {
			clearAll();
			level = lvl;
			appliedSelectionVersion = -1;
		}
	}

	private void clearAll() {
		chunks.clear();
		queue.clear();
		renderList = List.of();
		renderDirty = true;
	}

	// ------------------------------------------------------------------ selection

	private void applySelection(EspConfig cfg) {
		Matcher m = new Matcher();
		for (String id : cfg.selected) {
			if (EspConfig.VAULT_NORMAL.equals(id)) {
				m.vaultNormal = true;
			} else if (EspConfig.VAULT_OMINOUS.equals(id)) {
				m.vaultOminous = true;
			} else {
				Block block = BlockCatalog.blockById(id);
				if (block != null) {
					m.blockIds.put(block, id);
				}
			}
		}
		matcher = m;
		appliedSelectionVersion = cfg.selectionVersion();

		// Everything found so far was found with the old selection: forget it and rescan.
		queue.clear();
		for (ChunkData cd : chunks.values()) {
			cd.hits = List.of();
			cd.building = null;
			cd.nextSection = 0;
			cd.queued = false;
			cd.lastScanTick = Long.MIN_VALUE / 2;
		}
		renderDirty = true;
	}

	// ------------------------------------------------------------------ scanning

	private void enqueueStaleChunks(Minecraft mc, EspConfig cfg) {
		double px = mc.player.getX();
		double pz = mc.player.getZ();
		double range = cfg.distance + RANGE_MARGIN + 16;
		double range2 = range * range;

		List<ChunkData> due = null;
		for (ChunkData cd : chunks.values()) {
			if (cd.queued || tick - cd.lastScanTick < RESCAN_INTERVAL_TICKS) {
				continue;
			}
			double dx = cd.centerX - px;
			double dz = cd.centerZ - pz;
			if (dx * dx + dz * dz > range2) {
				continue;
			}
			if (due == null) {
				due = new ArrayList<>();
			}
			due.add(cd);
		}
		if (due == null) {
			return;
		}
		due.sort(Comparator.comparingDouble(cd -> {
			double dx = cd.centerX - px;
			double dz = cd.centerZ - pz;
			return dx * dx + dz * dz;
		}));
		for (ChunkData cd : due) {
			cd.queued = true;
			queue.addLast(cd);
		}
	}

	private void runQueue() {
		long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
		while (!queue.isEmpty()) {
			ChunkData cd = queue.peekFirst();
			if (cd.removed) {
				queue.pollFirst();
				continue;
			}
			if (!scanSome(cd, deadline)) {
				return; // out of time, continue next tick
			}
			queue.pollFirst();
			cd.queued = false;
			if (System.nanoTime() >= deadline) {
				return;
			}
		}
	}

	/** @return true when the chunk is completely scanned, false when the time budget ran out. */
	private boolean scanSome(ChunkData cd, long deadline) {
		LevelChunkSection[] sections = cd.chunk.getSections();
		if (cd.building == null) {
			cd.building = new ArrayList<>();
			cd.nextSection = 0;
		}
		int minY = level.getMinY();
		Matcher m = matcher;

		while (cd.nextSection < sections.length) {
			LevelChunkSection section = sections[cd.nextSection];
			int baseY = minY + cd.nextSection * 16;
			cd.nextSection++;
			if (section != null && !section.hasOnlyAir() && section.maybeHas(m::matches)) {
				scanSection(cd, section, baseY, m);
			}
			if (cd.nextSection < sections.length && System.nanoTime() >= deadline) {
				return false;
			}
		}

		cd.hits = cd.building;
		cd.building = null;
		cd.lastScanTick = tick;
		renderDirty = true;
		return true;
	}

	private void scanSection(ChunkData cd, LevelChunkSection section, int baseY, Matcher m) {
		int baseX = cd.pos.getMinBlockX();
		int baseZ = cd.pos.getMinBlockZ();
		List<Hit> out = cd.building;
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					String id = m.match(section.getBlockState(x, y, z));
					if (id != null) {
						if (out.size() >= MAX_HITS_PER_CHUNK) {
							return;
						}
						out.add(new Hit(baseX + x, baseY + y, baseZ + z, id));
					}
				}
			}
		}
	}

	// ------------------------------------------------------------------ render list

	private void rebuildRenderList(Minecraft mc, EspConfig cfg) {
		if (!cfg.outline && !cfg.fill) {
			renderList = List.of();
			return;
		}

		double px = mc.player.getX();
		double py = mc.player.getY();
		double pz = mc.player.getZ();
		double range = cfg.distance + RANGE_MARGIN;
		double range2 = range * range;
		double chunkRange = range + 16;
		double chunkRange2 = chunkRange * chunkRange;

		record Candidate(Hit hit, double dist2) {
		}
		List<Candidate> candidates = new ArrayList<>();
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		for (ChunkData cd : chunks.values()) {
			if (cd.hits.isEmpty()) {
				continue;
			}
			double cdx = cd.centerX - px;
			double cdz = cd.centerZ - pz;
			if (cdx * cdx + cdz * cdz > chunkRange2) {
				continue;
			}
			List<Hit> kept = null;
			for (Hit hit : cd.hits) {
				double dx = hit.x() + 0.5 - px;
				double dy = hit.y() + 0.5 - py;
				double dz = hit.z() + 0.5 - pz;
				double d2 = dx * dx + dy * dy + dz * dz;
				if (d2 > range2) {
					continue;
				}
				cursor.set(hit.x(), hit.y(), hit.z());
				if (!hit.id().equals(matcher.match(level.getBlockState(cursor)))) {
					// Block was broken/replaced since the last scan: drop it from the cache for good.
					if (kept == null) {
						kept = new ArrayList<>(cd.hits);
					}
					kept.remove(hit);
					continue;
				}
				candidates.add(new Candidate(hit, d2));
			}
			if (kept != null) {
				cd.hits = kept;
			}
		}

		if (candidates.size() > cfg.maxBlocks) {
			candidates.sort(Comparator.comparingDouble(Candidate::dist2));
			candidates = candidates.subList(0, cfg.maxBlocks);
		}

		int fillAlpha = Math.round(255f * cfg.fillOpacity / 100f);
		Map<String, GizmoStyle> styles = new HashMap<>();
		List<RenderEntry> entries = new ArrayList<>(candidates.size());
		for (Candidate c : candidates) {
			Hit h = c.hit();
			GizmoStyle style = styles.computeIfAbsent(h.id(), id -> makeStyle(cfg, id, fillAlpha));
			entries.add(new RenderEntry(
					new AABB(h.x(), h.y(), h.z(), h.x() + 1.0, h.y() + 1.0, h.z() + 1.0),
					h.x() + 0.5, h.y() + 0.5, h.z() + 0.5, style));
		}
		renderList = List.copyOf(entries);
	}

	private static GizmoStyle makeStyle(EspConfig cfg, String id, int fillAlpha) {
		int rgb = cfg.getColor(id);
		int stroke = 0xFF000000 | rgb;
		int fill = (fillAlpha << 24) | rgb;
		if (cfg.outline && cfg.fill) {
			return GizmoStyle.strokeAndFill(stroke, cfg.thickness, fill);
		}
		if (cfg.outline) {
			return GizmoStyle.stroke(stroke, cfg.thickness);
		}
		return GizmoStyle.fill(fill);
	}
}
