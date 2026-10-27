package com.mub.myunfinishedbusiness.controller;

import com.mub.myunfinishedbusiness.dto.GrowthEventResponse;
import com.mub.myunfinishedbusiness.dto.ReplayVerificationResponse;
import com.mub.myunfinishedbusiness.dto.StockChartPointResponse;
import com.mub.myunfinishedbusiness.dto.StockSummaryResponse;
import com.mub.myunfinishedbusiness.service.GrowthLedgerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/stock")
@RequiredArgsConstructor
public class StockController {

    private final GrowthLedgerService growthLedgerService;

    /**
     * Returns authoritative current price, latest event delta/% change, 7-day SMA, ATH, ATL, and day count.
     */
    @GetMapping("/summary")
    public ResponseEntity<StockSummaryResponse> getSummary() {
        return ResponseEntity.ok(growthLedgerService.getAuthoritativeSummary());
    }

    /**
     * Returns authoritative grouped daily time-series chart points filtered by range: 1W | 1M | ALL.
     */
    @GetMapping("/chart")
    public ResponseEntity<List<StockChartPointResponse>> getChartData(
        @RequestParam(defaultValue = "ALL") String range
    ) {
        return ResponseEntity.ok(growthLedgerService.getAuthoritativeChart(range));
    }

    /**
     * Returns the append-only growth_event ledger ordered by sequenceNumber.
     */
    @GetMapping("/events")
    public ResponseEntity<List<GrowthEventResponse>> getEvents() {
        return ResponseEntity.ok(growthLedgerService.getCurrentUserEvents());
    }

    /**
     * Replays all stored growth events deterministically and verifies integrity against stored state.
     */
    @GetMapping("/replay")
    public ResponseEntity<ReplayVerificationResponse> verifyReplay() {
        return ResponseEntity.ok(growthLedgerService.verifyCurrentUserReplay());
    }
}
