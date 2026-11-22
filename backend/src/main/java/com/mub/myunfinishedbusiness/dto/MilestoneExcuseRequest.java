package com.mub.myunfinishedbusiness.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MilestoneExcuseRequest {

    @Size(max = 300, message = "Excuse note cannot exceed 300 characters")
    private String reason;
}
