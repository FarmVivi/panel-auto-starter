package fr.farmvivi.panelautostarter.panel.pterodactyl;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import fr.farmvivi.panelautostarter.panel.PanelClientFactory;
import fr.farmvivi.panelautostarter.panel.PanelServer;
import fr.farmvivi.panelautostarter.panel.PanelServerState;
import fr.farmvivi.panelautostarter.panel.PanelType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PterodactylPanelServerTest {
    @ParameterizedTest
    @EnumSource(PanelType.class)
    void retriesStateAfterARejectedRequest(PanelType type) throws IOException {
        HttpServer panel = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger requests = new AtomicInteger();
        panel.createContext("/api/client/servers/abcd1234/resources", exchange -> {
            int request = requests.incrementAndGet();
            reply(exchange, request == 1 ? 503 : 200,
                    request == 3 ? "{\"attributes\":{\"current_state\":\"other\"}}"
                            : "{\"attributes\":{\"current_state\":\"running\"}}");
        });
        panel.start();
        try {
            PanelServer server = server(type, panel);
            assertEquals(0, requests.get());
            assertThrows(IllegalStateException.class, server::retrieveState);
            assertEquals(PanelServerState.RUNNING, server.retrieveState());
            assertEquals(PanelServerState.UNKNOWN, server.retrieveState());
        } finally {
            panel.stop(0);
        }
    }

    @ParameterizedTest
    @EnumSource(PanelType.class)
    void sendsPowerSignalsWithoutWaitingForThePanel(PanelType type) throws IOException, InterruptedException {
        HttpServer panel = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new LinkedBlockingQueue<String>();
        var releaseResponse = new java.util.concurrent.Semaphore(0);
        panel.createContext("/api/client/servers/abcd1234/power", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " "
                    + exchange.getRequestHeaders().getFirst("Authorization") + " " + body);
            try {
                releaseResponse.tryAcquire(3, TimeUnit.SECONDS);
                exchange.sendResponseHeaders(204, -1);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        panel.start();
        try {
            PanelServer server = server(type, panel);
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), server::start);
            assertEquals("POST Bearer test-key {\"signal\":\"start\"}", requests.poll(2, TimeUnit.SECONDS));
            releaseResponse.release();
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), server::stop);
            assertEquals("POST Bearer test-key {\"signal\":\"stop\"}", requests.poll(2, TimeUnit.SECONDS));
        } finally {
            releaseResponse.release(2);
            panel.stop(0);
        }
    }

    private static PanelServer server(PanelType type, HttpServer panel) {
        String url = "http://127.0.0.1:" + panel.getAddress().getPort() + "/";
        return PanelClientFactory.create(type, url, "test-key").retrieveServer("abcd1234");
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        try (exchange) {
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
