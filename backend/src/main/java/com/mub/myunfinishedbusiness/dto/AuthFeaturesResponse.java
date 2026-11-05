package com.mub.myunfinishedbusiness.dto;

public record AuthFeaturesResponse(
    boolean passwordResetEnabled,
    String aiMode,
    boolean externalAiConfigured,
    String aiProviderLabel,
    String aiPrivacyNotice
) {
}
