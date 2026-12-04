package dev.edmundlim.tchestmail.persistence;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.nio.file.Files;
import java.util.UUID;

public class OrphanDraftTest {
	@GameTest
	public void orphanDraftSettlesExactlyOnce(GameTestHelper helper) throws Exception {
		var directory = Files.createTempDirectory("tchestmail-orphan");
		var registries = helper.getLevel().registryAccess();
		var sender = UUID.randomUUID();
		var recipient = UUID.randomUUID();
		var stack = new ItemStack(Items.DIAMOND, 7);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("Orphan draft"));
		try (var storage = new SavedDataStorage(directory, null, registries)) {
			var saved = storage.computeIfAbsent(MailSavedData.TYPE);
			saved.state().beginDraft(sender, recipient).slots().set(12, stack.copy());
			storage.saveAndJoin();
		}
		for (int i = 0; i < 2; i++) {
			try (var storage = new SavedDataStorage(directory, null, registries)) {
				var saved = i == 0 ? MailSavedData.load(storage, directory) : storage.get(MailSavedData.TYPE);
				helper.assertTrue(saved != null && saved.state().drafts().isEmpty(), "Orphan draft was not cleared");
				var entries = saved.state().inbox(recipient).entries();
				helper.assertTrue(entries.size() == 1 && ItemStack.matches(stack, entries.getFirst()),
						"Recipient did not receive exactly one original stack");
				storage.saveAndJoin();
			}
		}
		helper.succeed();
	}
}
