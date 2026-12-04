package dev.aurora.client;

import net.minecraft.server.level.ParticleStatus;

/**
 * Pure calculation of the settings for a quality tier. Kept free of Minecraft
 * client state so it can be unit-tested and reviewed independently.
 */
public final class QualityPlan {
	public static final int HARD_MAX_TIER = 12;

	private QualityPlan() {
	}

	public static int renderDistance(int base, int minimum, int tier, int step, boolean enabled) {
		if (!enabled) {
			return base;
		}

		int floor = Math.max(2, Math.min(base, minimum));
		return Math.max(floor, base - tier * Math.max(1, step));
	}

	public static double entityDistance(double base, int tier, boolean enabled) {
		if (!enabled) {
			return base;
		}

		// Vanilla's entity-distance option is a 0.25-step value in [0.5, 5.0].
		double value = Math.max(0.5, base - tier * 0.25);
		return Math.round(value * 4.0) / 4.0;
	}

	public static ParticleStatus particles(ParticleStatus base, int tier, boolean enabled) {
		if (!enabled || base == null) {
			return base;
		}

		if (tier >= 4) {
			return ParticleStatus.MINIMAL;
		}
		if (tier >= 2 && base == ParticleStatus.ALL) {
			return ParticleStatus.DECREASED;
		}
		return base;
	}

	public static int maxTierFor(int baseRenderDistance, int minimum, double baseEntityDistance,
								 ParticleStatus baseParticles, boolean adaptRenderDistance,
								 boolean adaptEntityDistance, boolean adaptParticles,
								 int step, int configuredMaxTier) {
		int limit = Math.max(1, Math.min(configuredMaxTier, HARD_MAX_TIER));
		for (int tier = limit; tier > 0; tier--) {
			int render = renderDistance(baseRenderDistance, minimum, tier, step, adaptRenderDistance);
			double entity = entityDistance(baseEntityDistance, tier, adaptEntityDistance);
			ParticleStatus particle = particles(baseParticles, tier, adaptParticles);
			if (render != baseRenderDistance
					|| Double.compare(entity, baseEntityDistance) != 0
					|| particle != baseParticles) {
				return tier;
			}
		}
		return 0;
	}
}
