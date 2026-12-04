package dev.edmundlim.tchestmail;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;

public final class TestBootstrap {
	private static HolderLookup.Provider registries;
	private TestBootstrap() {}

	public static synchronized HolderLookup.Provider registries() {
		if (registries == null) {
			SharedConstants.tryDetectVersion();
			Bootstrap.bootStrap();
			registries = VanillaRegistries.createWorldLookup();
			BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries)
					.forEach(DataComponentInitializers.PendingComponents::apply);
		}
		return registries;
	}
}
