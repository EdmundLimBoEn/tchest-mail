package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.TChestMail;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/**
 * Optional login gates for AuthCore and EasyAuth.
 *
 * <p>When Fabric reports mod id {@code authcore} loaded, access is allowed only if
 * {@code in.potenfyr.authcore.api.AuthCoreApi.isEnabled()} and
 * {@code AuthCoreApi.isAuthenticated(UUID)} both return true. Those methods are the
 * public API of AuthCore 1.0.2 (source tag v1.0.2, Fabric 26.1–26.3 jar).
 * {@code isAuthenticated} is false when the player is not in AuthCore's user cache.
 * Any reflection, linkage or API error, or a disabled/uninitialized AuthCore, denies
 * access (fail closed).
 *
 * <p>If AuthCore is not loaded, the EasyAuth path still applies: the gate runs only
 * when both EasyAuth and LuckPerms are loaded, and requires the live
 * {@code easyauth:authenticated=true} context. EasyAuth alone is a documented gap.
 */
public final class AuthGate {
	private AuthGate() {}

	interface Backend {
		boolean authCoreLoaded();

		boolean easyAuthLoaded();

		boolean luckPermsLoaded();

		boolean authCoreEnabled() throws Exception;

		boolean authCoreAuthenticated(UUID uuid) throws Exception;

		boolean easyAuthAuthenticated(Object player, boolean refresh) throws Exception;
	}

	private static final Backend PRODUCTION = new ProductionBackend();

	public static boolean allowed(ServerPlayer player) {
		return allowed(player, true);
	}

	static boolean allowed(ServerPlayer player, boolean refresh) {
		return evaluate(player.getUUID(), player, refresh, PRODUCTION);
	}

	/**
	 * Shared policy used by production {@link #allowed(ServerPlayer, boolean)} and unit tests.
	 * A null UUID is always denied when a login gate is active; with no gate it is allowed.
	 */
	static boolean evaluate(UUID uuid, Object player, boolean refresh, Backend backend) {
		if (backend.authCoreLoaded()) {
			if (uuid == null) {
				return false;
			}
			try {
				return backend.authCoreEnabled() && backend.authCoreAuthenticated(uuid);
			} catch (Exception | LinkageError exception) {
				return false;
			}
		}
		if (!backend.easyAuthLoaded() || !backend.luckPermsLoaded()) {
			return true;
		}
		try {
			return backend.easyAuthAuthenticated(player, refresh);
		} catch (Exception | LinkageError exception) {
			return false;
		}
	}

	private static final class ProductionBackend implements Backend {
		private static final AuthCoreAccess AUTH_CORE = AuthCoreAccess.resolve();
		private static final LuckPermsAccess LUCK_PERMS = LuckPermsAccess.resolve();

		@Override
		public boolean authCoreLoaded() {
			return FabricLoader.getInstance().isModLoaded("authcore");
		}

		@Override
		public boolean easyAuthLoaded() {
			return FabricLoader.getInstance().isModLoaded("easyauth");
		}

		@Override
		public boolean luckPermsLoaded() {
			return FabricLoader.getInstance().isModLoaded("luckperms");
		}

		@Override
		public boolean authCoreEnabled() throws Exception {
			if (AUTH_CORE == null) {
				TChestMail.LOGGER.error("AuthCore is loaded but in.potenfyr.authcore.api.AuthCoreApi could not be resolved; access denied");
				throw new IllegalStateException("AuthCore is loaded but its API could not be resolved");
			}
			return AUTH_CORE.enabled();
		}

		@Override
		public boolean authCoreAuthenticated(UUID uuid) throws Exception {
			if (AUTH_CORE == null) {
				throw new IllegalStateException("AuthCore is loaded but its API could not be resolved");
			}
			return AUTH_CORE.authenticated(uuid);
		}

		@Override
		public boolean easyAuthAuthenticated(Object player, boolean refresh) throws Exception {
			if (LUCK_PERMS == null) {
				throw new IllegalStateException("LuckPerms is loaded but its API could not be resolved");
			}
			return LUCK_PERMS.allowed(player, refresh);
		}
	}

	private static final class AuthCoreAccess {
		private final Method enabled;
		private final Method authenticated;

		private AuthCoreAccess(Method enabled, Method authenticated) {
			this.enabled = enabled;
			this.authenticated = authenticated;
		}

		static AuthCoreAccess resolve() {
			try {
				Class<?> api = Class.forName("in.potenfyr.authcore.api.AuthCoreApi");
				return new AuthCoreAccess(
					api.getMethod("isEnabled"),
					api.getMethod("isAuthenticated", UUID.class));
			} catch (ReflectiveOperationException | LinkageError exception) {
				return null;
			}
		}

		boolean enabled() throws Exception {
			Object value = enabled.invoke(null);
			if (value instanceof Boolean flag) {
				return flag;
			}
			throw new IllegalStateException("AuthCoreApi.isEnabled returned " + value);
		}

		boolean authenticated(UUID uuid) throws Exception {
			Object value = authenticated.invoke(null, uuid);
			if (value instanceof Boolean flag) {
				return flag;
			}
			throw new IllegalStateException("AuthCoreApi.isAuthenticated returned " + value);
		}
	}

	private static final class LuckPermsAccess {
		private final Method provider;
		private final Method contextManager;
		private final Method signalUpdate;
		private final Method context;
		private final Method values;

		private LuckPermsAccess(Method provider, Method contextManager, Method signalUpdate, Method context, Method values) {
			this.provider = provider;
			this.contextManager = contextManager;
			this.signalUpdate = signalUpdate;
			this.context = context;
			this.values = values;
		}

		static LuckPermsAccess resolve() {
			try {
				Class<?> provider = Class.forName("net.luckperms.api.LuckPermsProvider");
				Class<?> api = Class.forName("net.luckperms.api.LuckPerms");
				Class<?> manager = Class.forName("net.luckperms.api.context.ContextManager");
				Class<?> context = Class.forName("net.luckperms.api.context.ContextSet");
				return new LuckPermsAccess(
					provider.getMethod("get"),
					api.getMethod("getContextManager"),
					manager.getMethod("signalContextUpdate", Object.class),
					manager.getMethod("getContext", Object.class),
					context.getMethod("getValues", String.class));
			} catch (ReflectiveOperationException | LinkageError exception) {
				return null;
			}
		}

		boolean allowed(Object player, boolean refresh) throws Exception {
			Object api = provider.invoke(null);
			Object manager = contextManager.invoke(api);
			if (refresh) signalUpdate.invoke(manager, player);
			Object contextSet = context.invoke(manager, player);
			return Set.of("true").equals(values.invoke(contextSet, "easyauth:authenticated"));
		}
	}
}
