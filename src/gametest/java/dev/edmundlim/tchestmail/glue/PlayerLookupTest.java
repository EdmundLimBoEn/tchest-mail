package dev.edmundlim.tchestmail.glue;

import com.mojang.brigadier.CommandDispatcher;
import dev.edmundlim.tchestmail.model.MailState;
import dev.edmundlim.tchestmail.persistence.MailSavedData;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.UUID;

public class PlayerLookupTest {
	@GameTest
	public void nameResolutionAndConsecutiveSends(GameTestHelper helper) throws Exception {
		var server = helper.getLevel().getServer();
		var sender = helper.makeMockServerPlayerInLevel();
		try {
			var sessions = new MenuSessions(server, new MailSavedData());
			var state = sessions.state();
			var commands = new CommandDispatcher<CommandSourceStack>();
			MailCommands.register(commands, ignored -> sessions);
			TeamCommands.register(commands, ignored -> sessions);
			var source = sender.createCommandSourceStack();
			var originalMenu = sender.containerMenu;
			sessions.join(sender);
			helper.assertTrue(sender.getUUID().equals(state.knownPlayer(sender.getGameProfile().name())),
					"JOIN must remember the player's current name");

			// The joined-name index represents offline players recorded at JOIN.
			var first = UUID.randomUUID();
			var second = UUID.randomUUID();
			state.recordPlayer(first, "OldName");
			state.recordPlayer(first, "NewName");
			state.recordPlayer(second, "OtherPlayer");
			state.recordPlayer(UUID.randomUUID(), sender.getGameProfile().name());

			helper.assertTrue(commands.execute("mail send NeverJoined", source) == 0, "Unknown name must fail immediately");
			helper.assertTrue(commands.execute("mail send OldName", source) == 0, "Old name must not resolve after rename");
			helper.assertTrue(commands.execute("mail send " + sender.getGameProfile().name(), source) == 0,
					"Live identity must take precedence over stale joined-name mapping and reject self-send");
			helper.assertTrue(state.drafts().isEmpty() && sender.containerMenu == originalMenu, "Rejected send opened a draft");

			helper.assertTrue(commands.execute("tchest create Team", source) == 1, "Group creation failed");
			var team = state.group("Team");
			helper.assertTrue(commands.execute("tchest invite NeverJoined Team", source) == 0 && state.invites().isEmpty(),
					"Unknown name must not create an invite");
			helper.assertTrue(commands.execute("tchest invite NewName Team", source) == 1, "Offline invite failed");
			helper.assertTrue(state.accept(first, team.id(), System.currentTimeMillis()) ==
					MailState.Result.OK, "Invite targeted the wrong UUID");
			helper.assertTrue(commands.execute("tchest kick NewName Team", source) == 1 && !team.members().contains(first),
					"Offline kick failed");

			// Each command resolves and opens its own recipient before the next command can run.
			helper.assertTrue(commands.execute("mail send newname", source) == 1, "Known offline recipient did not resolve");
			var firstMenu = (ManagedChestMenu) sender.containerMenu;
			helper.assertTrue(state.drafts().size() == 1 && state.drafts().iterator().next().recipient().equals(first),
					"First draft has the wrong recipient");
			firstMenu.getContainer().setItem(0, new ItemStack(Items.DIAMOND, 3));
			helper.assertTrue(commands.execute("mail send OtherPlayer", source) == 1, "Second offline recipient did not resolve");
			var secondMenu = (ManagedChestMenu) sender.containerMenu;
			helper.assertTrue(secondMenu != firstMenu && state.drafts().size() == 1
					&& state.drafts().iterator().next().recipient().equals(second), "Newest draft targets the wrong UUID");
			helper.assertTrue(commands.execute("mail send NeverJoined", source) == 0 && sender.containerMenu == secondMenu,
					"Unknown recipient replaced the open draft");
			secondMenu.getContainer().setItem(0, new ItemStack(Items.EMERALD, 5));
			sender.closeContainer();
			assertMailbox(helper, state.inbox(first).entries(), new ItemStack(Items.DIAMOND, 3));
			assertMailbox(helper, state.inbox(second).entries(), new ItemStack(Items.EMERALD, 5));
			helper.assertTrue(state.drafts().isEmpty(), "Drafts were not settled");
			helper.succeed();
		} finally {
			sender.closeContainer();
			server.getPlayerList().remove(sender);
		}
	}

	private static void assertMailbox(GameTestHelper helper, List<ItemStack> entries, ItemStack expected) {
		helper.assertTrue(entries.size() == 1 && ItemStack.matches(expected, entries.getFirst()), "Wrong recipient mailbox contents");
	}
}
