package atri.palaash.jforge.server;

import atri.palaash.jforge.api.JForge;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JForgeServerSecurityTest {

    @TempDir
    static Path models;
    private static JForge forge;
    private static JForgeServer server;

    @BeforeAll
    static void start() throws Exception {
        forge = JForge.create(models);
        server = new JForgeServer(forge, 0);
        server.start();
    }

    @AfterAll
    static void stop() {
        server.close();
        forge.close();
    }

    @Test
    void refusesCrossOriginAndReboundHostAndSimpleContentTypes() throws Exception {
        String host = "Host: 127.0.0.1:" + server.port();
        String json = "Content-Type: application/json";
        assertEquals(200, post(server.port(), host, json));
        assertEquals(403, post(server.port(), host, json, "Origin: http://evil.example"));
        assertEquals(403, post(server.port(), "Host: evil.example", json));
        assertEquals(415, post(server.port(), host, "Content-Type: text/plain"));
    }

    @Test
    void requiresATokenWhenOneIsSetAndForNonLoopbackBinding() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new JForgeServer(forge, "0.0.0.0", 0, null));
        try (JForgeServer guarded = new JForgeServer(forge, "127.0.0.1", 0, "s3cret")) {
            guarded.start();
            String host = "Host: localhost:" + guarded.port();
            String json = "Content-Type: application/json";
            assertEquals(401, post(guarded.port(), host, json));
            assertEquals(200, post(guarded.port(), host, json, "Authorization: Bearer s3cret"));
        }
    }

    /** A raw socket, because HttpClient will not let a test forge Host. */
    private static int post(int port, String... headers) throws Exception {
        String body = "{\"model\":\"nope\"}";
        StringBuilder request = new StringBuilder("POST /api/generate HTTP/1.1\r\n");
        for (String header : headers) {
            request.append(header).append("\r\n");
        }
        request.append("Content-Length: ").append(body.length()).append("\r\nConnection: close\r\n\r\n").append(body);
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.getOutputStream().write(request.toString().getBytes(StandardCharsets.UTF_8));
            String status = new BufferedReader(new InputStreamReader(socket.getInputStream())).readLine();
            return Integer.parseInt(status.split(" ")[1]);
        }
    }
}
