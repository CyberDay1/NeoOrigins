package com.cyberday1.neoorigins.rig;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

class RealDatapackIsolationTest {
    @Test
    void editsToOneLoadCannotLeakIntoTheNext() {
        var first = RealDatapack.shipped("powers");
        var key = first.keySet().iterator().next();
        var value = first.get(key).getAsJsonObject();
        var original = value.deepCopy();
        value.addProperty("type", "test:changed");
        first.clear();

        var next = RealDatapack.shipped("powers").get(key);
        assertNotSame(value, next);
        assertEquals(original, next);
    }
}
