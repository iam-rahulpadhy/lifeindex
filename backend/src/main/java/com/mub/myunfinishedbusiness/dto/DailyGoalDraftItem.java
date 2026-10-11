package com.mub.myunfinishedbusiness.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
public class DailyGoalDraftItem {

    private UUID id;

    @NotBlank(message = "Goal description cannot be blank")
    @Size(max = 200, message = "Goal description cannot exceed 200 characters")
    private String description;

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported field in goal payload: " + name);
    }
}
