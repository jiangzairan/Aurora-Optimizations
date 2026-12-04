package dev.aurora.client;

import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SectionCullingTest {
	private static final SectionPos CAMERA = SectionPos.of(0, 64, 0);

	@Test
	void keepsChunksInsideAdaptiveRadius() {
		assertTrue(SectionCulling.isWithin(SectionPos.asLong(0, 64, 0), CAMERA, 8));
		assertTrue(SectionCulling.isWithin(SectionPos.asLong(8, 64, 0), CAMERA, 8));
		assertTrue(SectionCulling.isWithin(SectionPos.asLong(-8, 64, 0), CAMERA, 8));
	}

	@Test
	void removesChunksOutsideAdaptiveRadius() {
		assertFalse(SectionCulling.isWithin(SectionPos.asLong(10, 64, 0), CAMERA, 8));
		assertFalse(SectionCulling.isWithin(SectionPos.asLong(0, 64, -9), CAMERA, 8));
		assertFalse(SectionCulling.isWithin(SectionPos.asLong(8, 64, 8), CAMERA, 8));
	}

	@Test
	void keepsVerticalRangeConsistentWithVanilla() {
		assertTrue(SectionCulling.isWithin(SectionPos.asLong(0, 72, 0), CAMERA, 8));
		assertFalse(SectionCulling.isWithin(SectionPos.asLong(0, 73, 0), CAMERA, 8));
	}
}
