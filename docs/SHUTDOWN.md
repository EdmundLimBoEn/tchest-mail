# Shutdown save ordering

Minecraft 26.3's `SavedDataStorage.scheduleSave()` clears dirty flags when collecting
snapshots; when no dirty tags exist it returns an already completed future rather
than the existing pending write. `saveAndJoin()` simply joins the result of
`scheduleSave()`.

The review reproduced the race by holding a queued storage write open, closing the
last managed menu on the previous tick and invoking shutdown with no other dirty
data. Previously the final flush returned before the earlier write completed.
`MenuSessions.stop()` now closes sessions, marks the state dirty and invokes
`saveAndJoin()`. With a dirty snapshot, vanilla appends the new write via
`pendingWriteFuture.thenCompose(...)`, so the join cannot finish until both writes
complete. The snapshot also includes any remaining draft/cursor settlement.

The Fabric GameTest `ShutdownSaveTest.shutdownWaitsForPreviouslyQueuedWrite`
holds the real storage chain behind a controlled future and schedules a save to
make the data clean again. It releases the gate only once the shutdown thread
waits, and checks the earlier write has completed when shutdown returns.
