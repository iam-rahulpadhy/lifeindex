package com.lifeindex;

import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.Principal;
import java.time.*;
import java.util.*;
import static com.lifeindex.Api.*;
import static com.lifeindex.Accounts.uid;

@RestController
@RequestMapping("/api/checkins")
class CheckIns {
    record Goal(String id, int position, String description, boolean completed) {}
    private final Store store;
    private final JournalAI ai;
    CheckIns(Store store, JournalAI ai) {
        this.store = store;
        this.ai = ai;
    }
    @GetMapping("/today") Map<String, Object> today(Principal p) {
        return view(todayRow(uid(p), store.user(uid(p)), false));
    }
    @GetMapping List<Map<String, Object>> history(Principal p) {
        return store.rows("SELECT * FROM checkins WHERE user_id=? ORDER BY local_date DESC", uid(p)).stream().map(this::view).toList();
    }
    @GetMapping("/{id}") Map<String, Object> get(Principal p, @PathVariable String id) {
        return view(find(uid(p), Api.id(id)));
    }
    @PutMapping("/today/plan") Map<String, Object> draft(Principal p, @RequestBody Map<String, Object> body) {
        return plan(uid(p), body, false);
    }
    @PostMapping("/today/plan/commit") Map<String, Object> commit(Principal p, @RequestBody(required=false) Map<String, Object> body) {
        return plan(uid(p), body, true);
    }
    @PutMapping("/today/evening") Map<String, Object> evening(Principal p, @RequestBody Map<String, Object> body) {
        return store.tx(() -> {
            UUID user = uid(p);
            var row = todayRow(user, store.lockUser(user), false);
            requireCommitted(row);
            return view(saveReflection(user, row, body));
        });
    }
    private Map<String, Object> plan(UUID user, Map<String, Object> body, boolean commit) {
        return store.tx(() -> {
            var row = todayRow(user, store.lockUser(user), true);
            if (!row.get("status").equals("PLAN_DRAFT")) throw conflict("Today's goals are already committed.");
            List<Goal> goals = body == null ? goals(row) : parseGoals(body);
            store.update("UPDATE checkins SET goals=?,status=?,plan_committed_at=" + (commit ? "now()" : "NULL") + ",revision=revision+1 WHERE id=?",
                store.encode(goals), commit ? "PLAN_COMMITTED" : "PLAN_DRAFT", row.get("id"));
            return view(find(user, (UUID) row.get("id")));
        });
    }
    // Phase 1: save the draft. No network call inside the database transaction.
    @PostMapping("/today/submit") Map<String, Object> submit(Principal p, @RequestBody(required=false) Map<String, Object> body) {
        UUID user = uid(p);
        var prepared = store.tx(() -> {
            var account = store.lockUser(user);
            var row = todayRow(user, account, false);
            if (row.get("status").equals("EVALUATED")) return row;
            requireCommitted(row);
            if (body != null) row = saveReflection(user, row, body);
            if (((String) row.get("journalText")).isBlank()) throw bad("Write an evening reflection before submitting.");
            row.put("consent", account.get("aiAnalysisOptIn"));
            return row;
        });
        if (prepared.get("status").equals("EVALUATED")) return view(prepared);
        var analysis = ai.evaluate((String) prepared.get("journalText"), (String) prepared.get("contextNote"), goals(prepared),
            Boolean.TRUE.equals(prepared.get("restOrContext")), Boolean.TRUE.equals(prepared.get("consent")));
        // Phase 2: serialize index writes per user and reject results for a changed draft.
        return store.tx(() -> finish(user, prepared, analysis));
    }
    private Map<String, Object> finish(UUID user, Map<String, Object> prepared, JournalAI.Analysis analysis) {
        var account = store.lockUser(user);
        UUID checkin = (UUID) prepared.get("id");
        var row = find(user, checkin);
        if (row.get("status").equals("EVALUATED")) return view(row);
        requireCommitted(row);
        if (!row.get("revision").equals(prepared.get("revision"))) throw conflict("Your draft changed during evaluation. Submit again.");
        if (analysis.provider().startsWith("gemini:") && !Boolean.TRUE.equals(account.get("aiAnalysisOptIn"))) throw conflict("External AI consent was withdrawn. No index change applied.");
        var previous = store.one("SELECT sequence_number,new_price,effective_date FROM growth_events WHERE user_id=? ORDER BY sequence_number DESC LIMIT 1", user);
        String day = (String) row.get("localDate");
        if (previous != null && day.compareTo((String) previous.get("effectiveDate")) <= 0) throw conflict("Cannot evaluate a date before the latest index entry. Check your timezone.");
        BigDecimal price = previous == null ? new BigDecimal("100.00") : (BigDecimal) previous.get("newPrice");
        long sequence = previous == null ? 1 : ((Number) previous.get("sequenceNumber")).longValue()+1;
        List<Integer> recent = store.db.queryForList("SELECT progress_assessment FROM growth_events WHERE user_id=? AND NOT rest_or_context AND NOT ambiguous_or_insufficient ORDER BY sequence_number DESC LIMIT 7", Integer.class, user);
        var goals = goals(row);
        int completed = (int) goals.stream().filter(Goal::completed).count();
        boolean rest = Boolean.TRUE.equals(row.get("restOrContext"));
        var score = Scoring.calculate(price, analysis.assessment(), rest, analysis.ambiguous(), completed, goals.size(), recent);
        BigDecimal delta = score.next().subtract(price);
        BigDecimal actualPercent = delta.multiply(BigDecimal.valueOf(100)).divide(price, 4, RoundingMode.HALF_UP);
        store.update("""
            INSERT INTO growth_events(id,user_id,sequence_number,effective_date,progress_assessment,rest_or_context,ambiguous_or_insufficient,
              goals_total,goals_completed,baseline,progress_component,baseline_component,goal_component,applied_percent,old_price,new_price,price_delta,
              summary_points,evidence_explanation,provider) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, checkin,user,sequence,LocalDate.parse(day),analysis.assessment(),rest,analysis.ambiguous(),goals.size(),completed,
            score.baseline(),score.progress(),score.adjustment(),score.goals(),actualPercent,price,score.next(),delta,store.encode(analysis.summary()),analysis.explanation(),analysis.provider());
        store.update("UPDATE checkins SET status='EVALUATED',submitted_at=now(),revision=revision+1 WHERE id=?", checkin);
        return view(find(user, checkin));
    }
    private Map<String, Object> saveReflection(UUID user, Map<String, Object> row, Map<String, Object> body) {
        List<?> completed = list(body,"completedGoalIds",10);
        var goals = goals(row);
        Set<String> valid = new HashSet<>(goals.stream().map(Goal::id).toList());
        if (!valid.containsAll(completed)) throw bad("Completed goals must belong to today's committed plan.");
        var updated = goals.stream().map(g -> new Goal(g.id(),g.position(),g.description(),completed.contains(g.id()))).toList();
        store.update("UPDATE checkins SET goals=?,journal_text=?,rest_or_context=?,context_note=?,tags=?,journal_updated_at=now(),revision=revision+1 WHERE id=?",
            store.encode(updated),text(body,"journalText",5000,false),flag(body,"restOrContext"),text(body,"contextNote",500,false),text(body,"tags",500,false),row.get("id"));
        return find(user,(UUID)row.get("id"));
    }
    private List<Goal> parseGoals(Map<String,Object> body) {
        var result = new ArrayList<Goal>();
        for (Object item : list(body,"goals",10)) {
            if (!(item instanceof Map<?,?> goal) || !(goal.get("description") instanceof String s) || s.isBlank() || s.length()>200) throw bad("Each goal needs a description of 1–200 characters.");
            result.add(new Goal(UUID.randomUUID().toString(),result.size()+1,s.trim(),false));
        }
        return result;
    }
    private List<Goal> goals(Map<String,Object> row) { return store.decode((String)row.get("goals"),new TypeReference<List<Goal>>(){}); }
    private Map<String,Object> todayRow(UUID user, Map<String,Object> account, boolean create) {
        String zone = (String) account.get("timezone");
        LocalDate day = LocalDate.now(ZoneId.of(zone));
        if (create) store.update("INSERT INTO checkins(id,user_id,local_date,timezone) VALUES (?,?,?,?) ON CONFLICT (user_id,local_date) DO NOTHING",UUID.randomUUID(),user,day,zone);
        var row = store.one("SELECT * FROM checkins WHERE user_id=? AND local_date=?",user,day);
        return row == null ? map("id",null,"localDate",day.toString(),"timezone",zone,"status","PLAN_DRAFT","goals","[]","journalText","","restOrContext",false,"contextNote","","tags","") : row;
    }
    private Map<String,Object> find(UUID user, UUID checkin) {
        return store.require("SELECT * FROM checkins WHERE user_id=? AND id=?",user,checkin);
    }
    private void requireCommitted(Map<String,Object> row) {
        if (!row.get("status").equals("PLAN_COMMITTED")) throw conflict("Commit today's goals before editing or submitting a reflection.");
    }
    private Map<String,Object> view(Map<String,Object> row) {
        var result = new LinkedHashMap<>(row);
        result.put("goals",goals(row));
        result.put("persisted",row.get("id")!=null);
        result.put("evaluationStateLabel",switch ((String)row.get("status")) {case "EVALUATED" -> "Evaluated"; case "PLAN_COMMITTED" -> "Plan committed"; default -> "Draft plan";});
        for (String field : List.of("planCommittedAt", "journalUpdatedAt", "submittedAt")) result.putIfAbsent(field, null);
        result.remove("userId");
        result.remove("revision");
        result.remove("consent");
        return result;
    }
}
