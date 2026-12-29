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
    /** Snapshot of the only outstanding Save. Later edits must not replace it. */
    private String sent;
    /** Snapshot the server last confirmed saved. */
    private String saved;

    public KeptDraft(Supplier<D> fresh, Function<D, String> snapshot) {
        this.fresh = fresh;
        this.snapshot = snapshot;
    }

    /** The kept draft, or a fresh one when there is none or it is saved and unchanged. */
    public D open() {
        if (draft == null || (sent == null && saved != null && saved.equals(snap(draft)))) {
            draft = fresh.get();
            saved = null;
        }
        return draft;
    }

    /** True when dropping {@code d} loses nothing: it matches a fresh draft, or the last confirmed save. */
    public boolean discardable(D d) {
        String s = snap(d);
        return s != null && (s.equals(snap(fresh.get())) || (d == draft && s.equals(saved)));
    }

    /** New: a fresh draft in place of {@code current}, kept if {@code current} was the kept one. */
    public D renew(D current) {
        D d = fresh.get();
        if (current == draft) {
            draft = d;
            sent = null;
            saved = null;
        }
        return d;
    }

    /** The screen is sending {@code d} to the server to be saved. */
    public void saveSent(D d) {
        if (sent == null && d != null && d == draft) sent = snap(d);
    }

    /** Result for the pending Save, if its draft still exists. */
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
