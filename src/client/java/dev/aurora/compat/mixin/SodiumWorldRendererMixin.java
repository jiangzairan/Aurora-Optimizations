package dev.aurora.compat.mixin;

import dev.aurora.client.AuroraClient;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SodiumWorldRenderer.class)
public class SodiumWorldRendererMixin {
	@Redirect(
			method = "setupTerrain",
			at = @At(
					value = "INVOKE",
					target = "Lnet/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer;reload()V"
			)
	)
	private void aurora$skipManagedReload(SodiumWorldRenderer renderer) {
		if (!AuroraClient.shouldSkipSodiumReload()) {
			renderer.reload();
		} else {
			AuroraClient.logSodiumReloadSkip(AuroraClient.getCullDistanceChunks());
		}
	}

	@Redirect(
			method = "initRenderer",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/Options;getEffectiveRenderDistance()I"
			)
	)
	private int aurora$viewAreaDistance(Options options) {
		return AuroraClient.sodiumViewAreaDistance(options.getEffectiveRenderDistance());
	}
}
