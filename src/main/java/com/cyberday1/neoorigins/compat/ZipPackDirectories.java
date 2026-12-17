package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.mixin.FilePackResourcesAccessor;
import com.cyberday1.neoorigins.mixin.SharedZipFileAccessAccessor;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;

import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipFile;

/**
 * Vanilla walks the entire archive even for a missing data folder. Remember only
 * top-level folders and the registry or origin folders under tags/ and origins/
 * on the currently open handle. Positive hits still use
 * vanilla listing, including its path validation, suppliers and encounter order.
 */
final class ZipPackDirectories {
    private final FilePackResourcesAccessor pack;
    private volatile Index index;

    private ZipPackDirectories(FilePackResourcesAccessor pack) {
        this.pack = pack;
    }

    static ZipPackDirectories forPack(PackResources resources) {
        // Custom and composite packs can synthesize entries absent from the archive.
        if (resources.getClass() == FilePackResources.class && resources instanceof FilePackResourcesAccessor zip) {
            return new ZipPackDirectories(zip);
        }
        return null;
    }

    boolean mayContain(String namespace, String path) {
        if (path.isEmpty() || !(pack.neoorigins$zipAccess() instanceof SharedZipFileAccessAccessor access)) {
            return true;
        }
        ZipFile zip = access.neoorigins$openZip();
        if (zip == null) return true;
        Index current = index;
        if (current == null || current.zip != zip) current = load(zip);
        return current.mayContain(namespace, path);
    }

    private synchronized Index load(ZipFile zip) {
        if (index == null || index.zip != zip) index = Index.scan(zip, pack.neoorigins$zipPrefix());
        return index;
    }

    record Index(ZipFile zip, Set<String> directories) {
        static Index scan(ZipFile zip, String prefix) {
            String root = prefix.isEmpty() ? "data/" : prefix + "/data/";
            Set<String> dirs = new HashSet<>();
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (!name.startsWith(root)) continue;
                int ns = name.indexOf('/', root.length());
                if (ns < 0) continue;
                int end = name.indexOf('/', ns + 1);
                if (end < 0) continue;
                dirs.add(name.substring(root.length(), end));
                // TagLoader asks for each registry separately. An item tag alone should
                // not trigger a full archive walk for every other registry. Keep parent
                // listings and both historical spellings independent.
                if (hasSubfolders(name, ns + 1)) {
                    int child = name.indexOf('/', end + 1);
                    if (child >= 0) dirs.add(name.substring(root.length(), child));
                }
            }
            return new Index(zip, Set.copyOf(dirs));
        }

        private static boolean hasSubfolders(String path, int start) {
            return path.startsWith("tags/", start) || path.startsWith("origins/", start);
        }

        boolean mayContain(String namespace, String path) {
            int slash = path.indexOf('/');
            if (hasSubfolders(path, 0)) slash = path.indexOf('/', slash + 1);
            String dir = slash < 0 ? path : path.substring(0, slash);
            return directories.contains(namespace + "/" + dir);
        }
    }
}
