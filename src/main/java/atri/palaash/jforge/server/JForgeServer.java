package atri.palaash.jforge.server;

import atri.palaash.jforge.api.GenerationRequest;
import atri.palaash.jforge.api.GenerationResult;
import atri.palaash.jforge.api.JForge;
import atri.palaash.jforge.model.ModelRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Executors;

public final class JForgeServer implements AutoCloseable {
    private final HttpServer server;
    private final JForge forge;
    private final ObjectMapper mapper = new ObjectMapper();
    private final int port;

    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final String token;
    private final boolean loopbackOnly;

    /** Listen on this machine only. */
    public JForgeServer(JForge forge, int port) throws IOException {
        this(forge, "127.0.0.1", port, null);
    }

    /**
     * @param host  address to bind; anything other than loopback requires a token
     * @param token if set, every request needs {@code Authorization: Bearer <token>}
     */
    public JForgeServer(JForge forge, String host, int port, String token) throws IOException {
        this.forge = forge;
        this.port = port;
        this.token = token == null || token.isBlank() ? null : token;
        InetSocketAddress address = new InetSocketAddress(java.net.InetAddress.getByName(host), port);
        this.loopbackOnly = address.getAddress().isLoopbackAddress();
        if (!loopbackOnly && this.token == null) {
            throw new IllegalArgumentException("Binding to " + host + " requires --token or JFORGE_TOKEN");
        }
        this.server = HttpServer.create(address, 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        route("/api/version", this::handleVersion);
        route("/api/models", this::handleModels);
        route("/api/generate", this::handleGenerate);
        route("/api/status", this::handleStatus);
    }

    /**
     * Browser pages must not be able to drive the engine: any Origin other than
     * a loopback one is refused, and on loopback the Host header must name
     * loopback too, which defeats DNS rebinding.
     */
    private void route(String path, com.sun.net.httpserver.HttpHandler handler) {
        server.createContext(path, ex -> {
            var headers = ex.getRequestHeaders();
            String origin = headers.getFirst("Origin");
            if (origin != null && !isLoopbackName(hostOf(origin))) {
                sendJson(ex, 403, Map.of("error", "cross-origin requests are not allowed"));
            } else if (loopbackOnly && !isLoopbackName(hostOf("http://" + headers.getFirst("Host")))) {
                sendJson(ex, 403, Map.of("error", "unexpected Host header"));
            } else if (token != null && !java.security.MessageDigest.isEqual(
                    ("Bearer " + token).getBytes(StandardCharsets.UTF_8),
                    String.valueOf(headers.getFirst("Authorization")).getBytes(StandardCharsets.UTF_8))) {
                sendJson(ex, 401, Map.of("error", "missing or wrong token"));
            } else {
                handler.handle(ex);
            }
        });
    }

    private static String hostOf(String url) {
        try {
            return java.net.URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isLoopbackName(String host) {
        return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
    }

    public void start() { server.start(); }
    public void stop() { server.stop(0); }
    @Override public void close() { stop(); }
    public int port() { return server.getAddress().getPort(); }

    private void handleVersion(HttpExchange ex) throws IOException {
        sendJson(ex, 200, Map.of("version", "1.0.0", "name", "JForge"));
    }

    private void handleModels(HttpExchange ex) throws IOException {
        if (!"GET".equals(ex.getRequestMethod())) { sendJson(ex, 405, Map.of("error", "GET only")); return; }
        ModelRegistry reg = forge.registry();
        var list = reg.allModels().stream().map(d -> Map.of("id", d.id(), "name", d.displayName(), "task", d.taskType().name())).toList();
        sendJson(ex, 200, Map.of("models", list));
    }

    private void handleStatus(HttpExchange ex) throws IOException {
        sendJson(ex, 200, Map.of("status", "ok", "backend", "onnx-runtime"));
    }

    private void handleGenerate(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { sendJson(ex, 405, Map.of("error", "POST only")); return; }
        String type = ex.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !type.toLowerCase(java.util.Locale.ROOT).startsWith("application/json")) {
            sendJson(ex, 415, Map.of("error", "Content-Type must be application/json"));
            return;
        }
        byte[] raw = ex.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (raw.length > MAX_BODY_BYTES) {
            sendJson(ex, 413, Map.of("error", "request body too large"));
            return;
        }
        String body = new String(raw, StandardCharsets.UTF_8);
        try {
            Map<String, Object> req = mapper.readValue(body, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
            String model = (String) req.getOrDefault("model", "");
            String prompt = (String) req.getOrDefault("prompt", "");
            GenerationRequest.Builder builder = forge.requestFor(model).prompt(prompt)
                    .negativePrompt((String) req.getOrDefault("negative_prompt", ""));
            if (req.get("steps") instanceof Number n) {
                builder.steps(n.intValue());
            }
            if (req.get("cfg") instanceof Number n) {
                builder.cfgScale(n.doubleValue());
            }
            if (req.get("seed") instanceof Number n) {
                builder.seed(n.longValue());
            }
            GenerationRequest genReq = builder.build();
            GenerationResult result = forge.generate(genReq);
            if (result.success()) {
                sendJson(ex, 200, Map.of("success", true, "images", result.images().stream().map(i -> i.path().toString()).toList()));
            } else {
                sendJson(ex, 200, Map.of("success", false, "error", result.error()));
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            sendJson(ex, 400, Map.of("error", msg));
        }
    }

    private void sendJson(HttpExchange ex, int code, Object obj) throws IOException {
        byte[] bytes = mapper.writeValueAsBytes(obj);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }
}
