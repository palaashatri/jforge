package atri.palaash.jforge.inference;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionCacheTest {

    private static final class Fake implements AutoCloseable {
        boolean closed;

        @Override
        public void close() {
            closed = true;
        }
    }

    @Test
    void reusesAnEntryForTheSameKey() throws Exception {
        SessionCache<Fake> cache = new SessionCache<>(100);
        Fake first;
        try (var lease = cache.acquire("a", 10, Fake::new)) {
            first = lease.get();
        }
        try (var lease = cache.acquire("a", 10, Fake::new)) {
            assertSame(first, lease.get());
        }
        assertFalse(first.closed);
    }

    @Test
    void evictsLeastRecentlyUsedWhenOverTheByteBudget() throws Exception {
        SessionCache<Fake> cache = new SessionCache<>(100);
        Fake a = use(cache, "a", 40);
        Fake b = use(cache, "b", 40);
        use(cache, "a", 40);
        use(cache, "c", 40);
        assertTrue(b.closed);
        assertFalse(a.closed);
    }

    @Test
    void neverClosesAnEntryThatIsInUse() throws Exception {
        SessionCache<Fake> cache = new SessionCache<>(50);
        var held = cache.acquire("a", 40, Fake::new);
        use(cache, "b", 40);
        cache.clear();
        assertFalse(held.get().closed);
        held.close();
        assertTrue(held.get().closed, "closed once its last user lets go");
    }

    @Test
    void trimClosesOnlyIdleEntries() throws Exception {
        SessionCache<Fake> cache = new SessionCache<>(100);
        Fake idle = use(cache, "a", 10);
        var held = cache.acquire("b", 10, Fake::new);
        cache.release("a");
        cache.release("b");
        assertTrue(idle.closed);
        assertFalse(held.get().closed);
        held.close();
    }

    private static Fake use(SessionCache<Fake> cache, String key, long bytes) throws Exception {
        try (var lease = cache.acquire(key, bytes, Fake::new)) {
            return lease.get();
        }
    }
}
