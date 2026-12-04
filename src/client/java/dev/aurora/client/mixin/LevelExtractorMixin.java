package dev.aurora.client.mixin;

import dev.aurora.client.AuroraClient;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
public class LevelExtractorMixin {
	@Redirect(
			method = "extract",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;allChanged()V"
			)
	)
	private void aurora$viewDistanceChanged(LevelExtractor extractor) {
		if (AuroraClient.shouldSuppressVanillaReload()) {
			// Keep the existing full ViewArea. The adaptive draw-list culling
			// handles removal/addition without rebuilding every section.
			AuroraClient.updateLastViewDistance(extractor);
			AuroraClient.logIncrementalUpdate(
					net.minecraft.client.Minecraft.getInstance().options.getEffectiveRenderDistance());
		} else {
			extractor.allChanged();
		}
	}

	@Inject(method = "applyFrustum", at = @At("TAIL"))
	private void aurora$captureVisibleSections(Frustum frustum, CallbackInfo callbackInfo) {
		AuroraClient.onVisibleSectionsRebuilt();
	}
}
