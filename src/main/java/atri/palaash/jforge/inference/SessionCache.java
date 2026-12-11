package atri.palaash.jforge.inference;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Least-recently-used cache bounded by estimated bytes. Entries are borrowed
 * through a {@link Lease} and are never closed while borrowed. All state is
 * guarded by this object's monitor.
 */
final class SessionCache<T extends AutoCloseable> {

    @FunctionalInterface
    interface Loader<T> {
        T load() throws Exception;
    }

    private static final class Entry<T> {
        final T value;
        final long bytes;
        int users;
        boolean retired;

        Entry(T value, long bytes) {
            this.value = value;
            this.bytes = bytes;
        }
    }

    final class Lease implements AutoCloseable {
        private final Entry<T> entry;
        private boolean returned;

        private Lease(Entry<T> entry) {
            this.entry = entry;
        }

        T get() {
            return entry.value;
        }

        @Override
        public void close() {
            synchronized (SessionCache.this) {
                if (returned) {
                    return;
                }
                returned = true;
                if (--entry.users == 0 && entry.retired) {
                    closeQuietly(entry.value);
                }
            }
        }
    }

    private final long budgetBytes;
    private final Map<String, Entry<T>> entries = new LinkedHashMap<>(16, 0.75f, true);

    SessionCache(long budgetBytes) {
        this.budgetBytes = budgetBytes;
    }

    synchronized Lease acquire(String key, long bytes, Loader<T> loader) throws Exception {
        Entry<T> entry = entries.get(key);
        if (entry == null) {
            makeRoom(bytes);
            entry = new Entry<>(loader.load(), bytes);
            entries.put(key, entry);
        }
        entry.users++;
        return new Lease(entry);
    }

    /** Drop one entry now if nobody is using it. */
    synchronized void release(String key) {
        Entry<T> entry = entries.get(key);
        if (entry != null && entry.users == 0) {
            entries.remove(key);
            closeQuietly(entry.value);
        }
    }

    /** Forget everything; borrowed entries close when returned. */
    synchronized void clear() {
        List<Entry<T>> all = new ArrayList<>(entries.values());
        entries.clear();
        for (Entry<T> entry : all) {
            entry.retired = true;
            if (entry.users == 0) {
                closeQuietly(entry.value);
            }
        }
    }

    private void makeRoom(long bytes) {
        long used = entries.values().stream().mapToLong(e -> e.bytes).sum();
        Iterator<Entry<T>> oldestFirst = entries.values().iterator();
        while (used + bytes > budgetBytes && oldestFirst.hasNext()) {
            Entry<T> entry = oldestFirst.next();
            if (entry.users == 0) {
                used -= entry.bytes;
                oldestFirst.remove();
                closeQuietly(entry.value);
            }
        }
    }

    private static void closeQuietly(AutoCloseable value) {
        try {
            value.close();
        } catch (Exception e) {
            System.out.println("[JForge] WARN: closing a cached session failed: " + e.getMessage());
        }
    }
}
