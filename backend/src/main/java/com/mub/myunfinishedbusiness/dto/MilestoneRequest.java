package com.mub.myunfinishedbusiness.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

@Data
public class MilestoneRequest {
  @NotBlank(message = "Title is required")
  @Size(max = 100, message = "Title cannot exceed 100 characters")
  private String title;

  @NotNull(message = "Target date is required")
  private LocalDate targetDate;

  @JsonProperty("isCompleted")
  @JsonAlias("completed")
  private boolean isCompleted;
}
