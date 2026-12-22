package com.cyberday1.neoorigins.tools;

import java.io.IOException;

/** Standalone entry point. Keep Gradle's exception contract separate from terminal exit codes. */
public final class AddonScanner {
    private AddonScanner() {}

    public static void main(String[] args) {
        // A direct classpath run has no JAR manifest.
        String target = java.util.Objects.requireNonNullElse(
            AddonScanner.class.getPackage().getImplementationVersion(), "3.0.2");
        if (args.length == 0 || args.length > 2 || args[0].isBlank() || "--help".equals(args[0])) {
            System.out.println("Usage: java -jar NeoOrigins-Addon-Scanner.jar <mods folder, jar or zip> [version]");
            System.out.println("Default target " + target + ". Read only. Exit 1 means review the dependency report.");
            if (args.length != 1 || !"--help".equals(args[0])) System.exit(2);
            return;
        }
        try {
            if (!AddonRangeCheck.run(args[0], args.length == 2 ? args[1] : target)) System.exit(1);
        } catch (IOException | IllegalArgumentException error) {
            System.err.println("Unable to scan " + error.getMessage());
            System.exit(2);
        }
    }
}
