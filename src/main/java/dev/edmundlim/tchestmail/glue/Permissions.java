package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.TChestMail;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;

/**
 * Optional fabric-permissions-api integration.
 *
 * <p>fabric-permissions-api 0.7.0 exposes {@code check(SharedSuggestionProvider, String, boolean)},
 * not {@code check(CommandSourceStack, String, boolean)}. A {@code Class.getMethod} lookup with
 * the Mojang {@code CommandSourceStack} type therefore fails even though
 * {@code CommandSourceStack} is a {@code SharedSuggestionProvider} and the method accepts it.
 * Look the method up by name, arity and assignable parameter types, using the runtime class of
 * the source object.
 *
 * <p>If the API is absent, or is present but cannot be resolved or throws, fall back to vanilla
 * defaults: {@code tchestmail.create} and {@code tchestmail.mail} are allowed for any player,
 * and {@code tchestmail.admin} requires the vanilla gamemaster/op level. Log a single WARN when
 * falling back because the API could not be used. Never deny everyone just because the API is
 * present.
 */
public final class Permissions {
	private static final AtomicBoolean WARNED = new AtomicBoolean();
	private static final Backend PRODUCTION = new ProductionBackend();

	private Permissions() {}

	interface Backend {
		boolean apiPresent();

		/**
		 * @return the API decision, or {@code null} if the {@code check} method could not be resolved
		 */
		Boolean query(Object source, String node, boolean fallback) throws Exception;
	}

	public static boolean admin(CommandSourceStack source) {
		return evaluate(source, "tchestmail.admin", vanillaAdmin(source), PRODUCTION);
	}

	public static boolean create(CommandSourceStack source) {
		return evaluate(source, "tchestmail.create", source.isPlayer(), PRODUCTION);
	}

	public static boolean mail(CommandSourceStack source) {
		return evaluate(source, "tchestmail.mail", source.isPlayer(), PRODUCTION);
	}

	static boolean vanillaAdmin(CommandSourceStack source) {
		return source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
	}

	/**
	 * Shared policy used by production command checks and unit tests.
	 */
	static boolean evaluate(Object source, String node, boolean fallback, Backend backend) {
		if (!backend.apiPresent()) {
			return fallback;
		}
		try {
			Boolean result = backend.query(source, node, fallback);
			if (result != null) {
				return result;
			}
		} catch (Exception | LinkageError exception) {
			warn("fabric-permissions-api is present but a permission check failed; using vanilla defaults", exception);
			return fallback;
		}
		warn("fabric-permissions-api is present but check(source, node, fallback) could not be resolved; using vanilla defaults", null);
		return fallback;
	}

	/**
	 * Finds {@code check(sourceType, String, boolean)} on {@code api} by name and arity, allowing
	 * the first parameter to be any type assignable from {@code sourceType} (for example
	 * {@code SharedSuggestionProvider} when {@code sourceType} is {@code CommandSourceStack}).
	 * Prefer the most specific matching first parameter.
	 */
	static Method findCheck(Class<?> api, Class<?> sourceType) {
		if (api == null || sourceType == null) {
			return null;
		}
		Method best = null;
		for (Method method : api.getMethods()) {
			if (!"check".equals(method.getName())) {
				continue;
			}
			Class<?>[] parameters = method.getParameterTypes();
			if (parameters.length != 3) {
				continue;
			}
			if (!parameters[0].isAssignableFrom(sourceType)) {
				continue;
			}
			if (parameters[1] != String.class || parameters[2] != boolean.class) {
				continue;
			}
			if (best == null || best.getParameterTypes()[0].isAssignableFrom(parameters[0])) {
				best = method;
			}
		}
		return best;
	}

	private static void warn(String message, Throwable exception) {
		if (WARNED.compareAndSet(false, true)) {
			if (exception == null) {
				TChestMail.LOGGER.warn(message);
			} else {
				TChestMail.LOGGER.warn(message, exception);
			}
		}
	}

	private static final class ProductionBackend implements Backend {
		@Override
		public boolean apiPresent() {
			return FabricLoader.getInstance().isModLoaded("fabric-permissions-api-v0");
		}

		@Override
		public Boolean query(Object source, String node, boolean fallback) throws Exception {
			if (source == null) {
				return null;
			}
			Class<?> api = Class.forName("me.lucko.fabric.api.permissions.v0.Permissions");
			Method check = findCheck(api, source.getClass());
			if (check == null) {
				return null;
			}
			Object value = check.invoke(null, source, node, fallback);
			if (value instanceof Boolean flag) {
				return flag;
			}
			throw new IllegalStateException("Permissions.check returned " + value);
		}
	}
}
