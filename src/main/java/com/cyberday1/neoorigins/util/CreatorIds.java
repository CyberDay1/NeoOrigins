package com.cyberday1.neoorigins.util;

import java.util.regex.Pattern;

/** Shared by the two editors and their server-side save validators. */
public final class CreatorIds {
    // CustomPackWriter resolves paths on disk. Exclude dots and empty segments
    // even when Minecraft accepts them in a resource identifier.
    private static final Pattern PATH = Pattern.compile("[a-z0-9_-]+(?:/[a-z0-9_-]+)*");
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");

    private CreatorIds() {}

    public static boolean isSafePath(String path) {
        return path != null && PATH.matcher(path).matches();
    }

    /** Callers handle trimming and splitting according to the editor field. */
    public static String pathError(String path) {
        if (path == null || path.isEmpty()) return "required";
        return isSafePath(path) ? null : "a-z 0-9 _ - / only";
    }

    /** Namespace used as a directory on disk, including on Windows. */
    public static boolean isSafeNamespace(String namespace) {
        return isNamespace(namespace) && !namespace.endsWith(".");
    }

    public static boolean isNamespace(String namespace) {
        return namespace != null && NAMESPACE.matcher(namespace).matches();
    }
}
