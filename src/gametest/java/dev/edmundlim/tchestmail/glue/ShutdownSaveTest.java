package dev.edmundlim.tchestmail.glue;

import dev.edmundlim.tchestmail.persistence.MailSavedData;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.storage.SavedDataStorage;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

public class ShutdownSaveTest {
	@GameTest
	public void shutdownWaitsForPreviouslyQueuedWrite(GameTestHelper helper) throws Exception {
		var server = helper.getLevel().getServer();
		var storage = server.overworld().getDataStorage();
		var data = storage.computeIfAbsent(MailSavedData.TYPE);
		storage.scheduleSave().join();

		// Hold the genuine storage write chain pending without blocking the shared I/O pool.
		var pending = SavedDataStorage.class.getDeclaredField("pendingWriteFuture");
		pending.setAccessible(true);
		var gate = new CompletableFuture<Void>();
		var prior = (CompletableFuture<?>) pending.get(storage);
		pending.set(storage, prior.thenCompose(ignored -> gate));
		data.setDirty();
		var queued = storage.scheduleSave();
		var done = new AtomicBoolean();
		var serverThread = Thread.currentThread();
		var release = Thread.ofVirtual().start(() -> {
			while (!done.get()) {
				if (serverThread.getState() == Thread.State.WAITING) {
					gate.complete(null);
					return;
				}
				LockSupport.parkNanos(1_000_000);
			}
		});
		try {
			helper.assertTrue(!queued.isDone() && !data.isDirty(), "Expected a pending write with clean data");
			new MenuSessions(server, data).stop();
			helper.assertTrue(queued.isDone(), "Shutdown returned while an earlier write was still pending");
			helper.succeed();
		} finally {
			done.set(true);
			gate.complete(null);
			release.join();
			queued.join();
		}
	}
}
