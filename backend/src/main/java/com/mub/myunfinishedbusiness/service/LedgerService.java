package com.mub.myunfinishedbusiness.service;

import com.mub.myunfinishedbusiness.dto.DailyLedgerRequest;
import com.mub.myunfinishedbusiness.dto.DailyLedgerResponse;
import com.mub.myunfinishedbusiness.dto.StockSummaryResponse;
import com.mub.myunfinishedbusiness.entity.DailyLedger;
import com.mub.myunfinishedbusiness.entity.User;
import com.mub.myunfinishedbusiness.repository.DailyLedgerRepository;
import com.mub.myunfinishedbusiness.repository.UserRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LedgerService {

    private static final int SMA_PERIOD = 7;

    private final DailyLedgerRepository ledgerRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    private User currentUser() {
        String username = SecurityContextHolder.getContext()
            .getAuthentication().getName();
        return userRepository.findByUsername(username)
            .orElseThrow(() -> new EntityNotFoundException("Authenticated user not found"));
    }

    @Transactional
    public DailyLedgerResponse createEntry(DailyLedgerRequest req) {
        User user = currentUser();

        if (ledgerRepository.findByUserAndEntryDate(user, req.getEntryDate()).isPresent()) {
            throw new IllegalArgumentException(
                "An entry for " + req.getEntryDate() + " already exists."
            );
        }

        BigDecimal percentChange = calculatePercentChange(user, req.getEntryDate(), req.getClosingPrice());

        DailyLedger ledger = DailyLedger.builder()
            .user(user)
            .entryDate(req.getEntryDate())
            .closingPrice(req.getClosingPrice())
            .percentageChange(percentChange)
            .summaryText(req.getSummaryText())
            .completedDisciplines(req.getCompletedDisciplines())
            .tags(req.getTags())
            .build();

        DailyLedger saved = ledgerRepository.save(ledger);
        recalculateNextEntryPercentChange(user, saved.getEntryDate());
        return DailyLedgerResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<DailyLedgerResponse> getAllEntries() {
        User user = currentUser();
        return ledgerRepository.findByUserOrderByEntryDateAsc(user)
            .stream()
            .map(DailyLedgerResponse::from)
            .toList();
    }

    @Transactional(readOnly = true)
    public List<DailyLedgerResponse> getEntriesByRange(LocalDate start, LocalDate end) {
        User user = currentUser();
        return ledgerRepository
            .findByUserAndEntryDateBetweenOrderByEntryDateAsc(user, start, end)
            .stream()
            .map(DailyLedgerResponse::from)
            .toList();
    }

    @Transactional(readOnly = true)
    public DailyLedgerResponse getEntry(UUID id) {
        User user = currentUser();
        DailyLedger ledger = ledgerRepository.findById(id)
            .filter(l -> l.getUser().getId().equals(user.getId()))
            .orElseThrow(() -> new EntityNotFoundException("Ledger entry not found: " + id));
        return DailyLedgerResponse.from(ledger);
    }

    @Transactional
    public DailyLedgerResponse updateEntry(UUID id, DailyLedgerRequest req) {
        User user = currentUser();
        DailyLedger ledger = ledgerRepository.findById(id)
            .filter(l -> l.getUser().getId().equals(user.getId()))
            .orElseThrow(() -> new EntityNotFoundException("Ledger entry not found: " + id));

        LocalDate oldDate = ledger.getEntryDate();
        if (!oldDate.equals(req.getEntryDate())
            && ledgerRepository.findByUserAndEntryDate(user, req.getEntryDate()).isPresent()) {
            throw new IllegalArgumentException(
                "An entry for " + req.getEntryDate() + " already exists."
            );
        }

        BigDecimal percentChange = calculatePercentChange(user, req.getEntryDate(), req.getClosingPrice());

        ledger.setEntryDate(req.getEntryDate());
        ledger.setClosingPrice(req.getClosingPrice());
        ledger.setPercentageChange(percentChange);
        ledger.setSummaryText(req.getSummaryText());
        ledger.setCompletedDisciplines(req.getCompletedDisciplines());
        ledger.setTags(req.getTags());

        DailyLedger saved = ledgerRepository.save(ledger);

        if (!oldDate.equals(req.getEntryDate())) {
            recalculateNextEntryPercentChange(user, oldDate);
        }
        recalculateNextEntryPercentChange(user, saved.getEntryDate());

        return DailyLedgerResponse.from(saved);
    }

    @Transactional
    public void deleteEntry(UUID id) {
        User user = currentUser();
        DailyLedger ledger = ledgerRepository.findById(id)
            .filter(l -> l.getUser().getId().equals(user.getId()))
            .orElseThrow(() -> new EntityNotFoundException("Ledger entry not found: " + id));
        LocalDate deletedDate = ledger.getEntryDate();
        ledgerRepository.delete(ledger);
        recalculateNextEntryPercentChange(user, deletedDate);
    }

    @Transactional(readOnly = true)
    public StockSummaryResponse getStockSummary() {
        User user = currentUser();
        BigDecimal initialIndex = effectiveInitialIndex(user);

        List<DailyLedger> all = ledgerRepository.findByUserOrderByEntryDateAsc(user);
        if (all.isEmpty()) {
            return StockSummaryResponse.builder()
                .currentPrice(initialIndex)
                .dailyChange(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .dailyChangePercent(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP))
                .sevenDaySma(null)
                .allTimeHigh(null)
                .allTimeLow(null)
                .totalEntries(0)
                .build();
        }

        DailyLedger latest = all.get(all.size() - 1);
        BigDecimal currentPrice = latest.getClosingPrice();
        BigDecimal dailyChangePct = latest.getPercentageChange() != null
            ? latest.getPercentageChange()
            : BigDecimal.ZERO;

        BigDecimal previousPrice = all.size() >= 2
            ? all.get(all.size() - 2).getClosingPrice()
            : initialIndex;
        BigDecimal dailyChange = currentPrice.subtract(previousPrice);

        BigDecimal sma = calculateSma(user);
        BigDecimal ath = ledgerRepository.findAllTimeHigh(user).orElse(null);
        BigDecimal atl = ledgerRepository.findAllTimeLow(user).orElse(null);

        return StockSummaryResponse.builder()
            .currentPrice(currentPrice)
            .dailyChange(dailyChange.setScale(2, RoundingMode.HALF_UP))
            .dailyChangePercent(dailyChangePct)
            .sevenDaySma(sma)
            .allTimeHigh(ath)
            .allTimeLow(atl)
            .totalEntries(all.size())
            .build();
    }

    @Transactional(readOnly = true)
    public List<DailyLedgerResponse> getChartData(String range) {
        User user = currentUser();
        LocalDate end = LocalDate.now(clock);
        LocalDate start = switch (range.toUpperCase()) {
            case "1W" -> end.minusWeeks(1);
            case "1M" -> end.minusMonths(1);
            default -> LocalDate.of(2000, 1, 1);
        };
        return ledgerRepository
            .findByUserAndEntryDateBetweenOrderByEntryDateAsc(user, start, end)
            .stream()
            .map(DailyLedgerResponse::from)
            .toList();
    }

    private BigDecimal calculateSma(User user) {
        List<DailyLedger> recent = ledgerRepository
            .findTopNByUserOrderByEntryDateDesc(user, SMA_PERIOD);

        if (recent.size() < SMA_PERIOD) return null;

        BigDecimal sum = recent.stream()
            .map(DailyLedger::getClosingPrice)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        return sum.divide(BigDecimal.valueOf(SMA_PERIOD), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal calculatePercentChange(User user, LocalDate date, BigDecimal newPrice) {
        Optional<DailyLedger> prev = ledgerRepository.findPreviousEntry(user, date);
        BigDecimal prevPrice = prev.map(DailyLedger::getClosingPrice)
            .orElseGet(() -> effectiveInitialIndex(user));

        if (prevPrice.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        return newPrice.subtract(prevPrice)
            .divide(prevPrice, 6, RoundingMode.HALF_UP)
            .multiply(BigDecimal.valueOf(100))
            .setScale(4, RoundingMode.HALF_UP);
    }

    private void recalculateNextEntryPercentChange(User user, LocalDate date) {
        ledgerRepository.findNextEntry(user, date).ifPresent(next -> {
            BigDecimal percentChange = calculatePercentChange(user, next.getEntryDate(), next.getClosingPrice());
            next.setPercentageChange(percentChange);
            ledgerRepository.save(next);
        });
    }

    private static BigDecimal effectiveInitialIndex(User user) {
        return user.getInitialIndex() != null ? user.getInitialIndex() : User.DEFAULT_INITIAL_INDEX;
    }
}
