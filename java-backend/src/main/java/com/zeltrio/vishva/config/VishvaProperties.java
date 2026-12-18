package com.zeltrio.vishva.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties bound from application.yml / environment variables.
 */
@ConfigurationProperties(prefix = "vishva")
public record VishvaProperties(
        MetaProperties meta,
        CrmProperties crm,
        SecurityProperties security,
        String salesRepPhone,
        int followupDays,
        int slaHours
) {
    public record MetaProperties(
            String phoneNumberId,
            String accessToken,
            String verifyToken,
            String appSecret,
            String apiVersion,
            String templateEn,
            String templateTe,
            String templateOrderEn,
            String templateOrderTe,
            String templateEmployeeUpdate,
            boolean useTemplatesForAlerts
    ) {
        public boolean isConfigured() {
            return phoneNumberId != null && !phoneNumberId.isBlank() && !phoneNumberId.startsWith("PASTE_")
                    && accessToken != null && !accessToken.isBlank() && !accessToken.startsWith("PASTE_");
        }
    }

    public record CrmProperties(
            String provider,
            String baseUrl,
            String apiKey,
            String webhookSecret,
            boolean pollEnabled
    ) {
    }

    public record SecurityProperties(
            boolean strictMode,
            int rateLimitPerMinute
    ) {
    }
}
