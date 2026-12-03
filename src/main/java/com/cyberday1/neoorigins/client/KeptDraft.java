package com.cyberday1.neoorigins.client;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A creator draft kept for the client session, so closing the creator loses no
 * work. A draft the server confirmed saved, and not edited since, is replaced on
 * the next open. Only the draft this store handed out is tracked: a screen
 * opened on any other draft never touches it.
 */
public final class KeptDraft<D> {

    private final Supplier<D> fresh;
    private final Function<D, String> snapshot;
    private D draft;
    /** Snapshot sent with the newest Save, until its result arrives. */
    private String sent;
    /** Snapshot the server last confirmed saved. */
    private String saved;

    public KeptDraft(Supplier<D> fresh, Function<D, String> snapshot) {
        this.fresh = fresh;
        this.snapshot = snapshot;
    }

    /** The kept draft, or a fresh one when there is none or it is saved and unchanged. */
    public D open() {
        if (draft == null || (saved != null && saved.equals(snap(draft)))) {
            draft = fresh.get();
            saved = null;
        }
        return draft;
    }

    /** The screen is sending {@code d} to the server to be saved. */
    public void saveSent(D d) {
        if (d != null && d == draft) sent = snap(d);
    }

    /** A creator Save/Apply result arrived; only a pending Save is affected. */
    public void result(boolean ok) {
        if (ok && sent != null) saved = sent;
        sent = null;
    }

    /** Forget everything (disconnect). */
    public void clear() {
        draft = null;
        sent = null;
        saved = null;
    }

    private String snap(D d) {
        try {
            return Objects.requireNonNull(snapshot.apply(d));
        } catch (RuntimeException e) {
            return null; // unserialisable counts as unsaved, so it is kept
        }
    }
}
