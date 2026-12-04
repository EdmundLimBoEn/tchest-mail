package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.TestBootstrap;
import dev.edmundlim.tchestmail.persistence.BindingSavedData;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoundBlocksTest {
	private static final Identifier BARREL = Identifier.withDefaultNamespace("barrel");
	private static final Identifier CHEST = Identifier.withDefaultNamespace("chest");
	private static final Identifier ENDER_CHEST = Identifier.withDefaultNamespace("ender_chest");
	private static final Identifier STONE = Identifier.withDefaultNamespace("stone");
	private static final BlockPos POS = new BlockPos(2, 70, 4);

	@BeforeAll
	static void bootstrap() {
		TestBootstrap.registries();
	}

	private static final class Click {
		final BindingSavedData data = new BindingSavedData();
		final GlobalPos location = GlobalPos.of(Level.OVERWORLD, POS);
		final List<Component> feedback = new ArrayList<>();
		int opens;
		Component denial;
		boolean spectator, secondaryUse;
		ItemStack main = ItemStack.EMPTY, off = ItemStack.EMPTY;

		Click() {
			assertTrue(data.bind(location, BARREL, UUID.randomUUID()));
		}

		InteractionResult use(Identifier block, InteractionHand hand) {
			return BoundBlocks.interact(block, data.resolve(location, block, id -> true), hand,
				spectator, secondaryUse, main, off, () -> denial,
				() -> { opens++; return true; }, feedback::add);
		}
	}

	@Test
	void mainHandOpensExactlyOnceAndOffHandCannotOpenEitherMenu() {
		Click click = new Click();
		click.main = new ItemStack(Items.SNOWBALL);
		assertSame(InteractionResult.SUCCESS_SERVER, click.use(BARREL, InteractionHand.MAIN_HAND));
		assertSame(InteractionResult.FAIL, click.use(BARREL, InteractionHand.OFF_HAND));
		assertEquals(1, click.opens);
		assertTrue(click.feedback.isEmpty());
	}

	@Test
	void accessDeniedAndSpectatorsCannotOpenOrSneakPlaceWithEitherHand() {
		Click click = new Click();
		click.denial = Messages.AUTH_REQUIRED;
		for (InteractionHand hand : InteractionHand.values()) {
			assertSame(InteractionResult.FAIL, click.use(BARREL, hand));
			click.secondaryUse = true;
			click.off = new ItemStack(Items.STONE);
			assertSame(InteractionResult.FAIL, click.use(BARREL, hand));
		}
		assertEquals(List.of(Messages.AUTH_REQUIRED, Messages.AUTH_REQUIRED,
			Messages.AUTH_REQUIRED, Messages.AUTH_REQUIRED), click.feedback);
		click.denial = null;
		click.spectator = true;
		assertSame(InteractionResult.FAIL, click.use(BARREL, InteractionHand.MAIN_HAND));
		assertEquals(Messages.PERMISSION_DENIED, click.feedback.getLast());
		assertEquals(0, click.opens);
	}

	@Test
	void unrelatedAndEnderChestClicksPassThroughEvenWhenAccessDenied() {
		for (Identifier block : List.of(STONE, ENDER_CHEST, CHEST)) {
			Click click = new Click();
			click.denial = Messages.AUTH_REQUIRED;
			for (InteractionHand hand : InteractionHand.values())
				assertSame(InteractionResult.PASS, click.use(block, hand));
			assertEquals(0, click.opens);
			assertTrue(click.feedback.isEmpty());
		}
	}

	@Test
	void sneakingWithEitherHeldItemPreservesPlacementForBothHands() {
		Click click = new Click();
		click.secondaryUse = true;
		for (InteractionHand held : InteractionHand.values()) {
			click.main = held == InteractionHand.MAIN_HAND ? new ItemStack(Items.STONE) : ItemStack.EMPTY;
			click.off = held == InteractionHand.OFF_HAND ? new ItemStack(Items.STONE) : ItemStack.EMPTY;
			for (InteractionHand hand : InteractionHand.values())
				assertSame(InteractionResult.PASS, click.use(BARREL, hand));
		}
		assertEquals(0, click.opens);
		assertTrue(click.feedback.isEmpty());
		click.main = ItemStack.EMPTY;
		click.off = ItemStack.EMPTY;
		assertSame(InteractionResult.SUCCESS_SERVER, click.use(BARREL, InteractionHand.MAIN_HAND));
		assertEquals(1, click.opens);
	}

	@Test
	void entityRemovalInvalidatesBindingBeforeIdenticalBlockIsReplaced() {
		Click click = new Click();
		var old = new BarrelBlockEntity(POS, Blocks.BARREL.defaultBlockState());
		var replacement = new BarrelBlockEntity(POS, Blocks.BARREL.defaultBlockState());
		var otherDimension = GlobalPos.of(Level.NETHER, POS);
		assertTrue(click.data.bind(otherDimension, BARREL, UUID.randomUUID()));
		click.data.setDirty(false);
		BoundBlocks.blockEntityRemoved(click.data, Level.OVERWORLD, old);
		assertTrue(click.data.isDirty());
		assertEquals(old.getBlockPos(), replacement.getBlockPos());
		assertSame(InteractionResult.PASS, click.use(BARREL, InteractionHand.MAIN_HAND));
		assertEquals(0, click.opens);
		assertNotNull(click.data.resolve(otherDimension, BARREL, id -> true));
	}
}
