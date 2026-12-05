package com.lifeindex.repository;

import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.*;

@Repository
public class CheckInRepository {
    private final Store store;
    public CheckInRepository(Store store) { this.store = store; }

    public List<Map<String, Object>> history(UUID user) {
        return store.rows("SELECT * FROM checkins WHERE user_id=? ORDER BY local_date DESC", user);
    }
    public Map<String, Object> find(UUID user, UUID checkin) {
        return store.require("SELECT * FROM checkins WHERE user_id=? AND id=?", user, checkin);
    }
    public Map<String, Object> today(UUID user, LocalDate day) {
        return store.one("SELECT * FROM checkins WHERE user_id=? AND local_date=?", user, day);
    }
    public void create(UUID user, LocalDate day, String zone) {
        store.update("INSERT INTO checkins(id,user_id,local_date,timezone) VALUES (?,?,?,?) ON CONFLICT (user_id,local_date) DO NOTHING", UUID.randomUUID(),user,day,zone);
    }
    public void savePlan(UUID id, String goals, boolean commit) {
        store.update("UPDATE checkins SET goals=?,status=?,plan_committed_at=" + (commit ? "now()" : "NULL") + ",revision=revision+1 WHERE id=?",
            goals, commit ? "PLAN_COMMITTED" : "PLAN_DRAFT", id);
    }
    public void saveReflection(UUID id, String goals, String journal, boolean rest, String context, String tags) {
        store.update("UPDATE checkins SET goals=?,journal_text=?,rest_or_context=?,context_note=?,tags=?,journal_updated_at=now(),evaluation_preview=NULL,revision=revision+1 WHERE id=?",
            goals,journal,rest,context,tags,id);
    }
    public void savePreview(UUID id, String analysis) {
        store.update("UPDATE checkins SET evaluation_preview=?,revision=revision+1 WHERE id=?", analysis, id);
    }
    public void markEvaluated(UUID id, String confirmedGoals) {
        store.update("UPDATE checkins SET goals=?,evaluation_preview=NULL,status='EVALUATED',submitted_at=now(),revision=revision+1 WHERE id=?", confirmedGoals, id);
    }
}
