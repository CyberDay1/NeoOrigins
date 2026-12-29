package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import com.cyberday1.neoorigins.service.MobOriginDraftJson;
import com.cyberday1.neoorigins.service.OriginDraftJson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The creator draft survives a close for the session, and starts over once saved. */
class KeptDraftTest {

    private static KeptDraft<OriginDraft> store() {
        return new KeptDraft<>(OriginDraft::new, OriginDraftJson::toJson);
    }

    @Test
    void reopeningRestoresTheWork() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        d.name = "Half-made";

        assertSame(d, kept.open());
        assertEquals("Half-made", kept.open().name);
    }

    @Test
    void aConfirmedSaveStartsTheNextOpenClean() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        d.name = "Done";
        kept.saveSent(d);
        kept.result(true);

        OriginDraft next = kept.open();
        assertNotSame(d, next);
        assertEquals("", next.name);
    }

    @Test
    void editsAfterTheSaveAreKept() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        d.name = "Done";
        kept.saveSent(d);
        kept.result(true);
        d.description = "one more tweak";

        assertSame(d, kept.open());
    }

    @Test
    void aSecondClickCannotReplaceTheOutstandingSnapshotInEitherReplyOrder() {
        for (boolean first : new boolean[]{true, false}) {
            var kept = store();
            var draft = kept.open();
            draft.name = "A";
            kept.saveSent(draft);
            draft.name = "AB";
            kept.saveSent(draft);
            kept.result(first);
            kept.result(!first);
            assertSame(draft, kept.open());
            assertEquals("AB", kept.open().name);
        }
    }

    @Test
    void onlyOneSaveApplyOrEggRequestCanBeInFlightAcrossBothEditors() {
        ClientCreatorState.endSession();
        try {
            var sent = new java.util.ArrayList<String>();
            var origins = ClientCreatorState.originDraft();
            var mobs = ClientCreatorState.mobDraft();
            var a = origins.open();
            var b = mobs.open();
            a.name = "A";
            b.name = "Wolf";
            ClientCreatorState.submit(origins, a, () -> sent.add("A"));
            a.name = "AB";
            ClientCreatorState.clear(); // closing and reopening the other editor
            ClientCreatorState.submit(origins, a, () -> sent.add("AB"));
            ClientCreatorState.submit(mobs, b, () -> sent.add("Wolf"));
            ClientCreatorState.submit(() -> sent.add("Apply"));
            assertEquals(java.util.List.of("A"), sent);
            ClientCreatorState.setResult(true, "A saved");
            assertSame(a, origins.open());
            assertSame(b, mobs.open());
            ClientCreatorState.submit(origins, a, () -> sent.add("AB"));
            ClientCreatorState.setResult(false, "Rate limited");
            ClientCreatorState.submit(() -> sent.add("Apply"));
            ClientCreatorState.submit(mobs, b, () -> sent.add("Wolf"));
            ClientCreatorState.setResult(true, "Applied");
            assertSame(a, origins.open());
            assertSame(b, mobs.open());
            ClientCreatorState.submit(mobs, b, () -> sent.add("Wolf"));
            ClientCreatorState.setResult(true, "Mob saved");
            assertNotSame(b, mobs.open());
            assertEquals("AB", origins.open().name);
            assertEquals(java.util.List.of("A", "AB", "Apply", "Wolf"), sent);
        } finally {
            ClientCreatorState.endSession();
        }
    }

    @Test
    void aRejectedSaveKeepsTheDraft() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        kept.saveSent(d);
        kept.result(false);

        assertSame(d, kept.open());
    }

    @Test
    void aResultWithNoSavePendingChangesNothing() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        kept.result(true); // an Apply

        assertSame(d, kept.open());
    }

    @Test
    void aSaveOfSomeOtherDraftIsIgnored() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        OriginDraft other = new OriginDraft();
        kept.saveSent(other);
        kept.result(true);

        assertSame(d, kept.open());
    }

    @Test
    void anUnserialisableDraftCountsAsUnsaved() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        kept.saveSent(d);
        kept.result(true);
        d.powers.add(new OriginDraft.PowerDraft(null, "neoorigins:flight")); // no id yet

        assertSame(d, kept.open());
    }

    @Test
    void disconnectForgetsTheDraft() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        kept.clear();

        assertNotSame(d, kept.open());
    }

    @Test
    void renewReplacesTheKeptDraftAndForgetsItsSave() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        d.name = "Old";
        kept.saveSent(d);

        OriginDraft fresh = kept.renew(d);
        kept.result(true); // the old draft's save lands after New
        assertNotSame(d, fresh);
        assertSame(fresh, kept.open());
    }

    @Test
    void renewOfSomeOtherDraftLeavesTheKeptOne() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        kept.renew(new OriginDraft());
        assertSame(d, kept.open());
    }

    @Test
    void onlyAnUntouchedOrSavedDraftIsDiscardable() {
        KeptDraft<OriginDraft> kept = store();
        OriginDraft d = kept.open();
        assertTrue(kept.discardable(d));

        d.name = "Work";
        assertFalse(kept.discardable(d));
        kept.saveSent(d);
        assertFalse(kept.discardable(d), "not until the server confirms");
        kept.result(true);
        assertTrue(kept.discardable(d));

        d.powers.add(new OriginDraft.PowerDraft(null, "neoorigins:flight"));
        assertFalse(kept.discardable(d), "unserialisable counts as work");
    }

    @Test
    void theMobCreatorDraftIsKeptTheSameWay() {
        KeptDraft<MobOriginDraft> kept = new KeptDraft<>(MobOriginDraft::new, MobOriginDraftJson::toJson);
        MobOriginDraft d = kept.open();
        assertSame(d, kept.open());
        kept.saveSent(d);
        kept.result(true);
        assertNotSame(d, kept.open());
    }

    @Test
    void theSessionStoresAreWiredToResultsAndDisconnect() {
        ClientCreatorState.endSession();
        OriginDraft d = ClientCreatorState.originDraft().open();
        assertSame(d, ClientCreatorState.originDraft().open());

        ClientCreatorState.submit(ClientCreatorState.originDraft(), d, () -> {});
        ClientCreatorState.setResult(true, "Saved");
        assertNotSame(d, ClientCreatorState.originDraft().open());

        MobOriginDraft m = ClientCreatorState.mobDraft().open();
        ClientCreatorState.endSession();
        assertNotSame(m, ClientCreatorState.mobDraft().open());
        ClientCreatorState.endSession();
    }
}
