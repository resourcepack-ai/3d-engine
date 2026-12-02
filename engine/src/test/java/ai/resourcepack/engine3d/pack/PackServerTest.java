package ai.resourcepack.engine3d.pack;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackServerTest {

    private PackServer server;
    private final List<Socket> idle = new ArrayList<>();

    @AfterEach
    void stop() throws IOException {
        for (Socket socket : idle) {
            socket.close();
        }
        if (server != null) {
            server.stop();
        }
    }

    private static byte[][] ask(int port, String request) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5_000);
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            byte[] all = socket.getInputStream().readAllBytes();
            int split = new String(all, StandardCharsets.ISO_8859_1).indexOf("\r\n\r\n");
            byte[] body = new byte[all.length - split - 4];
            System.arraycopy(all, split + 4, body, 0, body.length);
            return new byte[][]{new String(all, 0, split, StandardCharsets.ISO_8859_1).getBytes(StandardCharsets.US_ASCII), body};
        }
    }

    @Test
    void servesTheCurrentPackAndNothingElse() throws IOException {
        byte[] zip = new byte[300_000];
        new java.util.Random(3).nextBytes(zip);
        server = new PackServer("127.0.0.1", 0);
        server.serve(new PackBuilder.Pack(zip, new byte[20], "ab".repeat(20)));
        int port = server.port();

        byte[][] got = ask(port, "GET /pack/" + "ab".repeat(20) + ".zip HTTP/1.1\r\nHost: x\r\n\r\n");
        assertTrue(new String(got[0], StandardCharsets.US_ASCII).startsWith("HTTP/1.1 200"));
        assertArrayEquals(zip, got[1]);
        assertTrue(new String(ask(port, "GET /pack/" + "cd".repeat(20) + ".zip HTTP/1.1\r\n\r\n")[0], StandardCharsets.US_ASCII)
                .startsWith("HTTP/1.1 404"));
    }

    @Test
    void connectionsThatSendNothingDoNotBlockADownload() throws IOException {
        byte[] zip = "a pack".getBytes(StandardCharsets.US_ASCII);
        server = new PackServer("127.0.0.1", 0);
        server.serve(new PackBuilder.Pack(zip, new byte[20], "ab".repeat(20)));
        int port = server.port();
        // More than the old server's two workers, each holding one open.
        for (int i = 0; i < 6; i++) {
            Socket socket = new Socket("127.0.0.1", port);
            socket.getOutputStream().write('G');
            idle.add(socket);
        }
        long started = System.currentTimeMillis();
        assertArrayEquals(zip, ask(port, "GET /pack/" + "ab".repeat(20) + ".zip HTTP/1.1\r\n\r\n")[1]);
        assertTrue(System.currentTimeMillis() - started < 3_000, "the download waited behind idle connections");
    }
}
