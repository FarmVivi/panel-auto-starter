package fr.farmvivi.panelautostarter.panel.pterodactyl;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import fr.farmvivi.panelautostarter.panel.PanelServer;
import fr.farmvivi.panelautostarter.panel.PanelServerState;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.logging.Logger;

/**
 * Les routes client résolvent elles-mêmes l'identifiant du serveur, ce qui
 * évite une requête préalable et permet de réessayer après une panne du panel.
 */
final class PterodactylPanelServer implements PanelServer {
    private static final Logger LOGGER = Logger.getLogger(PterodactylPanelServer.class.getName());
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final String identifier;
    private final String serverUrl;
    private final String token;
    private final HttpClient http;

    PterodactylPanelServer(String identifier, String serversUrl, String token, HttpClient http) {
        if (identifier.isBlank() || identifier.equals(".") || identifier.equals("..")) {
            throw new IllegalArgumentException("Identifiant de serveur invalide");
        }
        this.identifier = identifier;
        this.serverUrl = serversUrl + URLEncoder.encode(identifier, StandardCharsets.UTF_8).replace("+", "%20");
        this.token = token;
        this.http = http;
    }

    @Override
    public String getIdentifier() {
        return identifier;
    }

    @Override
    public PanelServerState retrieveState() {
        HttpResponse<String> response;
        try {
            response = http.send(request("resources").GET().build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Lecture de l'état du panel interrompue", exception);
        } catch (IOException exception) {
            throw new IllegalStateException("Lecture de l'état du panel impossible", exception);
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Lecture de l'état du panel : HTTP " + response.statusCode());
        }
        JsonElement state = JsonParser.parseString(response.body()).getAsJsonObject()
                .getAsJsonObject("attributes").get("current_state");
        if (state == null || state.isJsonNull()) {
            return PanelServerState.UNKNOWN;
        }
        return switch (state.getAsString()) {
            case "offline", "stopped" -> PanelServerState.OFFLINE;
            case "starting" -> PanelServerState.STARTING;
            case "running" -> PanelServerState.RUNNING;
            case "stopping" -> PanelServerState.STOPPING;
            default -> PanelServerState.UNKNOWN;
        };
    }

    @Override
    public void start() {
        sendPower("start");
    }

    @Override
    public void stop() {
        sendPower("stop");
    }

    private HttpRequest.Builder request(String endpoint) {
        return HttpRequest.newBuilder(URI.create(serverUrl + "/" + endpoint))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token);
    }

    private void sendPower(String signal) {
        HttpRequest request = request("power")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"signal\":\"" + signal + "\"}"))
                .build();
        // Une réponse manquante ne permet pas de savoir si le signal a été reçu.
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, failure) -> {
            if (failure != null) {
                LOGGER.warning(() -> "Signal " + signal + " vers le panel impossible : "
                        + failure.getClass().getSimpleName());
            } else if (response.statusCode() < 200 || response.statusCode() >= 300) {
                LOGGER.warning(() -> "Signal " + signal + " vers le panel refusé : HTTP " + response.statusCode());
            }
        });
    }
}
