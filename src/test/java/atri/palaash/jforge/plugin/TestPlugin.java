package atri.palaash.jforge.plugin;

import java.util.Set;

/** Test-only plugin discovered through META-INF/services. */
public final class TestPlugin implements JForgePlugin {
    @Override public PluginDescriptor descriptor() {
        return new PluginDescriptor("test.plugin", "1.0.0", "1.0", Set.of("test"), Set.of());
    }
}
