package com.mub.myunfinishedbusiness.dto;

public record AuthFeaturesResponse(
    boolean passwordResetEnabled,
    boolean demoEnabled,
    String aiMode,
    boolean externalAiConfigured,
    String aiProviderLabel,
    String aiPrivacyNotice
) {
}
