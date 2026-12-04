package dev.aurora.client.mixin;

import dev.aurora.client.AuroraClient;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(IntegratedServer.class)
public class IntegratedServerMixin {
	/**
	 * The integrated server normally follows the client render distance. Aurora
	 * keeps it at the baseline while incremental culling is active so lowering
	 * the client distance cannot unload chunks that may be revealed again.
	 */
	@Redirect(
			method = "tickServer",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;",
					ordinal = 0
			)
	)
	private Object aurora$baselineServerDistance(OptionInstance<Integer> option) {
		return AuroraClient.serverViewDistance(option.get());
	}
}
