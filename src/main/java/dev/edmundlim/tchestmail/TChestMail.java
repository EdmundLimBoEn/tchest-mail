package dev.edmundlim.tchestmail;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TChestMail implements ModInitializer {
	public static final String MOD_ID = "tchestmail";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("TChest Mail scaffold loaded");
	}
}
