package com.cyberday1.neoorigins.tools;

import java.io.IOException;

/** Standalone entry point. Keep Gradle's exception contract separate from terminal exit codes. */
public final class AddonScanner {
    private AddonScanner() {}

    public static void main(String[] args) {
        if (args.length == 0 || args.length > 2 || args[0].isBlank() || "--help".equals(args[0])) {
            System.out.println("Usage: java -jar NeoOrigins-Addon-Scanner.jar <mods folder, jar or zip> [version]");
            System.out.println("Default target 3.0.1. Read only. Exit 1 means review the dependency report.");
            if (args.length != 1 || !"--help".equals(args[0])) System.exit(2);
            return;
        }
        try {
            if (!AddonRangeCheck.run(args[0], args.length == 2 ? args[1] : "3.0.1")) System.exit(1);
        } catch (IOException | IllegalArgumentException error) {
            System.err.println("Unable to scan " + error.getMessage());
            System.exit(2);
        }
    }
}
