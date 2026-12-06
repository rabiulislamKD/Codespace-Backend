package com.codespace.android;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Phase 26: all-or-nothing multi-file text edits for the Android Local/SAF workspace.
 *
 * This class deliberately has NO Android dependency so the exact same code that protects the
 * app can be exercised on a plain JVM (see tests/java/WorkspaceTransactionHarness.java).
 *
 * Order of operations in {@link #execute}:
 *   1. validate the complete plan (nothing is written, nothing is asked yet);
 *   2. ask for native approval exactly once; denial or timeout throws before any write;
 *   3. re-read every target and refuse if any file changed while approval was pending;
 *   4. write file by file, reading each one back to verify it;
 *   5. on any failure restore every file whose write was started, in reverse order,
 *      verify each restore, and report every restore that failed.
 */
public final class WorkspaceTransaction {
    private WorkspaceTransaction() {}

    public static final int MAX_FILE_BYTES = 1_000_000;
    public static final int MAX_TOTAL_BYTES = 8_000_000;
    public static final int MAX_ITEMS = 200;

    private static final Set<String> BINARY_EXTENSIONS = new HashSet<String>(Arrays.asList(
            "png", "jpg", "jpeg", "gif", "webp", "pdf", "zip", "7z", "exe", "dll", "so", "apk", "mp3", "mp4", "bin"));

    /** Storage abstraction (app-private files, device folders or SAF documents). */
    public interface Io {
        /** File bytes, or null when the path is not a readable regular file or is larger than maxBytes. */
        byte[] read(String rel, int maxBytes) throws IOException;

        /** Normal write used for the requested change. */
        void write(String rel, byte[] data) throws IOException;

        /** Write used only to restore original content after a failure. */
        void restore(String rel, byte[] data) throws IOException;
    }

    /** Native approval gate. Must return false for denial AND for timeout. */
    public interface Approval {
        boolean request(String action, String summary);
    }

    public static final class Item {
        public final String path;
        public final byte[] original;
        public final byte[] updated;

        public Item(String path, byte[] original, byte[] updated) {
            this.path = path;
            this.original = original;
            this.updated = updated;
        }

        public boolean changed() {
            return !Arrays.equals(original, updated);
        }
    }

    public static final class Outcome {
        public final boolean ok;
        /** Number of files that were changed and verified. */
        public final int applied;
        /** Number of writes verified before the failure happened. */
        public final int completed;
        /** Number of writes that were started (includes the one that failed). */
        public final int attempted;
        public final boolean rolledBack;
        /** Paths whose restore failed or did not verify (parallel to rollbackErrors). */
        public final List<String> rollbackPaths;
        public final List<String> rollbackErrors;
        public final String error;

        Outcome(boolean ok, int applied, int completed, int attempted, boolean rolledBack, List<String> rollbackPaths, List<String> rollbackErrors, String error) {
            this.ok = ok;
            this.applied = applied;
            this.completed = completed;
            this.attempted = attempted;
            this.rolledBack = rolledBack;
            this.rollbackPaths = rollbackPaths;
            this.rollbackErrors = rollbackErrors;
            this.error = error;
        }
    }

    // ---------------------------------------------------------------- path helpers

    /** Lexically normalizes a workspace-relative path and rejects traversal / control characters. */
    public static String normalizeRelative(String raw) {
        if (raw == null) throw new IllegalArgumentException("Missing file path");
        String s = raw.trim();
        if (s.isEmpty()) throw new IllegalArgumentException("Missing file path");
        if (s.length() > 1024) throw new IllegalArgumentException("File path is too long");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) throw new IllegalArgumentException("Invalid character in file path");
        }
        if (s.indexOf('\\') >= 0) throw new IllegalArgumentException("Backslashes are not allowed in workspace paths");
        List<String> out = new ArrayList<String>();
        for (String seg : s.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) throw new IllegalArgumentException("Path traversal is not allowed: " + clip(s, 120));
            out.add(seg);
        }
        if (out.isEmpty()) throw new IllegalArgumentException("Missing file path");
        return join(out, "/");
    }

    public static boolean isGitInternal(String rel) {
        for (String seg : rel.split("/")) if (seg.equalsIgnoreCase(".git")) return true;
        return false;
    }

    public static boolean hasBinaryExtension(String rel) {
        int dot = rel.lastIndexOf('.');
        int slash = rel.lastIndexOf('/');
        if (dot < 0 || dot < slash) return false;
        return BINARY_EXTENSIONS.contains(rel.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    // ---------------------------------------------------------------- text helpers

    /** Strict UTF-8 decode. Returns null for malformed UTF-8 or content containing NUL bytes. */
    public static String decodeStrictUtf8(byte[] bytes) {
        if (bytes == null) return null;
        for (byte b : bytes) if (b == 0) return null;
        CharsetDecoder d = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return d.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    /** Strict UTF-8 encode; unpaired surrogates are rejected instead of silently becoming '?'. */
    public static byte[] encodeUtf8Strict(String text) {
        CharsetEncoder e = StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            ByteBuffer buf = e.encode(CharBuffer.wrap(text));
            byte[] out = new byte[buf.remaining()];
            buf.get(out);
            return out;
        } catch (CharacterCodingException ex) {
            throw new IllegalArgumentException("Text cannot be encoded as valid UTF-8");
        }
    }

    /** Reads at most maxBytes; returns null if the stream is longer (never truncates silently). */
    public static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int total = 0;
        try {
            while (true) {
                int n = in.read(buf);
                if (n < 0) break;
                total += n;
                if (total > maxBytes) return null;
                out.write(buf, 0, n);
            }
        } finally {
            in.close();
        }
        return out.toByteArray();
    }

    /** Short, bounded text for the native approval dialog (which shows about 240 characters). */
    public static String summarize(String headline, List<String> paths) {
        StringBuilder sb = new StringBuilder(clip(headline, 110));
        int shown = 0;
        for (String p : paths) {
            String piece = "\n" + clip(p, 60);
            if (sb.length() + piece.length() > 215) break;
            sb.append(piece);
            shown++;
        }
        if (shown < paths.size()) sb.append("\n+").append(paths.size() - shown).append(" more");
        return clip(sb.toString(), 240);
    }

    // ---------------------------------------------------------------- validation

    /** Validates the whole plan without touching storage. Throws IllegalArgumentException. */
    public static void validate(List<Item> items) {
        if (items == null || items.isEmpty()) throw new IllegalArgumentException("No valid file edits were supplied");
        if (items.size() > MAX_ITEMS) throw new IllegalArgumentException("Too many files in one operation (maximum " + MAX_ITEMS + ")");
        Set<String> seen = new HashSet<String>();
        long total = 0;
        for (Item it : items) {
            if (it == null || it.original == null || it.updated == null) throw new IllegalArgumentException("Malformed edit entry");
            String rel = normalizeRelative(it.path);
            if (!rel.equals(it.path)) throw new IllegalArgumentException("Path is not normalized: " + clip(it.path, 120));
            if (!seen.add(rel.toLowerCase(Locale.ROOT))) throw new IllegalArgumentException("Duplicate path in edit batch: " + rel);
            if (isGitInternal(rel)) throw new IllegalArgumentException("Refusing to edit Git internals: " + rel);
            if (hasBinaryExtension(rel)) throw new IllegalArgumentException("Refusing to edit a binary file: " + rel);
            if (it.original.length > MAX_FILE_BYTES) throw new IllegalArgumentException("File exceeds the size limit: " + rel);
            if (it.updated.length > MAX_FILE_BYTES) throw new IllegalArgumentException("Edited content would exceed the file size limit: " + rel);
            if (decodeStrictUtf8(it.original) == null) throw new IllegalArgumentException("Refusing to edit a file that is not valid UTF-8 text: " + rel);
            if (decodeStrictUtf8(it.updated) == null) throw new IllegalArgumentException("Edited content is not valid text (NUL byte or invalid UTF-8): " + rel);
            total += it.updated.length;
        }
        if (total > MAX_TOTAL_BYTES) throw new IllegalArgumentException("Total edited content exceeds the batch size limit");
    }

    // ---------------------------------------------------------------- execution

    public static Outcome execute(List<Item> items, Io io, Approval approval, String action, String summary) {
        validate(items);
        List<Item> changed = new ArrayList<Item>();
        for (Item it : items) if (it.changed()) changed.add(it);
        if (changed.isEmpty()) return new Outcome(true, 0, 0, 0, false, new ArrayList<String>(), new ArrayList<String>(), null);

        // Approval happens strictly before any storage access that could modify a file.
        if (approval == null || !approval.request(action, summary)) {
            throw new SecurityException(action + " was denied or timed out. No files were changed.");
        }

        // Approval can take up to 30 seconds. Refuse if a file changed or vanished meanwhile.
        for (Item it : changed) {
            byte[] now;
            try {
                now = io.read(it.path, MAX_FILE_BYTES);
            } catch (IOException e) {
                now = null;
            }
            if (now == null || !Arrays.equals(now, it.original)) {
                throw new IllegalStateException("File changed or became unreadable while waiting for approval: " + it.path + ". No files were changed.");
            }
        }

        List<Item> started = new ArrayList<Item>();
        int completed = 0;
        for (Item it : changed) {
            started.add(it); // include the file whose write fails: it may be partially written
            try {
                io.write(it.path, it.updated);
                byte[] back = io.read(it.path, MAX_FILE_BYTES);
                if (back == null || !Arrays.equals(back, it.updated)) {
                    throw new IOException("Write verification failed for " + it.path);
                }
                completed++;
            } catch (Exception failure) {
                List<String> badPaths = new ArrayList<String>();
                List<String> badMessages = new ArrayList<String>();
                rollback(started, io, badPaths, badMessages);
                String msg = describe(failure);
                String error = badPaths.isEmpty()
                        ? "Edit failed and all " + started.size() + " touched file(s) were restored: " + msg
                        : "Edit failed and ROLLBACK IS INCOMPLETE for " + badPaths.size() + " file(s) (" + clip(join(badPaths, ", "), 200) + "): " + msg;
                return new Outcome(false, 0, completed, started.size(), badPaths.isEmpty(), badPaths, badMessages, error);
            }
        }
        return new Outcome(true, changed.size(), completed, started.size(), false, new ArrayList<String>(), new ArrayList<String>(), null);
    }

    /** Restores every started file in reverse order; a failure on one file never stops the others. */
    private static void rollback(List<Item> started, Io io, List<String> badPaths, List<String> badMessages) {
        for (int i = started.size() - 1; i >= 0; i--) {
            Item it = started.get(i);
            try {
                io.restore(it.path, it.original);
                byte[] back = io.read(it.path, MAX_FILE_BYTES);
                if (back == null || !Arrays.equals(back, it.original)) {
                    badPaths.add(it.path);
                    badMessages.add("restored content did not verify");
                }
            } catch (Exception e) {
                badPaths.add(it.path);
                badMessages.add(describe(e));
            }
        }
    }

    private static String describe(Throwable t) {
        String m = t.getMessage();
        return clip(m != null ? m : t.getClass().getSimpleName(), 300);
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, Math.max(0, max - 1)) + "\u2026";
    }

    private static String join(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(parts.get(i));
        }
        return sb.toString();
    }
}
