package com.cyberday1.neoorigins.compat;

/** Fingerprint shared with the offline scanner. Only the published 1.0.1 counter is repairable. */
public final class ClassesExCounter {
    public static final String NAMESPACE = "origins_classes_ex";
    public static final String PATH = "origins/powers/kill_count_two.json";
    public static final String ARCHIVE_PATH = "data/" + NAMESPACE + "/" + PATH;
    public static final int LIMIT = 256;
    private static final String BROKEN = """
        {
          "type": "neoorigins:variable",
          "start": 0,
          "min": 0,
          "max": 1000
          "hidden": true
        }""";

    private ClassesExCounter() {}

    /** Returns the corrected document or null. Leave fixed copies and user overrides alone. */
    public static String repair(String text) {
        if (text.length() >= LIMIT || !BROKEN.equals(text.strip().replace("\r\n", "\n"))) return null;
        return BROKEN.replace("1000\n", "1000,\n");
    }
}
