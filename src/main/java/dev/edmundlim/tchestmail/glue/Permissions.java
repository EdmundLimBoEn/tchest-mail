package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.TChestMail;
import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;

public final class Permissions {
	private Permissions() {}

	public static boolean admin(CommandSourceStack source) {
		return check(source, "tchestmail.admin",
			source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER));
	}

	public static boolean create(CommandSourceStack source) {
		return check(source, "tchestmail.create", source.isPlayer());
	}

	public static boolean mail(CommandSourceStack source) {
		return check(source, "tchestmail.mail", source.isPlayer());
	}

	private static boolean check(CommandSourceStack source, String node, boolean fallback) {
		if (!FabricLoader.getInstance().isModLoaded("fabric-permissions-api-v0")) {
			return fallback;
		}
		return FabricPermissions.check(source, node, fallback);
	}

	private static final class FabricPermissions {
		private static final Method CHECK = resolve();

		private static Method resolve() {
			try {
				return Class.forName("me.lucko.fabric.api.permissions.v0.Permissions")
					.getMethod("check", CommandSourceStack.class, String.class, boolean.class);
			} catch (ReflectiveOperationException | LinkageError exception) {
				TChestMail.LOGGER.error("Unable to initialize optional permissions API; access denied", exception);
				return null;
			}
		}

		private static boolean check(CommandSourceStack source, String node, boolean fallback) {
			if (CHECK == null) {
				return false;
			}
			try {
				return Boolean.TRUE.equals(CHECK.invoke(null, source, node, fallback));
			} catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
				return false;
			}
		}
	}
}
