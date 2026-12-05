package com.lifeindex.repository;

import com.lifeindex.engine.Scoring;
import com.lifeindex.model.JournalAnalysis;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Repository
public class GrowthRepository {
    private final Store store;
    public GrowthRepository(Store store) { this.store = store; }
    public List<Map<String, Object>> events(UUID user) {
        return store.rows("SELECT * FROM growth_events WHERE user_id=? ORDER BY sequence_number DESC", user);
    }
    public Map<String, Object> latest(UUID user) {
        return store.one("SELECT * FROM growth_events WHERE user_id=? ORDER BY sequence_number DESC LIMIT 1", user);
    }
    public List<Integer> recent(UUID user) {
        return store.integers("SELECT progress_assessment FROM growth_events WHERE user_id=? AND NOT rest_or_context AND NOT ambiguous_or_insufficient ORDER BY sequence_number DESC LIMIT 7", user);
    }
    public Map<String, Object> stats(UUID user) {
        return store.require("SELECT count(*) AS total_entries,max(new_price) AS all_time_high,min(new_price) AS all_time_low FROM growth_events WHERE user_id=?", user);
    }
    public Object movingAverage(UUID user) {
        return store.require("SELECT avg(new_price) AS seven_day_sma FROM (SELECT new_price FROM growth_events WHERE user_id=? ORDER BY sequence_number DESC LIMIT 7) t", user).get("sevenDaySma");
    }
    public List<Map<String, Object>> chart(UUID user, LocalDate from) {
        return store.rows("""
            SELECT effective_date AS entry_date,new_price AS closing_price,applied_percent AS percentage_change,
              1 AS event_count,sequence_number AS latest_sequence,applied_at AS latest_applied_at
              FROM growth_events WHERE user_id=? AND effective_date>=? ORDER BY effective_date
            """,user,from);
    }
    public void append(UUID checkin, UUID user, long sequence, LocalDate day, boolean rest, int total, int completed,
                       BigDecimal price, BigDecimal delta, BigDecimal actualPercent, Scoring.Result score, JournalAnalysis analysis) {
        store.update("""
            INSERT INTO growth_events(id,user_id,sequence_number,effective_date,progress_assessment,rest_or_context,ambiguous_or_insufficient,
              goals_total,goals_completed,baseline,progress_component,baseline_component,goal_component,applied_percent,old_price,new_price,price_delta,
              summary_points,evidence_explanation,provider,scoring_version) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, checkin,user,sequence,day,analysis.assessment(),rest,analysis.ambiguous(),total,completed,
            score.baseline(),score.progress(),score.adjustment(),score.goals(),actualPercent,price,score.next(),delta,
            store.encode(analysis.summary()),analysis.explanation(),analysis.provider(),Scoring.VERSION);
    }
}
