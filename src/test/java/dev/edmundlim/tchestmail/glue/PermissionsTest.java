package dev.edmundlim.tchestmail.glue;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PermissionsTest {
	@Test
	void missingApiUsesVanillaFallback() {
		FakePermissions backend = new FakePermissions();
		assertTrue(Permissions.evaluate("source", "tchestmail.mail", true, backend));
		assertFalse(Permissions.evaluate("source", "tchestmail.admin", false, backend));
	}

	@Test
	void resolvedApiHonoursTrueAndFalse() {
		FakePermissions backend = new FakePermissions();
		backend.present = true;
		backend.result = true;
		assertTrue(Permissions.evaluate("source", "tchestmail.mail", false, backend));
		backend.result = false;
		assertFalse(Permissions.evaluate("source", "tchestmail.mail", true, backend));
	}

	@Test
	void unresolvableApiFallsBackInsteadOfDenying() {
		FakePermissions backend = new FakePermissions();
		backend.present = true;
		backend.result = null;
		assertTrue(Permissions.evaluate("source", "tchestmail.mail", true, backend),
			"a present but unresolvable permissions API must not deny a player command");
		assertFalse(Permissions.evaluate("source", "tchestmail.admin", false, backend),
			"a present but unresolvable permissions API must still use the vanilla admin default");
	}

	@Test
	void throwingApiFallsBackInsteadOfDenying() {
		FakePermissions backend = new FakePermissions();
		backend.present = true;
		backend.throwsOnQuery = true;
		assertTrue(Permissions.evaluate("source", "tchestmail.mail", true, backend));
		assertFalse(Permissions.evaluate("source", "tchestmail.admin", false, backend));
	}

	@Test
	void authCoreStillBlocksWhenPermissionsWouldAllow() {
		AuthGate.Backend auth = new AuthGate.Backend() {
			@Override
			public boolean authCoreLoaded() {
				return true;
			}

			@Override
			public boolean easyAuthLoaded() {
				return false;
			}

			@Override
			public boolean luckPermsLoaded() {
				return false;
			}

			@Override
			public boolean authCoreEnabled() {
				return true;
			}

			@Override
			public boolean authCoreAuthenticated(UUID uuid) {
				return false;
			}

			@Override
			public boolean easyAuthAuthenticated(Object player, boolean refresh) {
				return true;
			}
		};
		FakePermissions permissions = new FakePermissions();
		permissions.present = true;
		permissions.result = true;
		UUID player = UUID.fromString("22222222-2222-2222-2222-222222222222");
		assertTrue(Permissions.evaluate("source", "tchestmail.mail", true, permissions));
		assertFalse(AuthGate.evaluate(player, "player", true, auth),
			"an unauthenticated AuthCore player must still be refused");
	}

	@Test
	void exactCommandSourceStackLookupMissesThe0_7_0Signature() throws Exception {
		Class<?> api = loadOfficialApi();
		assertThrows(NoSuchMethodException.class,
			() -> api.getMethod("check", CommandSourceStack.class, String.class, boolean.class),
			"0.1.1 used this exact lookup, which is what denied every player on fxsrfxecho");
		Method found = Permissions.findCheck(api, CommandSourceStack.class);
		assertNotNull(found);
		assertEquals(SharedSuggestionProvider.class, found.getParameterTypes()[0]);
		assertEquals(String.class, found.getParameterTypes()[1]);
		assertEquals(boolean.class, found.getParameterTypes()[2]);
		assertNotEquals(CommandSourceStack.class, found.getParameterTypes()[0]);
	}

	private static Class<?> loadOfficialApi() throws Exception {
		URL jar = PermissionsTest.class.getResource("/fabric-permissions-api-0.7.0.jar");
		assertNotNull(jar, "official 0.7.0 jar must be on the test classpath");
		URLClassLoader loader = new URLClassLoader(new URL[]{jar}, Permissions.class.getClassLoader());
		return Class.forName("me.lucko.fabric.api.permissions.v0.Permissions", true, loader);
	}

	private static final class FakePermissions implements Permissions.Backend {
		boolean present;
		Boolean result;
		boolean throwsOnQuery;

		@Override
		public boolean apiPresent() {
			return present;
		}

		@Override
		public Boolean query(Object source, String node, boolean fallback) throws Exception {
			if (throwsOnQuery) {
				throw new IllegalStateException("permissions API exploded");
			}
			return result;
		}
	}
}
