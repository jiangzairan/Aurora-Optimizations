package dev.aurora.client;

import net.minecraft.server.level.ParticleStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QualityPlanTest {
	@Test
	void renderDistanceNeverGoesBelowFloor() {
		assertEquals(12, QualityPlan.renderDistance(12, 6, 0, 2, true));
		assertEquals(10, QualityPlan.renderDistance(12, 6, 1, 2, true));
		assertEquals(8, QualityPlan.renderDistance(12, 6, 2, 2, true));
		assertEquals(6, QualityPlan.renderDistance(12, 6, 3, 2, true));
		assertEquals(6, QualityPlan.renderDistance(12, 6, 4, 2, true));
	}

	@Test
	void renderDistanceStepIsConfigurable() {
		assertEquals(9, QualityPlan.renderDistance(12, 6, 1, 3, true));
		assertEquals(6, QualityPlan.renderDistance(12, 6, 2, 3, true));
		assertEquals(11, QualityPlan.renderDistance(12, 6, 1, 1, true));
	}

	@Test
	void renderDistanceNeverExceedsBase() {
		assertEquals(4, QualityPlan.renderDistance(4, 6, 4, 2, true));
		assertEquals(2, QualityPlan.renderDistance(2, 6, 4, 2, true));
	}

	@Test
	void entityDistanceUsesVanillaQuarterSteps() {
		assertEquals(1.0, QualityPlan.entityDistance(1.0, 0, true), 0.0001);
		assertEquals(0.75, QualityPlan.entityDistance(1.0, 1, true), 0.0001);
		assertEquals(0.5, QualityPlan.entityDistance(1.0, 4, true), 0.0001);
		assertEquals(0.5, QualityPlan.entityDistance(0.5, 4, true), 0.0001);
		assertEquals(1.25, QualityPlan.entityDistance(1.25, 0, true), 0.0001);
		assertEquals(1.0, QualityPlan.entityDistance(1.25, 1, true), 0.0001);
	}

	@Test
	void disabledOptionsAreUntouched() {
		assertEquals(16, QualityPlan.renderDistance(16, 6, 4, 2, false));
		assertEquals(1.0, QualityPlan.entityDistance(1.0, 4, false), 0.0001);
		assertEquals(ParticleStatus.ALL, QualityPlan.particles(ParticleStatus.ALL, 4, false));
	}

	@Test
	void particlesOnlyGoDown() {
		assertEquals(ParticleStatus.ALL, QualityPlan.particles(ParticleStatus.ALL, 1, true));
		assertEquals(ParticleStatus.DECREASED, QualityPlan.particles(ParticleStatus.ALL, 2, true));
		assertEquals(ParticleStatus.MINIMAL, QualityPlan.particles(ParticleStatus.ALL, 4, true));
		assertEquals(ParticleStatus.MINIMAL, QualityPlan.particles(ParticleStatus.MINIMAL, 4, true));
	}

	@Test
	void maximumTierAccountsForEachOption() {
		assertTrue(QualityPlan.maxTierFor(6, 6, 0.5, ParticleStatus.MINIMAL,
				true, true, true, 2, 4) == 0);
		assertTrue(QualityPlan.maxTierFor(12, 6, 1.0, ParticleStatus.ALL,
				true, true, true, 2, 4) == 4);
		assertTrue(QualityPlan.maxTierFor(6, 6, 1.0, ParticleStatus.MINIMAL,
				true, true, true, 2, 4) > 0);
		assertTrue(QualityPlan.maxTierFor(6, 6, 1.0, ParticleStatus.ALL,
				false, false, true, 2, 4) > 0);
	}

	@Test
	void configuredTierCapIsRespected() {
		assertEquals(2, QualityPlan.maxTierFor(16, 6, 1.0, ParticleStatus.ALL,
				true, true, true, 2, 2));
	}
}
