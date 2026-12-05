package com.lifeindex;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;

/** Small shared request checks. All SQL uses parameters, never request-built SQL. */
@RestControllerAdvice
class Api {
    static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
    static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Record not found.");
    }
    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
    static String text(Map<String, Object> body, String key, int max, boolean required) {
        Object value = body.get(key);
        if (value == null && !required) return "";
        if (!(value instanceof String s) || s.length() > max || (required && s.isBlank())) throw bad("Invalid " + key + ".");
        return s;
    }
    static boolean flag(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (value == null) return false;
        if (!(value instanceof Boolean b)) throw bad("Invalid " + key + ".");
        return b;
    }
    static List<?> list(Map<String, Object> body, String key, int max) {
        if (!(body.get(key) instanceof List<?> items) || items.size() > max) throw bad("Invalid " + key + ".");
        return items;
    }
    static String zone(String value) {
        try { return ZoneId.of(value.isBlank() ? "UTC" : value).getId(); }
        catch (DateTimeException e) { throw bad("Invalid timezone."); }
    }
    static LocalDate date(String value) {
        try { return LocalDate.parse(value); }
        catch (DateTimeException e) { throw bad("Invalid date."); }
    }
    static UUID id(String value) {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException e) { throw bad("Invalid ID."); }
    }
    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i+1]);
        return out;
    }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", Objects.toString(e.getReason(), "Request failed.")));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> integrity() {
        return ResponseEntity.status(409).body(Map.of("message", "This record conflicts with existing data."));
    }
}
