package com.mub.myunfinishedbusiness.dto;

import java.util.UUID;

public record DailyGoalDto(
    UUID id,
    int position,
    String description,
    boolean completed
) {
}
