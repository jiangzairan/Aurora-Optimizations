package dev.aurora.compat.mixin;

import dev.aurora.client.AuroraClient;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.CullType;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RenderSectionManager.class)
public class RenderSectionManagerMixin {
	@Inject(method = "getSearchDistance", at = @At("RETURN"), cancellable = true)
	private void aurora$capSearchDistance(FogParameters fogParameters, CallbackInfoReturnable<Float> callback) {
		callback.setReturnValue(AuroraClient.capSodiumSearchDistance(callback.getReturnValueF()));
	}

	@Inject(method = "getSearchDistanceForCullType", at = @At("RETURN"), cancellable = true)
	private void aurora$capSearchDistanceForCullType(CullType cullType, FogParameters fogParameters,
													 CallbackInfoReturnable<Float> callback) {
		callback.setReturnValue(AuroraClient.capSodiumSearchDistance(callback.getReturnValueF()));
	}
}
