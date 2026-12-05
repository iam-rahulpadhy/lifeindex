package com.lifeindex.service;

import com.lifeindex.repository.*;
import com.lifeindex.engine.Scoring;
import com.lifeindex.model.Goal;
import com.lifeindex.model.JournalAnalysis;
import com.lifeindex.exception.Api;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import static com.lifeindex.exception.Api.*;

@Service
public class CheckInService {
    private final Store store;
    private final JournalAI ai;
    private final AccountRepository accounts;
    private final CheckInRepository checkins;
    private final GrowthRepository growth;
    public CheckInService(Store store, JournalAI ai, AccountRepository accounts, CheckInRepository checkins, GrowthRepository growth) {
        this.accounts = accounts;
        this.checkins = checkins;
        this.growth = growth;
        this.store = store;
        this.ai = ai;
    }
    public Map<String, Object> today(UUID user) {
        return view(todayRow(user, accounts.user(user), false));
    }
    public List<Map<String, Object>> history(UUID user) {
        return checkins.history(user).stream().map(this::view).toList();
    }
    public Map<String, Object> get(UUID user, String id) {
        return view(find(user, Api.id(id)));
    }
    public Map<String, Object> draft(UUID user, Map<String, Object> body) {
        return plan(user, body, false);
    }
    public Map<String, Object> commit(UUID user, Map<String, Object> body) {
        return plan(user, body, true);
    }
    public Map<String, Object> evening(UUID user, Map<String, Object> body) {
        return store.tx(() -> {
            var row = todayRow(user, accounts.lockUser(user), false);
            requireCommitted(row);
            return view(saveReflection(user, row, body));
        });
    }
    private Map<String, Object> plan(UUID user, Map<String, Object> body, boolean commit) {
        return store.tx(() -> {
            var row = todayRow(user, accounts.lockUser(user), true);
            if (!row.get("status").equals("PLAN_DRAFT")) throw conflict("Today's goals are already committed.");
            List<Goal> goals = body == null ? goals(row) : parseGoals(body);
            checkins.savePlan((UUID) row.get("id"), store.encode(goals), commit);
            return view(find(user, (UUID) row.get("id")));
        });
    }
    // Save the draft before calling the provider. No database lock is held across HTTP.
    public Map<String, Object> preview(UUID user, Map<String, Object> body) {
        var prepared = store.tx(() -> {
            var account = accounts.lockUser(user);
            var row = todayRow(user, account, false);
            if (row.get("status").equals("EVALUATED")) return row;
            requireCommitted(row);
            row = saveReflection(user, row, body);
            if (((String) row.get("journalText")).isBlank()) throw bad("Write an evening reflection before evaluating.");
            row.put("consent", account.get("aiAnalysisOptIn"));
            return row;
        });
        if (prepared.get("status").equals("EVALUATED")) return view(prepared);
        var analysis = ai.evaluate((String) prepared.get("journalText"), (String) prepared.get("contextNote"), goals(prepared),
            Boolean.TRUE.equals(prepared.get("restOrContext")), Boolean.TRUE.equals(prepared.get("consent")));
        return store.tx(() -> {
            var account = accounts.lockUser(user);
            UUID checkin = (UUID) prepared.get("id");
            var row = find(user, checkin);
            if (row.get("status").equals("EVALUATED")) return view(row);
            requireCommitted(row);
            if (!row.get("revision").equals(prepared.get("revision"))) throw conflict("Your draft changed during evaluation. Evaluate again.");
            requireConsent(account, analysis);
            checkins.savePreview(checkin, store.encode(analysis));
            return view(find(user, checkin));
        });
    }
    // Confirm the exact stored preview; never trust an AI assessment supplied by the browser.
    public Map<String, Object> submit(UUID user, Map<String, Object> body) {
        if (body == null) throw bad("Evaluate and review your reflection first.");
        return store.tx(() -> {
            var account = accounts.lockUser(user);
            var row = todayRow(user, account, false);
            UUID checkin = Api.id(text(body,"checkInId",36,true));
            if (!checkin.equals(row.get("id"))) throw conflict("This preview is not for today's check-in.");
            if (row.get("status").equals("EVALUATED")) return view(row);
            requireCommitted(row);
            if (row.get("evaluationPreview") == null || !Objects.toString(row.get("revision")).equals(body.get("previewRevision")))
                throw conflict("Your preview changed. Reload or evaluate again.");
            var analysis = store.decode((String) row.get("evaluationPreview"), new TypeReference<JournalAnalysis>(){});
            requireConsent(account, analysis);
            return finish(user, row, analysis, reportGoals(row, body, true));
        });
    }
    private void requireConsent(Map<String,Object> account, JournalAnalysis analysis) {
        if (analysis.provider().startsWith("gemini:") && !Boolean.TRUE.equals(account.get("aiAnalysisOptIn")))
            throw conflict("External AI consent was withdrawn. No index change applied.");
    }
    private Map<String, Object> finish(UUID user, Map<String, Object> row, JournalAnalysis analysis, List<Goal> goals) {
        UUID checkin = (UUID) row.get("id");
        var previous = growth.latest(user);
        String day = (String) row.get("localDate");
        if (previous != null && day.compareTo((String) previous.get("effectiveDate")) <= 0) throw conflict("Cannot evaluate a date before the latest index entry. Check your timezone.");
        BigDecimal price = previous == null ? new BigDecimal("100.00") : (BigDecimal) previous.get("newPrice");
        long sequence = previous == null ? 1 : ((Number) previous.get("sequenceNumber")).longValue()+1;
        List<Integer> recent = growth.recent(user);
        int completed = (int) goals.stream().filter(Goal::completed).count();
        boolean rest = Boolean.TRUE.equals(row.get("restOrContext"));
        var score = Scoring.calculate(price, analysis.assessment(), rest, analysis.ambiguous(), goals.stream().map(Goal::progressPercent).toList(), recent);
        BigDecimal delta = score.next().subtract(price);
        BigDecimal actualPercent = delta.multiply(BigDecimal.valueOf(100)).divide(price, 4, RoundingMode.HALF_UP);
        growth.append(checkin, user, sequence, LocalDate.parse(day), rest, goals.size(), completed, price, delta, actualPercent, score, analysis);
        checkins.markEvaluated(checkin, store.encode(goals));
        return view(find(user, checkin));
    }
    private Map<String, Object> saveReflection(UUID user, Map<String, Object> row, Map<String, Object> body) {
        var updated = reportGoals(row, body, false);
        checkins.saveReflection((UUID) row.get("id"), store.encode(updated),text(body,"journalText",5000,false),flag(body,"restOrContext"),text(body,"contextNote",500,false),text(body,"tags",500,false));
        return find(user,(UUID)row.get("id"));
    }
    private List<Goal> reportGoals(Map<String,Object> row, Map<String,Object> body, boolean confirm) {
        var goals = goals(row);
        Set<String> valid = new HashSet<>(goals.stream().map(Goal::id).toList());
        if (!(body.get("goalProgress") instanceof Map<?,?> progress) || !valid.equals(progress.keySet()))
            throw bad("Report progress for each of today's committed goals.");
        return goals.stream().map(g -> {
            Object value = progress.get(g.id());
            if (value == null && !confirm) return g.withProgress(null);
            if (!(value instanceof Integer percent) || percent < 0 || percent > 100)
                throw bad("Confirm a whole percentage from 0 to 100 for every goal.");
            return g.withProgress(percent);
        }).toList();
    }
    private List<Goal> parseGoals(Map<String,Object> body) {
        var result = new ArrayList<Goal>();
        for (Object item : list(body,"goals",10)) {
            if (!(item instanceof Map<?,?> goal) || !(goal.get("description") instanceof String s) || s.isBlank() || s.length()>200) throw bad("Each goal needs a description of 1–200 characters.");
            result.add(new Goal(UUID.randomUUID().toString(),result.size()+1,s.trim(),false,0,false));
        }
        return result;
    }
    private List<Goal> goals(Map<String,Object> row) {
        List<Goal> values = store.decode((String)row.get("goals"),new TypeReference<List<Goal>>(){});
        return "EVALUATED".equals(row.get("status")) ? values.stream().map(g -> g.withProgress(g.progressPercent())).toList() : values;
    }
    private Map<String,Object> todayRow(UUID user, Map<String,Object> account, boolean create) {
        String zone = (String) account.get("timezone");
        LocalDate day = LocalDate.now(ZoneId.of(zone));
        if (create) checkins.create(user,day,zone);
        var row = checkins.today(user,day);
        return row == null ? map("id",null,"localDate",day.toString(),"timezone",zone,"status","PLAN_DRAFT","goals","[]","journalText","","restOrContext",false,"contextNote","","tags","") : row;
    }
    private Map<String,Object> find(UUID user, UUID checkin) {
        return checkins.find(user,checkin);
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
        result.remove("evaluationPreview");
        if (row.get("evaluationPreview") instanceof String raw && "PLAN_COMMITTED".equals(row.get("status"))) {
            var analysis = store.decode(raw, new TypeReference<JournalAnalysis>(){});
            var goals = goals(row);
            var suggested = new LinkedHashMap<String,Integer>();
            for (int i = 0; i < goals.size(); i++) {
                Goal goal = goals.get(i);
                int estimate = goal.progressReported() ? goal.progressPercent() : analysis.goalProgress().get(i);
                suggested.put(goal.id(), estimate < 0 ? null : estimate);
            }
            result.put("evaluationPreview", map("revision", Objects.toString(row.get("revision")),
                "assessment", analysis.assessment(), "summary", analysis.summary(), "explanation", analysis.explanation(),
                "provider", analysis.provider(), "goalProgress", suggested));
            result.put("evaluationStateLabel", "Ready to review");
        }
        result.remove("consent");
        return result;
    }
}
