package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.NeoOrigins;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Writes logs/neoorigins-compat.log.
 * One line per attempted translation: [PASS], [FAIL], or [SKIP].
 * Opened at start of PowerDataManager.apply(), closed at end of OriginDataManager.apply().
 */
public final class CompatTranslationLog {

    private static PrintWriter writer;
    private static int passed;
    private static int failed;
    private static int skipped;
    private static CompatReport report;
    private static volatile CompatReport.Snapshot last = new CompatReport.Snapshot(
        "No completed datapack reload yet", java.util.List.of(), java.util.Map.of());

    public static String summary() { return last.summary(); }

    public static String outcome(ResourceLocation id, boolean registered) {
        return last.outcomes().getOrDefault(id, registered ? "registered" : "no registered definition");
    }

    public static void gated(ResourceLocation id, com.google.gson.JsonElement mods) {
        if (report != null) report.gated(id, mods.toString());
    }

    public static void note(String text) {
        if (report != null) report.note(text);
    }

    public static void hidden(ResourceLocation origin) {
        if (report != null) report.hidden(origin);
    }

    public static void missing(ResourceLocation origin, ResourceLocation power) {
        if (report != null) report.reference(origin, power);
    }

    public static void finish(java.util.Set<ResourceLocation> loaded) {
        if (report == null) return;
        var snapshot = report.finish(loaded, OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP);
        last = snapshot;
        if (writer != null) {
            writer.println("Final registration results");
            snapshot.lines().forEach(writer::println);
            writer.println("[FINAL] " + snapshot.summary());
        }
        close();
    }

    private CompatTranslationLog() {}

    public static void open() {
        if (writer != null) close(); // A previous reload may have stopped before origins applied.
        report = new CompatReport();
        passed = 0;
        failed = 0;
        skipped = 0;
        try {
            Path logsDir = FMLPaths.GAMEDIR.get().resolve("logs");
            Files.createDirectories(logsDir);
            Path logFile = logsDir.resolve("neoorigins-compat.log");
            writer = new PrintWriter(Files.newBufferedWriter(logFile, StandardCharsets.UTF_8));
            String ts = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            writer.println("NeoOrigins Compat Translation Log — " + ts);
            writer.println("---------------------------------------------------------");
            writer.flush();
        } catch (IOException e) {
            NeoOrigins.LOGGER.error("Failed to open neoorigins-compat.log", e);
            writer = null;
        }
    }

    public static void pass(ResourceLocation id, String detail) {
        if (report != null) report.pass(id);
        passed++;
        writeLine("[PASS] " + id + "  (" + detail + ")");
    }

    public static void fail(ResourceLocation id, String reason) {
        if (report != null) report.fail(id, reason);
        failed++;
        writeLine("[FAIL] " + id + "  (" + reason + ")");
        if (writer != null) writer.flush();
    }

    public static void skip(ResourceLocation id, String originType, String reason) {
        if (report != null) report.skip(id, originType + " " + reason);
        skipped++;
        writeLine("[SKIP] " + id + "  (" + originType + " — " + reason + ")");
    }

    public static void close() {
        report = null;
        if (writer == null) return;
        writer.println("---------------------------------------------------------");
        writer.println("Summary: " + passed + " passed, " + failed + " failed, " + skipped + " skipped");
        writer.flush();
        writer.close();
        writer = null;
    }

    private static void writeLine(String line) {
        if (writer != null) {
            writer.println(line);
            // Keep failures visible immediately. Batch routine entries until the next
            // checkpoint or close instead of issuing a filesystem write per power.
            if ((passed + failed + skipped) % 256 == 0) writer.flush();
        }
    }
}
