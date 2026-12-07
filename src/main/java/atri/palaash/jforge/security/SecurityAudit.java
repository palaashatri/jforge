package atri.palaash.jforge.security;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

public final class SecurityAudit {
    private SecurityAudit() {}

    /**
     * True when {@code candidate} lies inside {@code base}. That has to hold
     * after symbolic links are resolved too: a link placed inside the base
     * must not lead a download out of it.
     */
    public static boolean isSafePath(Path base, Path candidate) {
        try {
            Path normBase = base.toAbsolutePath().normalize();
            Path normCand = candidate.toAbsolutePath().normalize();
            if (!normCand.startsWith(normBase)) {
                return false;
            }
            return nearestExisting(normCand).startsWith(nearestExisting(normBase));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The real path of the path itself, or of its closest ancestor that
     * already exists (a download target usually does not exist yet). A
     * dangling link counts as existing and makes {@code toRealPath} fail, so a
     * path through it is refused rather than trusted.
     */
    private static Path nearestExisting(Path path) throws IOException {
        Path current = path;
        while (current != null && !Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
            current = current.getParent();
        }
        if (current == null) {
            throw new IOException("No existing ancestor for " + path);
        }
        return current.toRealPath();
    }

    public static boolean isSafeArchiveEntry(String entryName) {
        if (entryName == null) return false;
        if (entryName.contains("..") || entryName.startsWith("/") || entryName.contains("\\")) return false;
        return true;
    }

    public static String sanitizeModelId(String id) {
        if (id == null) return "";
        return id.replaceAll("[^a-zA-Z0-9._-]", "-");
    }
}
