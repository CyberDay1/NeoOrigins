package com.cyberday1.neoorigins.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CreatorIdsTest {
    @Test
    void nestedIdsWorkInBothEditorsAndOnSave() {
        for (String id : List.of("a", "wolf_2/dusk-form", "one/two/3")) {
            assertNull(CreatorIds.pathError(id));
            assertTrue(CreatorIds.isSafePath(id));
        }
    }

    @Test
    void invalidPathsKeepTheirInlineReason() {
        assertEquals("required", CreatorIds.pathError(""));
        assertFalse(CreatorIds.isSafePath(""));
        for (String id : List.of("/a", "a/", "a//b", "../a", "a/../b", "a.b", "a:b", "a\\b", "A", " a")) {
            assertEquals("a-z 0-9 _ - / only", CreatorIds.pathError(id));
            assertFalse(CreatorIds.isSafePath(id));
        }
    }

    @Test
    void namespaceAndPathHaveDifferentGrammars() {
        assertTrue(CreatorIds.isNamespace("pack.name-1_v2"));
        assertFalse(CreatorIds.isNamespace("a/b"));
        assertFalse(CreatorIds.isNamespace(""));
    }
}
