package com.codespace.android;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phase 26: builds a COMPLETE, read-only rename plan before anything is approved or written.
 * No Android dependency, so it runs unchanged in tests/java/WorkspaceTransactionHarness.java.
 *
 * LIMITATION (also returned to callers as {@link #NOTE}): this is a plain-text rename that
 * matches whole identifiers. It is NOT language-aware. It also renames same-named identifiers
 * on unrelated types, words inside comments and strings, and keys in data files.
 */
public final class WorkspaceRenamePlanner {
    private WorkspaceRenamePlanner() {}

    public static final int MAX_FILES_CHANGED = 200;
    public static final long MAX_SCAN_BYTES = 32L * 1024L * 1024L;

    public static final String NOTE =
            "Text-based rename (identifier boundaries only), not language-aware: same-named identifiers on unrelated "
                    + "types, comments, strings and data keys are renamed too. Generated lockfiles and *.min.* files are "
                    + "never scanned. Review the diff.";

    private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*$");

    private static final Set<String> SUPPORTED = new HashSet<String>(Arrays.asList(
            "js", "jsx", "ts", "tsx", "mjs", "cjs", "py", "java", "kt", "go", "rs", "php", "html", "css", "scss",
            "json", "md", "yml", "yaml", "toml", "xml", "sh", "bat", "ps1", "sql", "dart", "swift", "c", "h", "cpp", "hpp"));

    private static final Set<String> GENERATED = new HashSet<String>(Arrays.asList(
            "package-lock.json", "npm-shrinkwrap.json", "pnpm-lock.yaml", "yarn.lock"));

    /** One workspace inventory row. */
    public static final class Entry {
        public final String path;
        public final boolean directory;
        public final long size;

        public Entry(String path, boolean directory, long size) {
            this.path = path;
            this.directory = directory;
            this.size = size;
        }
    }

    public static final class Plan {
        public final List<WorkspaceTransaction.Item> items = new ArrayList<WorkspaceTransaction.Item>();
        /** Replacement count per item (parallel to items). */
        public final List<Integer> counts = new ArrayList<Integer>();
        public final List<String> generatedExcluded = new ArrayList<String>();
        public int totalReplacements = 0;
    }

    /** Matches the symbol only when it is not part of a longer identifier ('$' counts as an identifier character). */
    public static Pattern symbolPattern(String symbol) {
        return Pattern.compile("(?<![A-Za-z0-9_$])" + Pattern.quote(symbol) + "(?![A-Za-z0-9_$])");
    }

    public static void requireIdentifier(String value, String message) {
        if (value == null || value.length() > 128 || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException(message);
        }
    }

    /**
     * @param inventoryTruncated true when the workspace walk hit a file-count, depth or unreadable-folder limit
     * @throws IllegalArgumentException for invalid names or an over-large plan
     * @throws IllegalStateException    for any incomplete or unsafe scan (nothing has been written at this point)
     */
    public static Plan build(String symbol, String newName, List<Entry> inventory, boolean inventoryTruncated, WorkspaceTransaction.Io io) {
        requireIdentifier(symbol, "Invalid symbol name");
        requireIdentifier(newName, "Invalid replacement name");
        if (symbol.equals(newName)) throw new IllegalArgumentException("The new name is identical to the current name");
        if (inventoryTruncated) {
            throw new IllegalStateException("Workspace scan is incomplete (file-count, folder-depth or unreadable-folder limit reached). Rename refused; nothing was changed.");
        }
        Pattern re = symbolPattern(symbol);
        String replacement = Matcher.quoteReplacement(newName);
        Plan plan = new Plan();
        List<String> blocked = new ArrayList<String>();
        long scanned = 0;
        for (Entry entry : inventory) {
            if (entry.directory) continue;
            String rel = WorkspaceTransaction.normalizeRelative(entry.path);
            if (WorkspaceTransaction.isGitInternal(rel)) continue;
            String name = rel.substring(rel.lastIndexOf('/') + 1);
            int dot = name.lastIndexOf('.');
            String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (!SUPPORTED.contains(ext)) continue;
            if (GENERATED.contains(name) || name.contains(".min.")) {
                plan.generatedExcluded.add(rel);
                continue;
            }
            if (entry.size > WorkspaceTransaction.MAX_FILE_BYTES) {
                blocked.add(rel + " (larger than 1 MB)");
                continue;
            }
            scanned += entry.size;
            if (scanned > MAX_SCAN_BYTES) {
                throw new IllegalStateException("Workspace exceeds the 32 MB rename scan limit. Rename refused; nothing was changed.");
            }
            byte[] bytes;
            try {
                bytes = io.read(rel, WorkspaceTransaction.MAX_FILE_BYTES);
            } catch (IOException e) {
                bytes = null;
            }
            if (bytes == null) {
                blocked.add(rel + " (could not be read)");
                continue;
            }
            String text = WorkspaceTransaction.decodeStrictUtf8(bytes);
            if (text == null) {
                blocked.add(rel + " (not valid UTF-8 text)");
                continue;
            }
            Matcher m = re.matcher(text);
            int n = 0;
            while (m.find()) n++;
            if (n == 0) continue;
            String updated = re.matcher(text).replaceAll(replacement);
            plan.items.add(new WorkspaceTransaction.Item(rel, bytes, WorkspaceTransaction.encodeUtf8Strict(updated)));
            plan.counts.add(n);
            plan.totalReplacements += n;
        }
        if (!blocked.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(5, blocked.size()); i++) {
                if (i > 0) sb.append("; ");
                sb.append(blocked.get(i));
            }
            throw new IllegalStateException("Workspace scan is incomplete: " + blocked.size()
                    + " file(s) could not be scanned safely (" + sb + "). Rename refused; nothing was changed.");
        }
        if (plan.items.size() > MAX_FILES_CHANGED) {
            throw new IllegalArgumentException("Rename would change " + plan.items.size() + " files; the limit is "
                    + MAX_FILES_CHANGED + ". Nothing was changed.");
        }
        return plan;
    }
}
