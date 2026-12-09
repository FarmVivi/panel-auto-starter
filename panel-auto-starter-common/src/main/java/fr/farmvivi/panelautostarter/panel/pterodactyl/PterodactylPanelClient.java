package fr.farmvivi.panelautostarter.panel.pterodactyl;

import fr.farmvivi.panelautostarter.panel.PanelClient;
import fr.farmvivi.panelautostarter.panel.PanelServer;
import fr.farmvivi.panelautostarter.panel.PanelType;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Client REST partagé par les panels Pterodactyl et Pelican.
 */
public class PterodactylPanelClient implements PanelClient {
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final String serversUrl;
    private final String token;

    public PterodactylPanelClient(String url, String token) {
        this.serversUrl = URI.create(url).toASCIIString().replaceFirst("/+$", "") + "/api/client/servers/";
        this.token = token;
    }

    @Override
    public PanelType getType() {
        return PanelType.PTERODACTYL;
    }

    @Override
    public PanelServer retrieveServer(String identifier) {
        return new PterodactylPanelServer(identifier, serversUrl, token, http);
    }
}
