package dev.aurora.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.aurora.client.gui.AuroraConfigScreen;
import net.minecraft.client.gui.screens.Screen;

/**
 * Optional Mod Menu entrypoint. This class is only loaded when Mod Menu asks
 * for it, so Aurora has no hard dependency on Mod Menu or Fabric API.
 */
public final class AuroraModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return (Screen parent) -> new AuroraConfigScreen(parent);
	}
}
