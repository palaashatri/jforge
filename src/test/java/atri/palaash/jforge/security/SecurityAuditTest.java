package atri.palaash.jforge.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SecurityAuditTest {
    @Test void safePathCheck(@TempDir Path tmp) {
        Path base = tmp.resolve("models");
        Path good = base.resolve("subdir/model.onnx");
        Path bad = tmp.resolve("other/model.onnx");
        assertTrue(SecurityAudit.isSafePath(base, good));
        assertFalse(SecurityAudit.isSafePath(base, bad));
        assertFalse(SecurityAudit.isSafePath(base, base.resolve("../escape")));
        assertTrue(SecurityAudit.isSafePath(tmp.resolve("not-created-yet"), tmp.resolve("not-created-yet/a/b.onnx")),
                "a base that does not exist yet is fine as long as the candidate is inside it");
    }

    @Test void aLinkInsideTheBaseCannotLeadOutOfIt(@TempDir Path tmp) throws Exception {
        Path base = Files.createDirectories(tmp.resolve("models"));
        Path outside = Files.createDirectories(tmp.resolve("outside"));
        Path link;
        try {
            link = Files.createSymbolicLink(base.resolve("linked"), outside);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            assumeTrue(false, "symbolic links cannot be created here: " + e);
            return;
        }
        Path inside = Files.createDirectories(base.resolve("real"));

        assertTrue(SecurityAudit.isSafePath(base, inside.resolve("model.onnx")), "a plain subdirectory is fine");
        assertTrue(SecurityAudit.isSafePath(base, base.resolve("missing/deeper/model.onnx")),
                "directories that do not exist yet are fine");
        assertFalse(SecurityAudit.isSafePath(base, link.resolve("model.onnx")),
                "the link resolves to a directory outside the base");
        assertFalse(SecurityAudit.isSafePath(base, link.resolve("sub/model.onnx")), "also below the link");

        Path innerLink = Files.createSymbolicLink(base.resolve("shortcut"), inside);
        assertTrue(SecurityAudit.isSafePath(base, innerLink.resolve("model.onnx")),
                "a link that stays inside the base is fine");

        Path dangling = Files.createSymbolicLink(base.resolve("dangling"), tmp.resolve("nowhere"));
        assertFalse(SecurityAudit.isSafePath(base, dangling.resolve("model.onnx")),
                "a path through a dangling link is refused, not trusted");
    }

    @Test void archiveEntryCheck() {
        assertTrue(SecurityAudit.isSafeArchiveEntry("model.onnx"));
        assertFalse(SecurityAudit.isSafeArchiveEntry("../escape"));
        assertFalse(SecurityAudit.isSafeArchiveEntry("/absolute"));
    }
}
