package dev.aurora.client;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;

/**
 * Keeps a full baseline section list and derives the visible list from it.
 *
 * <p>This avoids rebuilding the renderer when the adaptive distance changes:
 * lowering removes section references from the draw list, raising adds them
 * back from the already compiled baseline list.</p>
 */
public final class SectionCulling {
	private static final ObjectArrayList<SectionRenderDispatcher.RenderSection> FULL_VISIBLE = new ObjectArrayList<>(10000);
	private static final ObjectArrayList<SectionRenderDispatcher.RenderSection> FULL_NEARBY = new ObjectArrayList<>(64);

	private static int lastDistance = Integer.MIN_VALUE;
	private static int lastLoggedDistance = Integer.MIN_VALUE;
	private static long lastCameraSection = Long.MIN_VALUE;
	private static boolean filtering;

	private SectionCulling() {
	}

	public static void capture(LevelRenderer renderer) {
		FULL_VISIBLE.clear();
		FULL_VISIBLE.addAll(renderer.visibleSections());
		FULL_NEARBY.clear();
		FULL_NEARBY.addAll(renderer.nearbyVisibleSections());
		lastDistance = Integer.MIN_VALUE;
		lastCameraSection = Long.MIN_VALUE;
	}

	public static void apply(LevelRenderer renderer, boolean active, int distanceChunks) {
		if (!active) {
			if (filtering) {
				restoreAll(renderer);
			}
			return;
		}

		if (FULL_VISIBLE.isEmpty()) {
			// This can happen for one frame during world startup; retaining the
			// current list is safer than culling an incomplete cache.
			return;
		}

		Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
		if (camera == null) {
			return;
		}

		SectionPos cameraSection = SectionPos.of(camera.position());
		long cameraNode = cameraSection.asLong();
		if (filtering && distanceChunks == lastDistance && cameraNode == lastCameraSection) {
			return;
		}

		lastDistance = distanceChunks;
		lastCameraSection = cameraNode;
		filtering = true;
		rebuild(renderer, cameraSection, distanceChunks);
	}

	private static void rebuild(LevelRenderer renderer, SectionPos cameraSection, int distanceChunks) {
		ObjectArrayList<SectionRenderDispatcher.RenderSection> visible = renderer.visibleSections();
		ObjectArrayList<SectionRenderDispatcher.RenderSection> nearby = renderer.nearbyVisibleSections();

		visible.clear();
		for (int i = 0; i < FULL_VISIBLE.size(); i++) {
			SectionRenderDispatcher.RenderSection section = FULL_VISIBLE.get(i);
			if (isWithin(section.getSectionNode(), cameraSection, distanceChunks)) {
				visible.add(section);
			}
		}

		nearby.clear();
		for (int i = 0; i < FULL_NEARBY.size(); i++) {
			SectionRenderDispatcher.RenderSection section = FULL_NEARBY.get(i);
			if (isWithin(section.getSectionNode(), cameraSection, distanceChunks)) {
				nearby.add(section);
			}
		}

		if (distanceChunks != lastLoggedDistance) {
			lastLoggedDistance = distanceChunks;
			AuroraClient.logCulling(FULL_VISIBLE.size(), visible.size(), distanceChunks);
		}
	}

	private static void restoreAll(LevelRenderer renderer) {
		renderer.visibleSections().clear();
		renderer.visibleSections().addAll(FULL_VISIBLE);
		renderer.nearbyVisibleSections().clear();
		renderer.nearbyVisibleSections().addAll(FULL_NEARBY);
		filtering = false;
		lastDistance = Integer.MIN_VALUE;
		lastCameraSection = Long.MIN_VALUE;
	}

	/**
	 * Mirrors vanilla's ChunkTrackingView distance test (1-section buffer and
	 * a square radius), plus the vertical limit used by SectionOcclusionGraph.
	 */
	static boolean isWithin(long sectionNode, SectionPos cameraSection, int distanceChunks) {
		int dx = Math.max(0, Math.abs(SectionPos.x(sectionNode) - cameraSection.x()) - 1);
		int dz = Math.max(0, Math.abs(SectionPos.z(sectionNode) - cameraSection.z()) - 1);
		if ((long) dx * dx + (long) dz * dz >= (long) distanceChunks * distanceChunks) {
			return false;
		}
		return Math.abs(SectionPos.y(sectionNode) - cameraSection.y()) <= distanceChunks;
	}

	public static void reset() {
		FULL_VISIBLE.clear();
		FULL_NEARBY.clear();
		lastDistance = Integer.MIN_VALUE;
		lastLoggedDistance = Integer.MIN_VALUE;
		lastCameraSection = Long.MIN_VALUE;
		filtering = false;
	}
}
