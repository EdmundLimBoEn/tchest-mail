package dev.edmundlim.tchestmail.glue;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthGateTest {
	private final UUID player = UUID.fromString("11111111-1111-1111-1111-111111111111");

	@Test
	void noLoginModAllowsAccess() {
		FakeAuth backend = new FakeAuth();
		assertTrue(AuthGate.evaluate(player, "player", true, backend));
		assertTrue(AuthGate.evaluate(null, "player", true, backend));
	}

	@Test
	void authCoreAuthenticatedPlayerIsAllowed() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = true;
		backend.authCoreAuthenticated = true;
		assertTrue(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void authCoreLoadedButNotAuthenticatedIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = true;
		backend.authCoreAuthenticated = false;
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void authCoreMissingUserIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = true;
		backend.authCoreAuthenticated = false; // AuthCoreApi.isAuthenticated is false when getUser is null
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void authCoreNotEnabledIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = false;
		backend.authCoreAuthenticated = true;
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void authCoreNullUuidIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = true;
		backend.authCoreAuthenticated = true;
		assertFalse(AuthGate.evaluate(null, "player", true, backend));
	}

	@Test
	void authCoreThrowingEnabledIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = true;
		backend.authCoreAuthenticated = true;
		backend.enabledThrows = true;
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void authCoreThrowingAuthenticatedIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = true;
		backend.authCoreAuthenticated = true;
		backend.authenticatedThrows = true;
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void authCoreUnresolvedApiIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.unresolved = true;
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void easyAuthAuthenticatedPlayerIsAllowed() {
		FakeAuth backend = new FakeAuth();
		backend.easyAuthLoaded = true;
		backend.luckPermsLoaded = true;
		backend.easyAuthAuthenticated = true;
		assertTrue(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void easyAuthUnauthenticatedPlayerIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.easyAuthLoaded = true;
		backend.luckPermsLoaded = true;
		backend.easyAuthAuthenticated = false;
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void easyAuthThrowingIsDenied() {
		FakeAuth backend = new FakeAuth();
		backend.easyAuthLoaded = true;
		backend.luckPermsLoaded = true;
		backend.easyAuthAuthenticated = true;
		backend.easyAuthThrows = true;
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void easyAuthWithoutLuckPermsIsNotGated() {
		FakeAuth backend = new FakeAuth();
		backend.easyAuthLoaded = true;
		backend.easyAuthAuthenticated = false;
		assertTrue(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void authCoreTakesPrecedenceOverEasyAuth() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = true;
		backend.authCoreAuthenticated = false;
		backend.easyAuthLoaded = true;
		backend.luckPermsLoaded = true;
		backend.easyAuthAuthenticated = true;
		assertFalse(AuthGate.evaluate(player, "player", true, backend));
	}

	@Test
	void bypassingTheAuthCoreGateWouldBeCaught() {
		FakeAuth backend = new FakeAuth();
		backend.authCoreLoaded = true;
		backend.authCoreEnabled = true;
		backend.authCoreAuthenticated = false;
		AtomicBoolean unauthenticatedAllowed = new AtomicBoolean();
		unauthenticatedAllowed.set(AuthGate.evaluate(player, "player", true, backend));
		// Mutation target: if evaluate ignored a loaded AuthCore and fell through to "allow",
		// this assertion fails. Confirmed by hand: commenting out the AuthCore branch makes
		// this test fail; the change was then reverted.
		assertFalse(unauthenticatedAllowed.get(), "an unauthenticated AuthCore player must be refused");
	}

	private static final class FakeAuth implements AuthGate.Backend {
		boolean authCoreLoaded;
		boolean easyAuthLoaded;
		boolean luckPermsLoaded;
		boolean authCoreEnabled;
		boolean authCoreAuthenticated;
		boolean easyAuthAuthenticated;
		boolean enabledThrows;
		boolean authenticatedThrows;
		boolean easyAuthThrows;
		boolean unresolved;

		@Override
		public boolean authCoreLoaded() {
			return authCoreLoaded;
		}

		@Override
		public boolean easyAuthLoaded() {
			return easyAuthLoaded;
		}

		@Override
		public boolean luckPermsLoaded() {
			return luckPermsLoaded;
		}

		@Override
		public boolean authCoreEnabled() throws Exception {
			if (unresolved || enabledThrows) {
				throw new IllegalStateException("AuthCore API unavailable");
			}
			return authCoreEnabled;
		}

		@Override
		public boolean authCoreAuthenticated(UUID uuid) throws Exception {
			if (unresolved || authenticatedThrows) {
				throw new IllegalStateException("AuthCore API unavailable");
			}
			return authCoreAuthenticated;
		}

		@Override
		public boolean easyAuthAuthenticated(Object player, boolean refresh) throws Exception {
			if (easyAuthThrows) {
				throw new IllegalStateException("LuckPerms context unavailable");
			}
			return easyAuthAuthenticated;
		}
	}
}
