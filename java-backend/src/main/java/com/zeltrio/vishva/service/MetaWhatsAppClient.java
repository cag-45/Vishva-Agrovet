package com.zeltrio.vishva.service;

import com.zeltrio.vishva.config.VishvaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * Calls Meta's official WhatsApp Cloud API over HTTPS.
 */
@Service
public class MetaWhatsAppClient {

    private static final Logger log = LoggerFactory.getLogger(MetaWhatsAppClient.class);

    private final VishvaProperties properties;
    private final RestClient restClient;

    public MetaWhatsAppClient(VishvaProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .baseUrl("https://graph.facebook.com")
                .build();
    }

    public boolean sendPayload(Map<String, Object> payload) {
        if (!properties.meta().isConfigured()) {
            log.info("Meta credentials not configured; skipping outbound send to {}", payload.get("to"));
            return true;
        }
        String path = "/" + properties.meta().apiVersion() + "/" + properties.meta().phoneNumberId() + "/messages";
        try {
            String response = restClient.post()
                    .uri(path)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.meta().accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);
            log.info("Meta API sent to {} -> {}", payload.get("to"), response);
            return true;
        } catch (Exception ex) {
            log.error("Meta API error sending to {}: {}", payload.get("to"), ex.getMessage());
            return false;
        }
    }

    public boolean sendFollowupTemplate(String phone, String name, String product, String lang) {
        boolean isTe = "TE".equalsIgnoreCase(lang);
        String templateName = isTe ? properties.meta().templateTe() : properties.meta().templateEn();
        String langCode = isTe ? "te" : "en";

        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "to", phone,
                "type", "template",
                "template", Map.of(
                        "name", templateName,
                        "language", Map.of("code", langCode),
                        "components", List.of(Map.of(
                                "type", "body",
                                "parameters", List.of(
                                        Map.of("type", "text", "text", name),
                                        Map.of("type", "text", "text", product)
                                )
                        ))
                )
        );
        return sendPayload(payload);
    }
}
