package com.mub.myunfinishedbusiness.dto;

import java.math.BigDecimal;
import java.util.List;

public record ReplayVerificationResponse(
    boolean matches,
    int eventCount,
    BigDecimal replayedFinalPrice,
    BigDecimal storedFinalPrice,
    List<String> discrepancies) {
}
