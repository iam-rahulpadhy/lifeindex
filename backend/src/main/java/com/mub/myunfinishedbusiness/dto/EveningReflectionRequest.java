package com.mub.myunfinishedbusiness.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
public class EveningReflectionRequest {

    @Size(max = 20, message = "Too many goal selections")
    private List<UUID> completedGoalIds;

    @Size(max = 5000, message = "Journal reflection cannot exceed 5000 characters")
    private String journalText;

    private boolean restOrContext;

    @Size(max = 500, message = "Context note cannot exceed 500 characters")
    private String contextNote;

    @Size(max = 500, message = "Tags cannot exceed 500 characters")
    private String tags;

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported field in evening reflection payload: " + name);
    }
}
