import com.codespace.android.WorkspaceRenamePlanner;
import com.codespace.android.WorkspaceTransaction;
import com.codespace.android.WorkspaceTransaction.Item;
import com.codespace.android.WorkspaceTransaction.Outcome;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Phase 26 executable tests. They run the REAL WorkspaceTransaction / WorkspaceRenamePlanner
 * classes that MainActivity.kt calls. Android pieces (dialog, SAF, UI thread) are not available on
 * a JVM, so approval is modelled with the same CountDownLatch pattern requestLocalApproval uses.
 * Usage: java WorkspaceTransactionHarness   (exit code 1 if any test fails)
 */
public class WorkspaceTransactionHarness {
    static int passed = 0, failed = 0;
    static final List<String> failures = new ArrayList<String>();

    interface Body { void run() throws Exception; }

    static void test(String name, Body body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (Throwable t) {
            failed++;
            failures.add(name);
            System.out.println("FAIL " + name + " :: " + t);
            t.printStackTrace(System.out);
        }
    }

    static void check(boolean cond, String msg) { if (!cond) throw new AssertionError(msg); }

    static <T extends Throwable> T throwsA(Class<T> type, Body body) {
        try { body.run(); } catch (Throwable t) {
            if (type.isInstance(t)) return type.cast(t);
            throw new AssertionError("expected " + type.getSimpleName() + " but got " + t);
        }
        throw new AssertionError("expected " + type.getSimpleName() + " but nothing was thrown");
    }

