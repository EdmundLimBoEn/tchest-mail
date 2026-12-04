package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.TChestMail;
import java.lang.reflect.Method;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

public final class AuthGate {
	private AuthGate() {}

	public static boolean allowed(ServerPlayer player) {
		return allowed(player, true);
	}

	static boolean allowed(ServerPlayer player, boolean refresh) {
		if (!FabricLoader.getInstance().isModLoaded("easyauth")
			|| !FabricLoader.getInstance().isModLoaded("luckperms")) {
			return true;
		}
		return LuckPermsContext.allowed(player, refresh);
	}

	private static final class LuckPermsContext {
		private static final Access ACCESS = resolve();

		private record Access(Method provider, Method contextManager, Method refresh, Method context, Method values) {}

		private static Access resolve() {
			try {
				Class<?> provider = Class.forName("net.luckperms.api.LuckPermsProvider");
				Class<?> api = Class.forName("net.luckperms.api.LuckPerms");
				Class<?> manager = Class.forName("net.luckperms.api.context.ContextManager");
				Class<?> context = Class.forName("net.luckperms.api.context.ContextSet");
				return new Access(provider.getMethod("get"), api.getMethod("getContextManager"),
					manager.getMethod("signalContextUpdate", Object.class), manager.getMethod("getContext", Object.class),
					context.getMethod("getValues", String.class));
			} catch (ReflectiveOperationException | LinkageError exception) {
				TChestMail.LOGGER.error("Unable to initialize EasyAuth context integration; access denied", exception);
				return null;
			}
		}

		private static boolean allowed(ServerPlayer player, boolean refresh) {
			if (ACCESS == null) {
				return false;
			}
			try {
				Object api = ACCESS.provider().invoke(null);
				Object manager = ACCESS.contextManager().invoke(api);
				if (refresh) ACCESS.refresh().invoke(manager, player);
				Object context = ACCESS.context().invoke(manager, player);
				return Set.of("true").equals(ACCESS.values().invoke(context, "easyauth:authenticated"));
			} catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
				return false;
			}
		}
	}
}
