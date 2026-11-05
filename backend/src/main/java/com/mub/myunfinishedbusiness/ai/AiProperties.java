package com.mub.myunfinishedbusiness.ai;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@ConfigurationProperties(prefix = "app.ai")
@Getter
@Setter
public class AiProperties {

    private String mode = "synthetic";
    private String promptVersion = "journal-extract-v1";
    private Gemini gemini = new Gemini();

    public boolean isExternalModeConfigured() {
        return "gemini".equalsIgnoreCase(mode)
            && StringUtils.hasText(gemini.getApiKey())
            && StringUtils.hasText(gemini.getBaseUrl())
            && StringUtils.hasText(gemini.getModel());
    }

    public String activeProviderLabel() {
        if ("gemini".equalsIgnoreCase(mode)) {
            return StringUtils.hasText(gemini.getApiKey())
                ? "Gemini (" + gemini.getModel() + ")"
                : "Gemini (API key not configured)";
        }
        return "Synthetic Deterministic Demo (Offline)";
    }

    @Getter
    @Setter
    public static class Gemini {
        private String apiKey = "";
        private String model = "gemini-4-hydrogen";
        private String baseUrl = "https://generativelanguage.googleapis.com";
        private long connectTimeoutMs = 5000;
        private long requestTimeoutMs = 15000;
    }
}
