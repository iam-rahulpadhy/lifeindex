package com.mub.myunfinishedbusiness.controller;

import com.mub.myunfinishedbusiness.dto.DailyCheckInResponse;
import com.mub.myunfinishedbusiness.dto.EveningReflectionRequest;
import com.mub.myunfinishedbusiness.dto.MorningPlanRequest;
import com.mub.myunfinishedbusiness.service.DailyCheckInService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/checkins")
@RequiredArgsConstructor
public class DailyCheckInController {

  private final DailyCheckInService checkInService;

  @GetMapping("/today")
  public ResponseEntity<DailyCheckInResponse> getToday() {
    return ResponseEntity.ok(checkInService.getTodayCheckIn());
  }

  @GetMapping
  public ResponseEntity<List<DailyCheckInResponse>> getHistory() {
    return ResponseEntity.ok(checkInService.getHistory());
  }

  @GetMapping("/{id}")
  public ResponseEntity<DailyCheckInResponse> getOne(@PathVariable UUID id) {
    return ResponseEntity.ok(checkInService.getCheckIn(id));
  }

  @PutMapping("/today/plan")
  public ResponseEntity<DailyCheckInResponse> savePlanDraft(
      @Valid @RequestBody MorningPlanRequest request) {
    return ResponseEntity.ok(checkInService.saveMorningPlanDraft(request));
  }

  @PostMapping("/today/plan/commit")
  public ResponseEntity<DailyCheckInResponse> commitPlan(
      @Valid @RequestBody(required = false) MorningPlanRequest request) {
    return ResponseEntity.ok(checkInService.commitMorningPlan(request));
  }

  @PutMapping("/today/evening")
  public ResponseEntity<DailyCheckInResponse> saveEveningDraft(
      @Valid @RequestBody EveningReflectionRequest request) {
    return ResponseEntity.ok(checkInService.saveEveningDraft(request));
  }

  @PostMapping("/today/submit")
  public ResponseEntity<DailyCheckInResponse> submitReflection(
      @Valid @RequestBody(required = false) EveningReflectionRequest request) {
    return ResponseEntity.accepted().body(checkInService.submitEveningReflection(request));
  }

  @PostMapping("/{id}/abandon")
  public ResponseEntity<DailyCheckInResponse> abandonPending(@PathVariable UUID id) {
    return ResponseEntity.ok(checkInService.abandonPendingCheckIn(id));
  }
}
