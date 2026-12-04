package dev.aurora.client.backend;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZinkProbeResultTest {
	private static final String RENDERER_LINE = ZinkProbe.PREFIX
			+ "renderer=zink (Mesa 26.3.1) version=4.6 (Core Profile) Mesa 26.3.1 vendor=Mesa";

	@Test
	void parsesSuccessfulProbe() {
		List<String> lines = List.of(
				ZinkProbe.PREFIX + "phase=wglMakeCurrent",
				RENDERER_LINE,
				ZinkProbe.PREFIX + "core32=zink (Mesa 26.3.1) version=4.6",
				ZinkProbe.PREFIX + "core46=zink (Mesa 26.3.1) version=4.6",
				ZinkProbe.PREFIX + "result=OK profile=zink phase=cleanup code=0 millis=812");

		ZinkProbeResult result = ZinkProbeResult.parse(lines, ZinkProfile.ZINK, ZinkProbe.EXIT_OK, 812);

		assertEquals(ZinkProbeResult.Status.OK, result.status());
		assertTrue(result.usable());
		assertEquals("zink (Mesa 26.3.1)", result.renderer());
		assertEquals("4.6 (Core Profile) Mesa 26.3.1", result.version());
		assertTrue(result.matchedProfile());
		assertTrue(result.summary().contains("renderer=zink"));
	}

	@Test
	void parsesHangWithoutFinalLine() {
		List<String> lines = List.of(
				ZinkProbe.PREFIX + "phase=wglCreateContext",
				ZinkProbe.PREFIX + "phase=wglMakeCurrent");

		ZinkProbeResult result = ZinkProbeResult.parse(lines, ZinkProfile.ZINK, ZinkProbe.EXIT_HANG, 45_000);

		assertEquals(ZinkProbeResult.Status.HANG, result.status());
		assertFalse(result.usable());
		assertEquals("wglMakeCurrent", result.phase());
		assertTrue(result.summary().contains("phase=wglMakeCurrent"));
	}

	@Test
	void killedProcessIsNeverTreatedAsHealthy() {
		List<String> lines = List.of(ZinkProbe.PREFIX + "result=OK profile=zink phase=cleanup code=0 millis=1");

		ZinkProbeResult result = ZinkProbeResult.parse(lines, ZinkProfile.ZINK, ZinkProbe.EXIT_HANG, 1);

		assertEquals(ZinkProbeResult.Status.FAIL, result.status());
		assertFalse(result.usable());
	}

	@Test
	void reportsUnexpectedRendererWithoutMatching() {
		List<String> lines = List.of(
				ZinkProbe.PREFIX + "renderer=D3D12 (Intel(R) Iris(R) Xe Graphics) version=4.1 vendor=Microsoft",
				ZinkProbe.PREFIX + "result=OK profile=zink phase=cleanup code=0 millis=900");

		ZinkProbeResult result = ZinkProbeResult.parse(lines, ZinkProfile.ZINK, ZinkProbe.EXIT_OK, 900);

		assertTrue(result.usable());
		assertFalse(result.matchedProfile());
		assertTrue(result.renderer().startsWith("D3D12"));
	}

	@Test
	void contextWithoutGl46IsRejectedForTheGame() {
		// Exactly what Mesa's D3D12 driver does on this machine: a healthy 3.2
		// context, but 4.6 is refused, and Minecraft 26.2 dies on it later.
		List<String> lines = List.of(
				ZinkProbe.PREFIX + "renderer=D3D12 (Intel(R) Iris(R) Xe Graphics) version=4.1 (Compatibility Profile)",
				ZinkProbe.PREFIX + "core32=created",
				ZinkProbe.PREFIX + "core46=refused",
				ZinkProbe.PREFIX + "result=OK profile=d3d12 phase=cleanup code=0 millis=1675");

		ZinkProbeResult result = ZinkProbeResult.parse(lines, ZinkProfile.D3D12, ZinkProbe.EXIT_OK, 1675);

		assertTrue(result.usable());
		assertFalse(result.supportsModernGl());
		assertFalse(result.selectable());
		assertEquals("gl46-unavailable", result.rejection());
	}

	@Test
	void cacheKeepsTheWinningProfile() {
		ZinkProbeResult result = ZinkProbeResult.parse(
				List.of(ZinkProbe.PREFIX + "result=OK profile=d3d12 phase=cleanup code=0 millis=70"),
				ZinkProfile.D3D12, ZinkProbe.EXIT_OK, 70);

		ZinkProbeResult.Cached cached = ZinkProbeResult.Cached.of(result, "abc123");
		ZinkProbeResult restored = cached.toResult();

		assertEquals("d3d12", cached.profileId);
		assertEquals(ZinkProbeResult.Status.OK, restored.status());
		assertEquals(ZinkProfile.D3D12, restored.profile());
	}

	@Test
	void autoOrderHonoursFallbackFlags() {
		List<ZinkProfile> strict = ZinkProfile.autoOrder(false, false);
		assertFalse(strict.contains(ZinkProfile.D3D12));
		assertFalse(strict.contains(ZinkProfile.LLVMPIPE));
		assertEquals(ZinkProfile.ZINK, strict.get(0));

		List<ZinkProfile> relaxed = ZinkProfile.autoOrder(true, true);
		assertTrue(relaxed.contains(ZinkProfile.D3D12));
		assertTrue(relaxed.contains(ZinkProfile.LLVMPIPE));
		assertEquals(ZinkProfile.LLVMPIPE, relaxed.get(relaxed.size() - 1));
	}

	@Test
	void profileEnvironmentKeepsZinkDriverForVariants() {
		assertEquals("zink", ZinkProfile.ZINK_LAZY.environment().get("GALLIUM_DRIVER"));
		assertEquals("lazy", ZinkProfile.ZINK_LAZY.environment().get("ZINK_DESCRIPTORS"));
		assertEquals("d3d12", ZinkProfile.D3D12.environment().get("GALLIUM_DRIVER"));
		assertEquals("4.6", ZinkProfile.ZINK.environment().get("MESA_GL_VERSION_OVERRIDE"));
	}

	@Test
	void profileLookupIsForgiving() {
		assertEquals(ZinkProfile.ZINK, ZinkProfile.byId(" ZINK "));
		assertEquals(ZinkProfile.D3D12, ZinkProfile.byId("D3D12"));
		assertNull(ZinkProfile.byId("does-not-exist"));
		assertNull(ZinkProfile.byId(null));
		assertNotNull(ZinkProfile.byId("zink-no-timelines"));
	}
}
