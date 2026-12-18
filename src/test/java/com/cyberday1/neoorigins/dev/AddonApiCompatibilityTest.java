package com.cyberday1.neoorigins.dev;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keep the symbols used by already-compiled addons on this Minecraft line.
 * Read class files directly so optional mods and client-only types need not load.
 * The baseline is frozen from 2.2.48. Never regenerate it from a failing build.
 */
class AddonApiCompatibilityTest {
    private static final String API = "com/cyberday1/neoorigins/api/";
    private static final int VISIBLE = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED;

    @Test
    void releasedApiRemainsLinkable() throws IOException {
        Path project = Path.of(System.getProperty("neoorigins.projectDir"));
        var expected = new TreeSet<>(Files.readAllLines(project.resolve("compat-golden/api-2.2.48.txt")));
        assertFalse(expected.isEmpty(), "Missing 2.2.48 addon API baseline");
        var actual = symbols(Path.of(System.getProperty("neoorigins.mainClasses")));
        var missing = new TreeSet<>(expected);
        missing.removeAll(actual);
        assertTrue(missing.isEmpty(), () -> "Removed or changed addon symbols:\n" + String.join("\n", missing));

        // New abstract methods would require existing addon implementations to change.
        var releasedTypes = new TreeSet<String>();
        for (var symbol : expected) releasedTypes.add(ownerOf(symbol));
        var newRequirements = actual.stream()
            .filter(s -> s.contains(" abstract method ") && !expected.contains(s))
            .filter(s -> releasedTypes.contains(ownerOf(s)))
            .toList();
        assertTrue(newRequirements.isEmpty(), () -> "New abstract requirements on released types: " + newRequirements);
    }

    private static String ownerOf(String symbol) {
        return symbol.substring(0, symbol.indexOf(' '));
    }

    static Set<String> symbols(Path classes) throws IOException {
        return symbols(classes, API);
    }

    static Set<String> symbols(Path classes, String prefix) throws IOException {
        var result = new TreeSet<String>();
        try (var files = Files.walk(classes.resolve(prefix))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                var type = new ClassNode();
                new ClassReader(Files.readAllBytes(file)).accept(type,
                    ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                if ((type.access & VISIBLE) == 0) continue;
                String owner = type.name.substring(prefix.length()) + " ";
                result.add(owner + flags(type.access) + ((type.access & Opcodes.ACC_INTERFACE) != 0
                    ? "interface " : "class ") + type.superName);
                for (String parent : type.interfaces) result.add(owner + "implements " + parent);
                for (var field : type.fields) {
                    if ((field.access & VISIBLE) != 0)
                        result.add(owner + flags(field.access) + "field " + field.name + " " + field.desc);
                }
                for (var method : type.methods) {
                    if ((method.access & VISIBLE) != 0)
                        result.add(owner + flags(method.access) + "method " + method.name + method.desc);
                }
            }
        }
        return result;
    }

    private static String flags(int access) {
        return ((access & Opcodes.ACC_PUBLIC) != 0 ? "public " : "protected ")
            + ((access & Opcodes.ACC_STATIC) != 0 ? "static " : "")
            + ((access & Opcodes.ACC_FINAL) != 0 ? "final " : "")
            + ((access & Opcodes.ACC_ABSTRACT) != 0 ? "abstract " : "");
    }

    /** Print a reference from a separately compiled release, never overwrite the fixture. */
    public static void main(String[] args) throws IOException {
        symbols(Path.of(args[0])).forEach(System.out::println);
    }
}
