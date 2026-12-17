package com.cyberday1.neoorigins.tools;

import com.electronwill.nightconfig.core.UnmodifiableConfig;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/** Placement applies to the whole archive, even when it declares multiple mod IDs. */
record AddonPlacement(String label, String reason) {
    static final String MOVE = "CAN MOVE to config/originpacks/";
    static final String KEEP = "KEEP in mods/";
    static final String REVIEW = "REVIEW before moving";

    // Match loader paths at the archive root. Exclude the distinct singular
    // Origins-NeoForge layout, which looks like nested legacy origin definitions.
    private static final Pattern DATA = Pattern.compile(
        "data/(?:[a-z0-9_.-]+/(?:powers|origin_layers|global_powers|neoorigins/(?:morphs|entity_groups)"
        + "|origins/(?:origins|powers|origin_layers|mob_origins|classic_origins)"
        + ")|(?!neoorigins/)[a-z0-9_.-]+/origins)/[a-z0-9_./-]+\\.json");
    private static final Pattern SINGULAR = Pattern.compile("data/[^/]+/origins/(origin|power|layer)/.+");
    private static final Pattern CODE = Pattern.compile(
        ".*\\.(?:class|jar|dll|so|dylib|js|accesswidener)|.*mixins?\\.json"
        + "|meta-inf/(?:services/.*|jarjar/.*|coremods\\.json|accesstransformer\\.cfg)");

    static AddonPlacement inspect(ZipFile jar, UnmodifiableConfig config, List<AddonRangeCheck.Result> ranges,
                                  Set<String> owners, String otherDependency) {
        boolean data = false;
        boolean singular = false;
        String code = null;
        var entries = jar.entries();
        while (entries.hasMoreElements()) {
            var entry = entries.nextElement();
            if (entry.isDirectory()) continue;
            String path = entry.getName();
            if (path.startsWith("data/") && path.endsWith(".json")) {
                if (SINGULAR.matcher(path).matches()) singular = true;
                else if (!data && DATA.matcher(path).matches()) data = true;
            }
            if (code == null && CODE.matcher(path.toLowerCase(Locale.ROOT)).matches()) {
                code = path.length() > 100 ? path.substring(path.lastIndexOf('/') + 1) : path;
            }
            if (code != null && (data || singular || !ranges.isEmpty())) break;
        }
        if (owners.contains("neoorigins")) return new AddonPlacement(KEEP, "NeoOrigins supplies the importer itself");
        if (!data && !singular && ranges.isEmpty()) return null;
        if (code != null) return new AddonPlacement(config == null ? REVIEW : KEEP, "requires loader support for " + code);
        if (config != null && (config.contains("mixins") || config.contains("accessTransformers"))) {
            return new AddonPlacement(KEEP, "declares loader hooks");
        }
        if (singular) return new AddonPlacement(REVIEW, "singular fallback paths, verify power shapes and layer references");
        if (!data) return new AddonPlacement(REVIEW, "no recognized Origins data at the archive root");
        if (!jar.getName().endsWith(".jar") && !jar.getName().endsWith(".zip")) {
            return new AddonPlacement(REVIEW, "the importer expects a lowercase .jar or .zip extension");
        }
        if (config != null && owners.isEmpty()) return new AddonPlacement(REVIEW, "no mod IDs in NeoForge metadata");
        if (config != null && !"lowcodefml".equals(config.getOrElse("modLoader", "lowcodefml"))) {
            return new AddonPlacement(REVIEW, "check the declared mod loader before moving");
        }
        if (jar.getEntry("fabric.mod.json") != null || jar.getEntry("quilt.mod.json") != null
                || jar.getEntry("META-INF/mods.toml") != null) {
            return new AddonPlacement(REVIEW, "another loader's metadata needs inspection");
        }
        if (otherDependency != null) return new AddonPlacement(REVIEW, "also requires " + otherDependency);
        for (var range : ranges) {
            if (!range.type().equalsIgnoreCase("required") && !range.type().equalsIgnoreCase("optional")) {
                return new AddonPlacement(REVIEW, "check the " + range.type() + " declaration");
            }
        }
        return new AddonPlacement(MOVE, "recognized pack data, no loader code detected");
    }

    AddonPlacement withDependents(Set<String> owners, Map<String, String> requiredBy) {
        if (label.equals(MOVE)) {
            for (String id : owners) {
                if (requiredBy.containsKey(id)) {
                    return new AddonPlacement(KEEP, requiredBy.get(id) + " requires mod ID " + id);
                }
            }
        }
        return this;
    }
}
