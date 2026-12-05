package com.lifeindex;

import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.time.*;
import java.util.*;
import static com.lifeindex.Api.*;
import static com.lifeindex.Accounts.uid;

@RestController
@RequestMapping("/api")
class History {
    private final Store store;
    History(Store store) {
        this.store = store;
    }
    @GetMapping("/stock/events") List<Map<String,Object>> events(Principal p) {
        return store.rows("SELECT * FROM growth_events WHERE user_id=? ORDER BY sequence_number DESC",uid(p)).stream().map(this::event).toList();
    }
    @GetMapping("/stock/summary") Map<String,Object> summary(Principal p) {
        UUID user=uid(p);
        var latest=store.one("SELECT * FROM growth_events WHERE user_id=? ORDER BY sequence_number DESC LIMIT 1",user);
        var stats=store.require("SELECT count(*) AS total_entries,max(new_price) AS all_time_high,min(new_price) AS all_time_low FROM growth_events WHERE user_id=?",user);
        var sma=store.one("SELECT avg(new_price) AS seven_day_sma FROM (SELECT new_price FROM growth_events WHERE user_id=? ORDER BY sequence_number DESC LIMIT 7) t",user);
        return map("currentPrice",latest==null?100:latest.get("newPrice"),"dailyChange",latest==null?0:latest.get("priceDelta"),"dailyChangePercent",latest==null?0:latest.get("appliedPercent"),
            "sevenDaySma",sma.get("sevenDaySma"),"allTimeHigh",stats.get("allTimeHigh"),"allTimeLow",stats.get("allTimeLow"),"totalEntries",stats.get("totalEntries"));
    }
    @GetMapping("/stock/chart") List<Map<String,Object>> chart(Principal p,@RequestParam(defaultValue="ALL") String range) {
        UUID user=uid(p);
        LocalDate today=LocalDate.now(ZoneId.of((String)store.user(user).get("timezone")));
        LocalDate from=switch(range){case "1W"->today.minusDays(6);case "1M"->today.minusDays(29);case "ALL"->LocalDate.of(1900,1,1);default->throw bad("Invalid chart range.");};
        return store.rows("""
            SELECT effective_date AS entry_date,new_price AS closing_price,applied_percent AS percentage_change,
              1 AS event_count,sequence_number AS latest_sequence,applied_at AS latest_applied_at
              FROM growth_events WHERE user_id=? AND effective_date>=? ORDER BY effective_date
            """,user,from);
    }
    private Map<String,Object> event(Map<String,Object> row) {
        row.put("sourceId",row.get("id"));
        row.put("eventType","DAILY_EVALUATION");
        row.put("scoringVersion","simple-v1");
        row.put("summaryPoints",store.decode((String)row.get("summaryPoints"),new TypeReference<List<String>>(){}));row.remove("userId");return row;
    }
}
