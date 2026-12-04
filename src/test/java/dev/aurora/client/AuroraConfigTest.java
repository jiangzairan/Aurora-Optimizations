package dev.aurora.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuroraConfigTest {
	@Test
	void resetToDefaultsRestoresEveryCategory() {
		AuroraConfig config = new AuroraConfig();
		config.enabled = false;
		config.targetFps = 144;
		config.sampleSeconds = 6;
		config.renderDistanceStep = 4;
		config.minRenderDistance = 2;
		config.incrementalChunkUpdates = false;
		config.showDescriptions = false;
		config.keepServerChunksLoaded = false;
		config.debug = true;

		config.resetToDefaults();

		assertTrue(config.enabled);
		assertEquals(60, config.targetFps);
		assertEquals(3, config.sampleSeconds);
		assertEquals(2, config.renderDistanceStep);
		assertEquals(4, config.minRenderDistance);
		assertEquals(8, config.maxTier);
		assertEquals(1, config.emergencyTierJump);
		assertTrue(config.incrementalChunkUpdates);
		assertTrue(config.showDescriptions);
		assertTrue(config.manualDistanceIncremental);
		assertTrue(config.keepServerChunksLoaded);
		assertFalse(config.debug);
	}

	@Test
	void showDescriptionsDefaultsToVisible() {
		assertTrue(new AuroraConfig().showDescriptions);
	}

	@Test
	void manualDistanceIncrementalDefaultsToEnabled() {
		assertTrue(new AuroraConfig().manualDistanceIncremental);
	}
}