    static byte[] b(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static String s(byte[] x) { return new String(x, StandardCharsets.UTF_8); }

    /** In-memory storage with failure injection. */
    static class MemIo implements WorkspaceTransaction.Io {
        final Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
        final List<String> writeLog = new ArrayList<String>();
        final List<String> restoreLog = new ArrayList<String>();
        final Set<String> failWrite = new HashSet<String>();
        final Set<String> partialWrite = new HashSet<String>();
        final Set<String> silentCorrupt = new HashSet<String>();
        final Set<String> failRestore = new HashSet<String>();
        final Set<String> corruptRestore = new HashSet<String>();

        MemIo put(String p, String c) { files.put(p, b(c)); return this; }
        MemIo putBytes(String p, byte[] c) { files.put(p, c.clone()); return this; }

        public byte[] read(String rel, int max) {
            byte[] x = files.get(rel);
            return (x == null || x.length > max) ? null : x.clone();
        }
        public void write(String rel, byte[] data) throws IOException {
            writeLog.add(rel);
            if (partialWrite.contains(rel)) { files.put(rel, b("GARBAGE-PARTIAL")); throw new IOException("disk full"); }
            if (failWrite.contains(rel)) throw new IOException("write refused");
            if (silentCorrupt.contains(rel)) { files.put(rel, b("SILENTLY-WRONG")); return; }
            files.put(rel, data.clone());
        }
        public void restore(String rel, byte[] data) throws IOException {
            restoreLog.add(rel);
            if (failRestore.contains(rel)) throw new IOException("restore refused");
            if (corruptRestore.contains(rel)) { files.put(rel, b("RESTORED-WRONG")); return; }
            files.put(rel, data.clone());
        }
        List<WorkspaceRenamePlanner.Entry> inventory() {
            List<WorkspaceRenamePlanner.Entry> out = new ArrayList<WorkspaceRenamePlanner.Entry>();
            for (Map.Entry<String, byte[]> e : files.entrySet()) out.add(new WorkspaceRenamePlanner.Entry(e.getKey(), false, e.getValue().length));
            return out;
        }
    }

    static class Approver implements WorkspaceTransaction.Approval {
        final boolean answer; int calls = 0; String lastAction, lastSummary; Runnable duringWait;
        Approver(boolean answer) { this.answer = answer; }
        public boolean request(String a, String sum) { calls++; lastAction = a; lastSummary = sum; if (duringWait != null) duringWait.run(); return answer; }
    }

    /** Same latch pattern as requestLocalApproval(): nobody answers, so the wait times out and returns false. */
    static boolean latchApproval(long timeoutMs, boolean userAnswers) {
        final CountDownLatch latch = new CountDownLatch(1);
        final boolean[] approved = {false};
        if (userAnswers) { approved[0] = true; latch.countDown(); }
        try { return latch.await(timeoutMs, TimeUnit.MILLISECONDS) && approved[0]; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }

    static Item item(String path, byte[] original, String updated) { return new Item(path, original, b(updated)); }

    static List<Item> items(MemIo io, String... pathAndNew) {
        List<Item> out = new ArrayList<Item>();
        for (int i = 0; i < pathAndNew.length; i += 2) out.add(item(pathAndNew[i], io.files.get(pathAndNew[i]), pathAndNew[i + 1]));
        return out;
    }

    static MemIo threeFiles() { return new MemIo().put("a.txt", "alpha").put("src/b.txt", "bravo").put("c.txt", "charlie"); }

    public static void main(String[] args) throws Exception {
        // ---------------------------------------------------------------- A. batch edit
        test("T01 batch edit approved: all files written, approval asked once with the batch action", () -> {
            MemIo io = threeFiles(); Approver ap = new Approver(true);
            Outcome o = WorkspaceTransaction.execute(items(io, "a.txt", "ALPHA", "src/b.txt", "BRAVO"), io, ap, "Apply batch edit", "2 files");
            check(o.ok && o.applied == 2, "outcome");
            check(ap.calls == 1 && "Apply batch edit".equals(ap.lastAction), "approval asked exactly once");
            check(s(io.files.get("a.txt")).equals("ALPHA") && s(io.files.get("src/b.txt")).equals("BRAVO"), "contents");
            check(s(io.files.get("c.txt")).equals("charlie"), "untouched file stays untouched");
        });

        test("T02 batch edit denied: zero writes, zero restores, files identical", () -> {
            MemIo io = threeFiles(); Approver ap = new Approver(false);
            throwsA(SecurityException.class, () -> WorkspaceTransaction.execute(items(io, "a.txt", "X", "c.txt", "Y"), io, ap, "Apply batch edit", "s"));
            check(io.writeLog.isEmpty() && io.restoreLog.isEmpty(), "no storage mutation after denial");
            check(s(io.files.get("a.txt")).equals("alpha") && s(io.files.get("c.txt")).equals("charlie"), "unchanged");
        });

        test("T03 batch edit approval timeout (latch model of requestLocalApproval): nothing written", () -> {
            MemIo io = threeFiles();
            WorkspaceTransaction.Approval timeout = (a, sm) -> latchApproval(150, false);
            long t0 = System.nanoTime();
            throwsA(SecurityException.class, () -> WorkspaceTransaction.execute(items(io, "a.txt", "X"), io, timeout, "Apply batch edit", "s"));
            check(System.nanoTime() - t0 >= 100_000_000L, "really waited for the latch");
            check(io.writeLog.isEmpty() && s(io.files.get("a.txt")).equals("alpha"), "unchanged after timeout");
        });

        test("T04a batch edit invalid paths are rejected before approval", () -> {
            String[] bad = {"../x.txt", "a/../../x.txt", "", "   ", "a\u0000b.txt", "a\\b.txt", ".", "/", "dir/../.."};
            for (String p : bad) throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.normalizeRelative(p));
            check("a/b.txt".equals(WorkspaceTransaction.normalizeRelative("./a//b.txt")), "benign normalization");
            MemIo io = threeFiles().put(".git/config", "x").put("logo.png", "x"); Approver ap = new Approver(true);
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.execute(items(io, ".git/config", "y"), io, ap, "Apply batch edit", "s"));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.execute(items(io, "logo.png", "y"), io, ap, "Apply batch edit", "s"));
            check(ap.calls == 0 && io.writeLog.isEmpty(), "never asked, never wrote");
        });

