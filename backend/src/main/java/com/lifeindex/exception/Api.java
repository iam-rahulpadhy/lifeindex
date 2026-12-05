package com.lifeindex.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;

/** Small shared request checks. All SQL uses parameters, never request-built SQL. */
@RestControllerAdvice
public class Api {
    public static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
    public static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Record not found.");
    }
    public static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
    public static String text(Map<String, Object> body, String key, int max, boolean required) {
        Object value = body.get(key);
        if (value == null && !required) return "";
        if (!(value instanceof String s) || s.length() > max || (required && s.isBlank())) throw bad("Invalid " + key + ".");
        return s;
    }
    public static boolean flag(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (value == null) return false;
        if (!(value instanceof Boolean b)) throw bad("Invalid " + key + ".");
        return b;
    }
    public static List<?> list(Map<String, Object> body, String key, int max) {
        if (!(body.get(key) instanceof List<?> items) || items.size() > max) throw bad("Invalid " + key + ".");
        return items;
    }
    public static String zone(String value) {
        try { return ZoneId.of(value.isBlank() ? "UTC" : value).getId(); }
        catch (DateTimeException e) { throw bad("Invalid timezone."); }
    }
    public static LocalDate date(String value) {
        try { return LocalDate.parse(value); }
        catch (DateTimeException e) { throw bad("Invalid date."); }
    }
    public static UUID id(String value) {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException e) { throw bad("Invalid ID."); }
    }
    public static Map<String, Object> map(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i+1]);
        return out;
    }
    public static UUID uid(java.security.Principal principal) {
        return UUID.fromString(principal.getName());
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
