package com.lifeindex.repository;

import com.lifeindex.exception.Api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.Timestamp;
import java.util.*;
import java.util.function.Supplier;

@Repository
public class Store {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;

    Store(JdbcTemplate db, ObjectMapper json, TransactionTemplate transactions) {
        this.db = db;
        this.json = json;
        this.transactions = transactions;
    }
    public <T> T tx(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }
    int update(String sql, Object... args) {
        return db.update(sql, args);
    }
    List<Map<String, Object>> rows(String sql, Object... args) {
        return db.queryForList(sql, args).stream().map(row -> {
            Map<String, Object> result = new LinkedHashMap<>();
            row.forEach((key, value) -> result.put(camel(key), value instanceof Timestamp t ? t.toInstant().toString() : value instanceof java.sql.Date d ? d.toLocalDate().toString() : value));
            return result;
        }).toList();
    }
    Map<String, Object> one(String sql, Object... args) {
        return rows(sql, args).stream().findFirst().orElse(null);
    }
    Map<String, Object> require(String sql, Object... args) {
        var row = one(sql, args);
        if (row == null) throw Api.missing();
        return row;
    }
    List<Integer> integers(String sql, Object... args) {
        return db.queryForList(sql, Integer.class, args);
    }
    public String encode(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception e) { throw new IllegalStateException("Cannot encode stored data", e); }
    }
    public <T> T decode(String value, TypeReference<T> type) {
        try { return json.readValue(value, type); } catch (Exception e) { throw new IllegalStateException("Cannot decode stored data", e); }
    }
    private String camel(String key) {
        StringBuilder result = new StringBuilder();
        boolean upper = false;
        for (char c : key.toCharArray()) { if (c == '_') upper = true; else { result.append(upper ? Character.toUpperCase(c) : c); upper = false; } }
        return result.toString();
    }
}
