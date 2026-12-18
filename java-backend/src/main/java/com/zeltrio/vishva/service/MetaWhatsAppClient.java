package com.zeltrio.vishva.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

    public record SendResult(boolean ok, String wamid, String error) {}

    private final VishvaProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public MetaWhatsAppClient(VishvaProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .baseUrl("https://graph.facebook.com")
                .build();
    }

    public boolean sendPayload(Map<String, Object> payload) {
        return sendPayloadDetailed(payload).ok();
    }

    public SendResult sendPayloadDetailed(Map<String, Object> payload) {
        if (!properties.meta().isConfigured()) {
            log.info("Meta credentials not configured; skipping outbound send to {}", payload.get("to"));
            return new SendResult(true, null, null);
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
            String wamid = extractWamid(response);
            log.info("Meta API sent to {} (wamid={})", payload.get("to"), wamid);
            return new SendResult(true, wamid, null);
        } catch (Exception ex) {
            log.error("Meta API error sending to {}: {}", payload.get("to"), ex.getMessage());
            return new SendResult(false, null, ex.getMessage());
        }
    }

    private String extractWamid(String response) {
        if (response == null || response.isBlank()) return null;
        try {
            JsonNode root = objectMapper.readTree(response);
            String wamid = root.path("messages").path(0).path("id").asText("");
            return wamid.isBlank() ? null : wamid;
        } catch (Exception ignored) {
            return null;
        }
    }

    public Map<String, Object> buildTemplatePayload(
            String phone,
            String templateName,
            String langCode,
            List<String> bodyParams
    ) {
        List<Map<String, Object>> params = bodyParams.stream()
                .map(val -> Map.<String, Object>of("type", "text", "text", val == null ? "-" : val))
                .toList();

        return Map.of(
                "messaging_product", "whatsapp",
                "to", phone,
                "type", "template",
                "template", Map.of(
                        "name", templateName,
                        "language", Map.of("code", langCode),
                        "components", List.of(Map.of(
                                "type", "body",
                                "parameters", params
                        ))
                )
        );
    }

    public boolean sendFollowupTemplate(String phone, String name, String product, String lang) {
        boolean isTe = "TE".equalsIgnoreCase(lang);
        String templateName = isTe ? properties.meta().templateTe() : properties.meta().templateEn();
        String langCode = isTe ? "te" : "en";
        return sendPayload(buildTemplatePayload(phone, templateName, langCode, List.of(name, product)));
    }
}
