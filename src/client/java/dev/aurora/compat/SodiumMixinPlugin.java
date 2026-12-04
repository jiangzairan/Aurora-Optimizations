package dev.aurora.compat;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Applies the Sodium bridge only for the Sodium series Aurora has been tested
 * against. If Sodium is absent or newer, Aurora simply keeps its vanilla path
 * and never crashes on missing classes.
 */
public final class SodiumMixinPlugin implements IMixinConfigPlugin {
	private static final Logger LOGGER = LoggerFactory.getLogger("aurora");
	private boolean apply;

	@Override
	public void onLoad(String mixinPackage) {
		String version = FabricLoader.getInstance()
				.getModContainer("sodium")
				.map(container -> container.getMetadata().getVersion().getFriendlyString())
				.orElse("");
		apply = !version.isEmpty() && version.startsWith("0.9.");
		if (apply) {
			LOGGER.info("Aurora Sodium bridge enabled for Sodium {}", version);
		} else if (!version.isEmpty()) {
			LOGGER.warn("Aurora Sodium bridge disabled for untested Sodium version {}", version);
		}
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return apply;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, org.objectweb.asm.tree.ClassNode targetClass,
						 String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, org.objectweb.asm.tree.ClassNode targetClass,
						  String mixinClassName, IMixinInfo mixinInfo) {
	}
}
