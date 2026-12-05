package com.lifeindex.service;

import com.lifeindex.repository.*;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import java.time.*;
import java.util.*;
import static com.lifeindex.exception.Api.*;

@Service
public class HistoryService {
    private final Store store;
    private final AccountRepository accounts;
    private final GrowthRepository growth;
    public HistoryService(Store store, AccountRepository accounts, GrowthRepository growth) {
        this.accounts=accounts; this.growth=growth;
        this.store = store;
    }
    public List<Map<String,Object>> events(UUID user) {
        return growth.events(user).stream().map(this::event).toList();
    }
    public Map<String,Object> summary(UUID user) {
        var latest=growth.latest(user);
        var stats=growth.stats(user);
        var sma=growth.movingAverage(user);
        return map("currentPrice",latest==null?100:latest.get("newPrice"),"dailyChange",latest==null?0:latest.get("priceDelta"),"dailyChangePercent",latest==null?0:latest.get("appliedPercent"),
            "sevenDaySma",sma,"allTimeHigh",stats.get("allTimeHigh"),"allTimeLow",stats.get("allTimeLow"),"totalEntries",stats.get("totalEntries"));
    }
    public List<Map<String,Object>> chart(UUID user,String range) {
        LocalDate today=LocalDate.now(ZoneId.of((String)accounts.user(user).get("timezone")));
        LocalDate from=switch(range){case "1W"->today.minusDays(6);case "1M"->today.minusDays(29);case "ALL"->LocalDate.of(1900,1,1);default->throw bad("Invalid chart range.");};
        return growth.chart(user,from);
    }
    private Map<String,Object> event(Map<String,Object> row) {
        row.put("sourceId",row.get("id"));
        row.put("eventType","DAILY_EVALUATION");
        row.put("summaryPoints",store.decode((String)row.get("summaryPoints"),new TypeReference<List<String>>(){}));row.remove("userId");return row;
    }
}
