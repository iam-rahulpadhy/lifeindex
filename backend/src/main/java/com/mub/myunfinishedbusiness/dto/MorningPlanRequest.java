package com.mub.myunfinishedbusiness.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
public class MorningPlanRequest {

    @NotNull(message = "Goals list is required")
    @Size(max = 10, message = "A daily plan may contain at most 10 goals")
    @Valid
    private List<DailyGoalDraftItem> goals;

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported field in morning plan payload: " + name);
    }
}
