package dev.aurora.client.mixin;

import dev.aurora.client.AuroraClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {
	@Inject(method = "tick", at = @At("TAIL"))
	private void aurora$tick(CallbackInfo callbackInfo) {
		AuroraClient.onTick((Minecraft) (Object) this);
	}

	@Inject(method = "clearClientLevel", at = @At("TAIL"))
	private void aurora$clearClientLevel(Screen screen, CallbackInfo callbackInfo) {
		AuroraClient.onWorldUnload();
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void aurora$close(CallbackInfo callbackInfo) {
		AuroraClient.onShutdown();
	}
}
