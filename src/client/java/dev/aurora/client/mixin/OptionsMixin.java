package dev.aurora.client.mixin;

import dev.aurora.client.AuroraClient;
import dev.aurora.client.backend.AuroraBackendSettings;
import net.minecraft.client.Options;
import net.minecraft.client.PreferredGraphicsApi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes sure a save triggered by vanilla (for example while toggling
 * fullscreen) never writes Aurora's temporary quality values.
 */
@Mixin(Options.class)
public abstract class OptionsMixin {
	@Inject(method = "<init>", at = @At("RETURN"))
	private void aurora$forceGraphicsBackend(CallbackInfo callbackInfo) {
		Options options = (Options) (Object) this;
		if (AuroraBackendSettings.forceZink()) {
			options.preferredGraphicsBackend().set(PreferredGraphicsApi.OPENGL);
		} else if (AuroraBackendSettings.shouldForceVulkan(options)) {
			options.preferredGraphicsBackend().set(PreferredGraphicsApi.VULKAN);
		}
	}

	@Inject(method = "save", at = @At("HEAD"))
	private void aurora$beforeSave(CallbackInfo callbackInfo) {
		AuroraClient.beforeOptionsSave();
	}

	@Inject(method = "save", at = @At("RETURN"))
	private void aurora$afterSave(CallbackInfo callbackInfo) {
		AuroraClient.afterOptionsSave();
	}
}
