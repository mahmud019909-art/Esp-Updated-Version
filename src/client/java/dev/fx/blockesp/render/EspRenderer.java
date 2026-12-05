package dev.fx.blockesp.render;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.gizmos.Gizmos;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

import dev.fx.blockesp.config.EspConfig;
import dev.fx.blockesp.scan.BlockScanner;

/**
 * Draws the prepared boxes every frame.
 *
 * <p>Boxes are submitted as vanilla gizmos flagged "always on top", which makes the game draw them after the
 * depth buffer is cleared, so they are visible through walls. The scanner has already filtered by distance,
 * validated the blocks and capped the count; per frame this only walks that list.
 */
public final class EspRenderer {
	private final BlockScanner scanner;

	public EspRenderer(BlockScanner scanner) {
		this.scanner = scanner;
	}

	public void register() {
		LevelRenderEvents.BEFORE_GIZMOS.register(this::render);
	}

	private void render(LevelRenderContext context) {
		EspConfig cfg = EspConfig.get();
		if (!cfg.enabled || (!cfg.outline && !cfg.fill)) {
			return;
		}
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		List<BlockScanner.RenderEntry> entries = scanner.renderList();
		if (entries.isEmpty()) {
			return;
		}

		double px = player.getX();
		double py = player.getY();
		double pz = player.getZ();
		double max2 = (double) cfg.distance * cfg.distance;

		for (BlockScanner.RenderEntry e : entries) {
			double dx = e.cx() - px;
			double dy = e.cy() - py;
			double dz = e.cz() - pz;
			if (dx * dx + dy * dy + dz * dz > max2) {
				continue;
			}
			Gizmos.cuboid(e.box(), e.style()).setAlwaysOnTop();
		}
	}
}
