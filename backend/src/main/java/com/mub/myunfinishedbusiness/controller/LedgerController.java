package com.mub.myunfinishedbusiness.controller;

import com.mub.myunfinishedbusiness.dto.DailyLedgerRequest;
import com.mub.myunfinishedbusiness.dto.DailyLedgerResponse;
import com.mub.myunfinishedbusiness.service.LedgerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/ledger")
@RequiredArgsConstructor
public class LedgerController {

    private static final String MANUAL_MUTATION_DISABLED =
        "Manual price mutations and historical ledger edits are disabled in LifeIndex. Use /api/checkins instead.";

    private final LedgerService ledgerService;

    @GetMapping
    public ResponseEntity<List<DailyLedgerResponse>> getAll() {
        return ResponseEntity.ok(ledgerService.getAllEntries());
    }

    @GetMapping("/{id}")
    public ResponseEntity<DailyLedgerResponse> getOne(@PathVariable UUID id) {
        return ResponseEntity.ok(ledgerService.getEntry(id));
    }

    @PostMapping
    public ResponseEntity<DailyLedgerResponse> create(
        @Valid @RequestBody DailyLedgerRequest request
    ) {
        throw new ResponseStatusException(HttpStatus.GONE, MANUAL_MUTATION_DISABLED);
    }

    @PutMapping("/{id}")
    public ResponseEntity<DailyLedgerResponse> update(
        @PathVariable UUID id,
        @Valid @RequestBody DailyLedgerRequest request
    ) {
        throw new ResponseStatusException(HttpStatus.GONE, MANUAL_MUTATION_DISABLED);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        throw new ResponseStatusException(HttpStatus.GONE, MANUAL_MUTATION_DISABLED);
    }
}
