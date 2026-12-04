package dev.aurora.client.backend;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MesaEnvironmentTest {
	private static final Path CACHE = Path.of("instance", "aurora", "mesa-cache");

	@Test
	void keepsTheShaderCacheInsideTheInstance() {
		Map<String, String> environment = MesaEnvironment.build(CACHE, true, 2048, false);

		assertEquals(CACHE.toAbsolutePath().toString(), environment.get("MESA_SHADER_CACHE_DIR"));
		assertEquals("2048M", environment.get("MESA_SHADER_CACHE_MAX_SIZE"));
		assertFalse(environment.containsKey("MESA_SHADER_CACHE_DISABLE"));
		assertFalse(environment.containsKey("MESA_GLTHREAD"));
	}

	@Test
	void disablingTheCacheRemovesTheDirectoryOverride() {
		Map<String, String> environment = MesaEnvironment.build(CACHE, false, 2048, false);

		assertEquals("true", environment.get("MESA_SHADER_CACHE_DISABLE"));
		assertFalse(environment.containsKey("MESA_SHADER_CACHE_DIR"));
		assertFalse(environment.containsKey("MESA_SHADER_CACHE_MAX_SIZE"));
	}

	@Test
	void glThreadIsOptIn() {
		assertEquals("true", MesaEnvironment.build(CACHE, true, 1024, true).get("MESA_GLTHREAD"));
	}

	@Test
	void cacheDirectoryIsCreatedAndWritable(@org.junit.jupiter.api.io.TempDir Path temporary) {
		Path nested = temporary.resolve("aurora").resolve("mesa-cache");

		assertTrue(MesaEnvironment.ensureCacheDirectory(nested));
		assertTrue(java.nio.file.Files.isDirectory(nested));
	}

	@Test
	void nullCacheDirectoryIsRejected() {
		assertFalse(MesaEnvironment.ensureCacheDirectory(null));
	}

	@Test
	void cacheBudgetIsClamped() {
		assertEquals(MesaEnvironment.MIN_CACHE_MB, MesaEnvironment.clampCacheSize(1));
		assertEquals(MesaEnvironment.MAX_CACHE_MB, MesaEnvironment.clampCacheSize(999_999));
		assertEquals(4096, MesaEnvironment.clampCacheSize(4096));
		assertEquals("256M", MesaEnvironment.build(CACHE, true, 1, false).get("MESA_SHADER_CACHE_MAX_SIZE"));
	}

	@Test
	void descriptionSummarisesTheActiveKnobs() {
		assertEquals("shader-cache=2048M", MesaEnvironment.describe(MesaEnvironment.build(CACHE, true, 2048, false)));
		assertEquals("shader-cache=off", MesaEnvironment.describe(MesaEnvironment.build(CACHE, false, 2048, false)));
		assertEquals("shader-cache=2048M, glthread=on",
				MesaEnvironment.describe(MesaEnvironment.build(CACHE, true, 2048, true)));
		assertTrue(MesaEnvironment.describe(Map.of()).equals("defaults"));
	}
}
