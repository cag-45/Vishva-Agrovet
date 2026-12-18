package com.zeltrio.vishva.security;

import com.zeltrio.vishva.config.VishvaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Fails fast on startup in strict production mode if critical secrets are missing or placeholders.
 */
@Component
public class StartupSecurityValidator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupSecurityValidator.class);
    private final VishvaProperties properties;

    public StartupSecurityValidator(VishvaProperties properties) {
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (properties.security() == null || !properties.security().strictMode()) {
            log.info("Running with strict-mode=false (local/test profile)");
            return;
        }

        String appSecret = properties.meta() != null ? properties.meta().appSecret() : null;
        if (isMissingOrPlaceholder(appSecret)) {
            throw new IllegalStateException("STRICT_SECURITY: META_APP_SECRET must be configured in production");
        }

        String crmSecret = properties.crm() != null ? properties.crm().webhookSecret() : null;
        if (isMissingOrPlaceholder(crmSecret) || "local-crm-secret".equals(crmSecret)) {
            throw new IllegalStateException("STRICT_SECURITY: CRM_WEBHOOK_SECRET must be configured with a strong secret in production");
        }

        String verifyToken = properties.meta().verifyToken();
        if ("vishva_demo_2026".equals(verifyToken)) {
            log.warn("SECURITY WARNING: META_VERIFY_TOKEN is still set to the demo default; rotate it for production");
        }
        log.info("Strict production security checks passed");
    }

    private boolean isMissingOrPlaceholder(String value) {
        return value == null || value.isBlank()
                || value.startsWith("PASTE_")
                || value.startsWith("replace_with_");
    }
}