        test("T05 batch edit duplicate paths (exact, ./, case-variant) rejected before approval", () -> {
            for (String dup : new String[]{"a.txt", "a.txt"}) { /* exact */ }
            MemIo io = threeFiles(); Approver ap = new Approver(true);
            List<Item> exact = new ArrayList<Item>(Arrays.asList(item("a.txt", b("alpha"), "1"), item("a.txt", b("alpha"), "2")));
            List<Item> caseVariant = new ArrayList<Item>(Arrays.asList(item("a.txt", b("alpha"), "1"), item("A.TXT", b("alpha"), "2")));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.execute(exact, io, ap, "Apply batch edit", "s"));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.execute(caseVariant, io, ap, "Apply batch edit", "s"));
            check(ap.calls == 0 && io.writeLog.isEmpty(), "never asked, never wrote");
            // "./a.txt" normalizes to "a.txt" before planning (MainActivity does this), so it collides too
            check(WorkspaceTransaction.normalizeRelative("./a.txt").equals(WorkspaceTransaction.normalizeRelative("a.txt")), "dot-slash collapses");
        });

        test("T06a batch edit partial failure: later write fails, ALL files restored byte-exact in reverse order", () -> {
            MemIo io = threeFiles(); io.failWrite.add("c.txt"); Approver ap = new Approver(true);
            Outcome o = WorkspaceTransaction.execute(items(io, "a.txt", "A2", "src/b.txt", "B2", "c.txt", "C2"), io, ap, "Apply batch edit", "s");
            check(!o.ok && o.rolledBack && o.rollbackPaths.isEmpty(), "rolled back cleanly");
            check(o.completed == 2 && o.attempted == 3, "counts: " + o.completed + "/" + o.attempted);
            check(s(io.files.get("a.txt")).equals("alpha") && s(io.files.get("src/b.txt")).equals("bravo") && s(io.files.get("c.txt")).equals("charlie"), "originals restored");
            check(io.restoreLog.equals(Arrays.asList("c.txt", "src/b.txt", "a.txt")), "reverse order: " + io.restoreLog);
        });

        test("T06b a half-written (corrupted) failing file is restored too", () -> {
            MemIo io = threeFiles(); io.partialWrite.add("src/b.txt");
            Outcome o = WorkspaceTransaction.execute(items(io, "a.txt", "A2", "src/b.txt", "B2"), io, new Approver(true), "Apply batch edit", "s");
            check(!o.ok && o.rolledBack, "rolled back");
            check(s(io.files.get("src/b.txt")).equals("bravo"), "GARBAGE-PARTIAL must not survive: " + s(io.files.get("src/b.txt")));
        });

        test("T06c silent corruption (write 'succeeds' with wrong bytes) is detected by read-back and rolled back", () -> {
            MemIo io = threeFiles(); io.silentCorrupt.add("c.txt");
            Outcome o = WorkspaceTransaction.execute(items(io, "a.txt", "A2", "c.txt", "C2"), io, new Approver(true), "Apply batch edit", "s");
            check(!o.ok && o.rolledBack && s(io.files.get("c.txt")).equals("charlie") && s(io.files.get("a.txt")).equals("alpha"), "restored");
        });

        test("T06d rollback failures are reported explicitly (and other files are still restored)", () -> {
            MemIo io = threeFiles(); io.failWrite.add("c.txt"); io.failRestore.add("src/b.txt");
            Outcome o = WorkspaceTransaction.execute(items(io, "a.txt", "A2", "src/b.txt", "B2", "c.txt", "C2"), io, new Approver(true), "Apply batch edit", "s");
            check(!o.ok && !o.rolledBack, "must NOT claim rollback succeeded");
            check(o.rollbackPaths.equals(Arrays.asList("src/b.txt")), "paths: " + o.rollbackPaths);
            check(o.rollbackErrors.size() == 1 && o.rollbackErrors.get(0).contains("restore refused"), "messages: " + o.rollbackErrors);
            check(o.error.contains("ROLLBACK IS INCOMPLETE") && o.error.contains("src/b.txt"), "error text: " + o.error);
            check(s(io.files.get("a.txt")).equals("alpha") && s(io.files.get("c.txt")).equals("charlie"), "other files restored anyway");
            check(s(io.files.get("src/b.txt")).equals("B2"), "the unrestorable file is reported, not hidden");
        });

        test("T06e a restore that silently writes wrong bytes is caught by verification", () -> {
            MemIo io = threeFiles(); io.failWrite.add("c.txt"); io.corruptRestore.add("a.txt");
            Outcome o = WorkspaceTransaction.execute(items(io, "a.txt", "A2", "c.txt", "C2"), io, new Approver(true), "Apply batch edit", "s");
            check(!o.rolledBack && o.rollbackPaths.contains("a.txt") && o.rollbackErrors.get(0).contains("did not verify"), "reported");
        });

        test("T06f file modified while approval was pending: refuse, write nothing", () -> {
            MemIo io = threeFiles(); Approver ap = new Approver(true);
            ap.duringWait = () -> io.files.put("c.txt", b("someone else edited this"));
            throwsA(IllegalStateException.class, () -> WorkspaceTransaction.execute(items(io, "a.txt", "A2", "c.txt", "C2"), io, ap, "Apply batch edit", "s"));
            check(io.writeLog.isEmpty() && s(io.files.get("c.txt")).equals("someone else edited this") && s(io.files.get("a.txt")).equals("alpha"), "nothing overwritten");
        });

        test("T06g file deleted/unreadable while approval was pending: refuse, write nothing", () -> {
            MemIo io = threeFiles(); Approver ap = new Approver(true);
            ap.duringWait = () -> io.files.remove("a.txt");
            throwsA(IllegalStateException.class, () -> WorkspaceTransaction.execute(items(io, "a.txt", "A2"), io, ap, "Apply batch edit", "s"));
            check(io.writeLog.isEmpty(), "no write");
        });

        test("T06h never silently overwrite a file that cannot be safely read (binary/NUL/invalid UTF-8/oversize/surrogates)", () -> {
            Approver ap = new Approver(true); MemIo io = new MemIo();
            byte[] invalidUtf8 = {(byte) 0xFF, (byte) 0xFE, 0x41};
            byte[] withNul = {0x41, 0x00, 0x42};
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.execute(Arrays.asList(new Item("x.txt", invalidUtf8, b("new"))), io, ap, "Apply batch edit", "s"));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.execute(Arrays.asList(new Item("x.txt", withNul, b("new"))), io, ap, "Apply batch edit", "s"));
            byte[] big = new byte[WorkspaceTransaction.MAX_FILE_BYTES + 1]; Arrays.fill(big, (byte) 'a');
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.execute(Arrays.asList(new Item("x.txt", big, b("new"))), io, ap, "Apply batch edit", "s"));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.execute(Arrays.asList(new Item("x.txt", b("a"), big)), io, ap, "Apply batch edit", "s"));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.encodeUtf8Strict("bad \uD800 surrogate"));
            check(WorkspaceTransaction.decodeStrictUtf8(b("h\u00e9llo \u4e2d\u6587 \uD83D\uDE00")) != null, "valid unicode accepted");
            check(ap.calls == 0 && io.writeLog.isEmpty(), "never asked, never wrote");
        });

        test("T06i oversized total batch and too many items rejected", () -> {
            List<Item> many = new ArrayList<Item>();
            for (int i = 0; i < WorkspaceTransaction.MAX_ITEMS + 1; i++) many.add(item("f" + i + ".txt", b("a"), "b"));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.validate(many));
            List<Item> huge = new ArrayList<Item>();
            byte[] chunk = new byte[900_000]; Arrays.fill(chunk, (byte) 'z');
            for (int i = 0; i < 10; i++) huge.add(new Item("h" + i + ".txt", b("a"), chunk));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.validate(huge));
            throwsA(IllegalArgumentException.class, () -> WorkspaceTransaction.validate(new ArrayList<Item>()));
        });

        test("T06j no-op batch needs no approval and writes nothing", () -> {
            MemIo io = threeFiles(); Approver ap = new Approver(false);
            Outcome o = WorkspaceTransaction.execute(items(io, "a.txt", "alpha"), io, ap, "Apply batch edit", "s");
            check(o.ok && o.applied == 0 && ap.calls == 0 && io.writeLog.isEmpty(), "no-op");
        });

        // ---------------------------------------------------------------- B. rename
        test("T07 rename approved: boundary-aware replacement incl. '$' names and literal replacement text", () -> {
            MemIo io = new MemIo()
                    .put("a.js", "foo(); obj.foo = foo + 1; // foo\nfoobar(); _foo(); foo$ = 2; $foo = 3;")
                    .put("b.py", "def foo(): return foo_bar")
                    .put("notes.txt", "foo in a .txt file is never scanned");
            WorkspaceRenamePlanner.Plan plan = WorkspaceRenamePlanner.build("foo", "bar$1", io.inventory(), false, io);
            check(plan.items.size() == 2 && plan.totalReplacements == 5, "plan size/total: " + plan.items.size() + "/" + plan.totalReplacements);
            Approver ap = new Approver(true);
            Outcome o = WorkspaceTransaction.execute(plan.items, io, ap, "Rename symbol", "s");
            check(o.ok && o.applied == 2 && ap.calls == 1 && "Rename symbol".equals(ap.lastAction), "applied once-approved");
            String js = s(io.files.get("a.js"));
            check(js.equals("bar$1(); obj.bar$1 = bar$1 + 1; // bar$1\nfoobar(); _foo(); foo$ = 2; $foo = 3;"), "js: " + js);
            check(s(io.files.get("b.py")).equals("def bar$1(): return foo_bar"), "py: " + s(io.files.get("b.py")));
            check(s(io.files.get("notes.txt")).contains("foo in a .txt"), ".txt untouched");
            WorkspaceRenamePlanner.Plan d = WorkspaceRenamePlanner.build("$foo", "$baz", io.inventory(), false, io);
            check(d.totalReplacements == 1 && s(d.items.get(0).updated).contains("$baz = 3"), "dollar-prefixed symbol");
        });

        test("T08 rename denied: plan built, nothing written", () -> {
            MemIo io = new MemIo().put("a.js", "foo(); foo();").put("b.js", "foo");
            WorkspaceRenamePlanner.Plan plan = WorkspaceRenamePlanner.build("foo", "bar", io.inventory(), false, io);
            Approver ap = new Approver(false);
            throwsA(SecurityException.class, () -> WorkspaceTransaction.execute(plan.items, io, ap, "Rename symbol", "s"));
            check(io.writeLog.isEmpty() && s(io.files.get("a.js")).equals("foo(); foo();") && s(io.files.get("b.js")).equals("foo"), "unchanged");
        });

        test("T09 rename approval timeout: nothing written", () -> {
            MemIo io = new MemIo().put("a.js", "foo()");
            WorkspaceRenamePlanner.Plan plan = WorkspaceRenamePlanner.build("foo", "bar", io.inventory(), false, io);
            throwsA(SecurityException.class, () -> WorkspaceTransaction.execute(plan.items, io, (a, sm) -> latchApproval(120, false), "Rename symbol", "s"));
            check(io.writeLog.isEmpty() && s(io.files.get("a.js")).equals("foo()"), "unchanged");
        });

        test("T10 rename partial failure: every touched file restored, rollback failure reported", () -> {
            MemIo io = new MemIo().put("a.js", "foo 1").put("b.js", "foo 2").put("c.js", "foo 3");
            WorkspaceRenamePlanner.Plan plan = WorkspaceRenamePlanner.build("foo", "bar", io.inventory(), false, io);
            io.failWrite.add("c.js");
            Outcome o = WorkspaceTransaction.execute(plan.items, io, new Approver(true), "Rename symbol", "s");
            check(!o.ok && o.rolledBack && s(io.files.get("a.js")).equals("foo 1") && s(io.files.get("b.js")).equals("foo 2") && s(io.files.get("c.js")).equals("foo 3"), "restored");
            MemIo io2 = new MemIo().put("a.js", "foo 1").put("b.js", "foo 2");
            WorkspaceRenamePlanner.Plan p2 = WorkspaceRenamePlanner.build("foo", "bar", io2.inventory(), false, io2);
            io2.failWrite.add("b.js"); io2.failRestore.add("a.js");
            Outcome o2 = WorkspaceTransaction.execute(p2.items, io2, new Approver(true), "Rename symbol", "s");
            check(!o2.rolledBack && o2.rollbackPaths.equals(Arrays.asList("a.js")), "explicit rollback failure");
        });

        test("T11a incomplete scan: truncated inventory refused before any approval or write", () -> {
            MemIo io = new MemIo().put("a.js", "foo");
            ISE(() -> WorkspaceRenamePlanner.build("foo", "bar", io.inventory(), true, io), "incomplete");
            check(io.writeLog.isEmpty(), "no write");
        });

        test("T11b incomplete scan: oversize / unreadable / non-UTF-8 source files refuse the whole rename", () -> {
            MemIo io = new MemIo().put("a.js", "foo");
            List<WorkspaceRenamePlanner.Entry> inv = io.inventory();
            inv.add(new WorkspaceRenamePlanner.Entry("huge.js", false, 2_000_000));
            ISE(() -> WorkspaceRenamePlanner.build("foo", "bar", inv, false, io), "larger than 1 MB");
            List<WorkspaceRenamePlanner.Entry> inv2 = io.inventory();
            inv2.add(new WorkspaceRenamePlanner.Entry("ghost.js", false, 10)); // listed but unreadable
            ISE(() -> WorkspaceRenamePlanner.build("foo", "bar", inv2, false, io), "could not be read");
            MemIo io3 = new MemIo().put("a.js", "foo").putBytes("latin1.js", new byte[]{'f', 'o', 'o', (byte) 0xE9});
            ISE(() -> WorkspaceRenamePlanner.build("foo", "bar", io3.inventory(), false, io3), "not valid UTF-8");
            check(io.writeLog.isEmpty() && io3.writeLog.isEmpty(), "no write");
        });

        test("T11c incomplete scan: scan-size budget enforced; generated lockfiles/min files are excluded, not blocking", () -> {
            MemIo io = new MemIo().put("a.js", "foo");
            List<WorkspaceRenamePlanner.Entry> inv = new ArrayList<WorkspaceRenamePlanner.Entry>();
            for (int i = 0; i < 40; i++) { String n = "f" + i + ".js"; io.put(n, "x"); inv.add(new WorkspaceRenamePlanner.Entry(n, false, 1_000_000)); }
            ISE(() -> WorkspaceRenamePlanner.build("foo", "bar", inv, false, io), "32 MB");
            MemIo io2 = new MemIo().put("a.js", "foo");
            List<WorkspaceRenamePlanner.Entry> inv2 = io2.inventory();
            inv2.add(new WorkspaceRenamePlanner.Entry("package-lock.json", false, 5_000_000));
            inv2.add(new WorkspaceRenamePlanner.Entry("dist-vendor.min.js", false, 5_000_000));
            WorkspaceRenamePlanner.Plan p = WorkspaceRenamePlanner.build("foo", "bar", inv2, false, io2);
            check(p.items.size() == 1 && p.generatedExcluded.size() == 2, "generated files are reported as excluded: " + p.generatedExcluded);
        });

        test("T11d limits: more than 200 changed files refused; path traversal in inventory refused; invalid names refused", () -> {
            MemIo io = new MemIo();
            for (int i = 0; i < 201; i++) io.put("f" + i + ".js", "foo");
            throwsA(IllegalArgumentException.class, () -> WorkspaceRenamePlanner.build("foo", "bar", io.inventory(), false, io));
            MemIo io2 = new MemIo().put("a.js", "foo");
            List<WorkspaceRenamePlanner.Entry> inv = io2.inventory();
            inv.add(new WorkspaceRenamePlanner.Entry("../outside.js", false, 3));
            throwsA(IllegalArgumentException.class, () -> WorkspaceRenamePlanner.build("foo", "bar", inv, false, io2));
            for (String bad : new String[]{"1x", "a b", "a-b", "", "x;y", "a.b"})
                throwsA(IllegalArgumentException.class, () -> WorkspaceRenamePlanner.build(bad, "ok", io2.inventory(), false, io2));
            throwsA(IllegalArgumentException.class, () -> WorkspaceRenamePlanner.build("foo", "foo", io2.inventory(), false, io2));
        });

        test("T11e rename leaves files without the symbol untouched and never plans them", () -> {
            MemIo io = new MemIo().put("a.js", "unrelated").put("b.js", "foo");
            WorkspaceRenamePlanner.Plan p = WorkspaceRenamePlanner.build("foo", "bar", io.inventory(), false, io);
            check(p.items.size() == 1 && p.items.get(0).path.equals("b.js"), "only b.js");
        });

        // ---------------------------------------------------------------- direct-call bypass
        test("T12 direct callers cannot bypass approval: no approver, denying approver and throwing approver all prevent writes", () -> {
            MemIo io = threeFiles();
            throwsA(SecurityException.class, () -> WorkspaceTransaction.execute(items(io, "a.txt", "X"), io, null, "Apply batch edit", "s"));
            throwsA(SecurityException.class, () -> WorkspaceTransaction.execute(items(io, "a.txt", "X"), io, (a, sm) -> false, "Apply batch edit", "s"));
            throwsA(IllegalStateException.class, () -> WorkspaceTransaction.execute(items(io, "a.txt", "X"), io, (a, sm) -> { throw new IllegalStateException("dialog crashed"); }, "Apply batch edit", "s"));
            check(io.writeLog.isEmpty() && s(io.files.get("a.txt")).equals("alpha"), "storage never touched");
        });

        test("T12b approval dialog summary is bounded and names files", () -> {
            List<String> paths = new ArrayList<String>();
            for (int i = 0; i < 80; i++) paths.add("some/very/deep/folder/structure/file-number-" + i + ".kt");
            String sm = WorkspaceTransaction.summarize("80 file(s) will be edited", paths);
            check(sm.length() <= 240 && sm.contains("file-number-0") && sm.contains("more"), "summary: " + sm.length());
        });

        // ---------------------------------------------------------------- real filesystem
        test("T14a real-disk round trip: CRLF, BOM and unicode preserved byte-exact; failure restores bytes on disk", () -> {
            Path dir = Files.createTempDirectory("phase26");
            try {
                byte[] crlf = b("line1\r\nline2\r\n\u00e9\u4e2d");
                byte[] bom = concat(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, b("bom file"));
                Files.write(dir.resolve("crlf.txt"), crlf); Files.write(dir.resolve("bom.txt"), bom); Files.write(dir.resolve("z.txt"), b("zed"));
                final Set<String> fail = new HashSet<String>();
                WorkspaceTransaction.Io disk = new WorkspaceTransaction.Io() {
                    public byte[] read(String rel, int max) throws IOException { Path p = dir.resolve(rel); return Files.isRegularFile(p) && Files.size(p) <= max ? Files.readAllBytes(p) : null; }
                    public void write(String rel, byte[] d) throws IOException { if (fail.contains(rel)) { Files.write(dir.resolve(rel), b("TRUNC")); throw new IOException("injected"); } Files.write(dir.resolve(rel), d); }
                    public void restore(String rel, byte[] d) throws IOException { Files.write(dir.resolve(rel), d); }
                };
                List<Item> plan = Arrays.asList(
                        new Item("crlf.txt", crlf, b("line1\r\nLINE2\r\n\u00e9\u4e2d")),
                        new Item("bom.txt", bom, concat(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, b("BOM FILE"))),
                        new Item("z.txt", b("zed"), b("ZED")));
                fail.add("z.txt");
                Outcome bad = WorkspaceTransaction.execute(plan, disk, new Approver(true), "Apply batch edit", "s");
                check(!bad.ok && bad.rolledBack, "rolled back on disk");
                check(Arrays.equals(Files.readAllBytes(dir.resolve("crlf.txt")), crlf) && Arrays.equals(Files.readAllBytes(dir.resolve("bom.txt")), bom) && s(Files.readAllBytes(dir.resolve("z.txt"))).equals("zed"), "bytes identical after rollback");
                fail.clear();
                Outcome good = WorkspaceTransaction.execute(plan, disk, new Approver(true), "Apply batch edit", "s");
                check(good.ok && good.applied == 3, "applied on disk");
                check(Arrays.equals(Files.readAllBytes(dir.resolve("crlf.txt")), plan.get(0).updated), "CRLF preserved");
                check(Arrays.equals(Files.readAllBytes(dir.resolve("bom.txt")), plan.get(1).updated), "BOM preserved");
            } finally { deleteTree(dir); }
        });

        System.out.println();
        System.out.println("RESULT passed=" + passed + " failed=" + failed);
        if (failed > 0) { System.out.println("FAILED: " + failures); System.exit(1); }
    }

    static void ISE(Body body, String expectedFragment) {
        IllegalStateException e = throwsA(IllegalStateException.class, body);
        check(e.getMessage() != null && e.getMessage().contains(expectedFragment), "message should mention '" + expectedFragment + "' but was: " + e.getMessage());
    }

    static byte[] concat(byte[] a, byte[] c) { byte[] r = Arrays.copyOf(a, a.length + c.length); System.arraycopy(c, 0, r, a.length, c.length); return r; }

    static void deleteTree(Path p) throws IOException {
        try (java.util.stream.Stream<Path> w = Files.walk(p)) { w.sorted(Comparator.reverseOrder()).forEach(x -> x.toFile().delete()); }
    }
}
