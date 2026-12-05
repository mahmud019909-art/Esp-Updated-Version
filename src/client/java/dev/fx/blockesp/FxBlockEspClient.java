package dev.fx.blockesp;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

import dev.fx.blockesp.config.EspConfig;
import dev.fx.blockesp.gui.EspScreen;
import dev.fx.blockesp.render.EspRenderer;
import dev.fx.blockesp.scan.BlockScanner;

public final class FxBlockEspClient implements ClientModInitializer {
	public static final String MOD_ID = "fx_block_esp";

	/** Opens the GUI. Default key: O (rebindable in Options > Controls > FX Block ESP). */
	public static KeyMapping OPEN_KEY;

	private static final BlockScanner SCANNER = new BlockScanner();

	@Override
	public void onInitializeClient() {
		EspConfig.load();

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		OPEN_KEY = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key." + MOD_ID + ".open_gui", InputConstants.KEY_O, category));

		ClientChunkEvents.CHUNK_LOAD.register(SCANNER::onChunkLoad);
		ClientChunkEvents.CHUNK_UNLOAD.register(SCANNER::onChunkUnload);

		new EspRenderer(SCANNER).register();

		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> EspConfig.get().saveNow());
	}

	private void onTick(Minecraft mc) {
		while (OPEN_KEY.consumeClick()) {
			if (mc.gui.screen() == null && mc.player != null && mc.level != null) {
				mc.gui.setScreen(new EspScreen());
			}
		}
		SCANNER.tick(mc);
		EspConfig.get().saveIfDue();
	}
}
