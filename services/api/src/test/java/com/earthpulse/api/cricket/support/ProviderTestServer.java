package com.earthpulse.api.cricket.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Local HTTP server used by adapter tests. It never contacts a real provider,
 * so tests consume no provider quota and require no credentials.
 */
public final class ProviderTestServer implements AutoCloseable {

    private final HttpServer server;
    private final Queue<Response> responses = new ConcurrentLinkedQueue<>();
    private volatile String lastAuthorization;
    private volatile String lastRapidApiKey;
    private volatile String lastPath;
    private volatile String lastQuery;

    public ProviderTestServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    public void enqueue(int status, String body) {
        enqueue(status, body, 0L);
    }

    public void enqueue(int status, String body, long delayMs) {
        responses.add(new Response(status, body, delayMs));
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public String lastAuthorization() {
        return lastAuthorization;
    }

    public String lastRapidApiKey() {
        return lastRapidApiKey;
    }

    public String lastPath() {
        return lastPath;
    }

    public String lastQuery() {
        return lastQuery;
    }

    private void handle(HttpExchange exchange) throws IOException {
        lastPath = exchange.getRequestURI().getPath();
        lastQuery = exchange.getRequestURI().getRawQuery();
        lastAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
        lastRapidApiKey = exchange.getRequestHeaders().getFirst("x-rapidapi-key");

        Response response = responses.poll();
        if (response == null) {
            response = new Response(500, "{\"error\":\"no queued response\"}", 0L);
        }
        if (response.delayMs() > 0) {
            try {
                Thread.sleep(response.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        try {
            exchange.sendResponseHeaders(response.status(), bytes.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        } catch (IOException ignored) {
            // Client may have timed out deliberately.
        } finally {
            exchange.close();
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private record Response(int status, String body, long delayMs) {
    }
}
