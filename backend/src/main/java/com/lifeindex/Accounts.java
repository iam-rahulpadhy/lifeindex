package com.lifeindex;

import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import static com.lifeindex.Api.*;

@RestController
@RequestMapping("/api")
class Accounts {
    private final Store store;
    private final Security security;
    private final PasswordEncoder passwords;
    private final JournalAI ai;
    Accounts(Store store, Security security, PasswordEncoder passwords, JournalAI ai) {
        this.store = store;
        this.security = security;
        this.passwords = passwords;
        this.ai = ai;
    }
    static UUID uid(Principal principal) {
        return UUID.fromString(principal.getName());
    }
    @GetMapping("/health") Map<String, String> health() {
        return Map.of("status", "ok");
    }
    @GetMapping("/auth/features") Map<String, Object> features() {
        return map("passwordResetEnabled", false, "demoEnabled", false, "aiMode", ai.mode,
            "externalAiConfigured", ai.configured(), "aiProviderLabel", ai.mode.equals("gemini") ? "Google Gemini" : "Synthetic Demo (Offline)",
            "aiPrivacyNotice", "Gemini mode sends journal text and goals to Google only with your consent. Use fictional entries on free-tier APIs. Synthetic mode never calls an external provider.");
    }
    @PostMapping("/auth/register") Map<String, Object> register(@RequestBody Map<String, Object> body) {
        String username = text(body, "username", 40, true).trim().toLowerCase(Locale.ROOT);
        if (!username.matches("[a-z0-9_]{3,40}")) throw bad("Use 3–40 letters, digits or underscores for username.");
        String email = text(body, "email", 254, true).trim().toLowerCase(Locale.ROOT);
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw bad("Enter a valid email address.");
        String password = text(body, "password", 72, true);
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) throw bad("Password must be at least 8 characters and at most 72 UTF-8 bytes.");
        String name = text(body, "displayName", 80, false).trim();
        String timezone = zone(text(body, "timezone", 80, false));
        UUID user = UUID.randomUUID();
        store.update("INSERT INTO users(id,username,email,password_hash,display_name,timezone) VALUES (?,?,?,?,?,?)", user, username, email, passwords.encode(password), name.isBlank() ? username : name, timezone);
        return response(store.user(user));
    }
    @PostMapping("/auth/login") Map<String, Object> login(@RequestBody Map<String, Object> body) {
        String username = text(body, "username", 40, true).trim().toLowerCase(Locale.ROOT);
        String password = text(body, "password", 72, true);
        var user = store.one("SELECT * FROM users WHERE username=?", username);
        if (user == null || password.getBytes(StandardCharsets.UTF_8).length > 72 || !passwords.matches(password, (String) user.get("passwordHash")))
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password.");
        return response(user);
    }
    @GetMapping("/auth/me") Map<String, Object> me(Principal p) {
        return response(store.user(uid(p)));
    }
    @PutMapping("/auth/profile") Map<String, Object> profile(Principal p, @RequestBody Map<String, Object> body) {
        return store.tx(() -> {
            UUID id = uid(p);
            var user = store.lockUser(id);
            String name = field(body, user, "displayName", 80), bio = field(body, user, "bio", 500);
            String quotation = field(body, user, "quotation", 300), button = field(body, user, "captureButtonName", 40);
            String disciplines = field(body, user, "customDisciplines", 1000), timezone = zone(field(body, user, "timezone", 80));
            boolean consent = body.containsKey("aiAnalysisOptIn") ? flag(body, "aiAnalysisOptIn") : Boolean.TRUE.equals(user.get("aiAnalysisOptIn"));
            store.update("UPDATE users SET display_name=?,bio=?,quotation=?,capture_button_name=?,custom_disciplines=?,timezone=?,ai_analysis_opt_in=? WHERE id=?",
                name, bio, quotation, button, disciplines, timezone, consent, id);
            return response(store.user(id));
        });
    }
    private String field(Map<String, Object> body, Map<String, Object> user, String key, int max) {
        return body.containsKey(key) ? text(body, key, max, false) : (String) user.get(key);
    }
    private Map<String, Object> publicProfile(Map<String, Object> user) {
        var out = new LinkedHashMap<>(user);
        out.remove("passwordHash");
        out.remove("avatar");
        out.put("role", "USER");
        return out;
    }
    private Map<String, Object> response(Map<String, Object> user) {
        var out = publicProfile(user);
        out.remove("email");
        out.put("token", security.token((UUID) user.get("id")));
        return out;
    }
    @GetMapping("/users/me/export") Map<String, Object> export(Principal p) {
        UUID id = uid(p);
        return store.tx(() -> {
            var user = store.lockUser(id);
            var profile = publicProfile(user);
            if (user.get("avatar") instanceof byte[] bytes) profile.put("avatarPngBase64", Base64.getEncoder().encodeToString(bytes));
            var checkins = store.rows("SELECT * FROM checkins WHERE user_id=? ORDER BY local_date", id);
            for (var checkin : checkins) checkin.put("goals", store.decode((String) checkin.get("goals"), new com.fasterxml.jackson.core.type.TypeReference<List<CheckIns.Goal>>() {}));
            var events = store.rows("SELECT * FROM growth_events WHERE user_id=? ORDER BY sequence_number", id);
            for (var event : events) event.put("summaryPoints", store.decode((String) event.get("summaryPoints"), new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {}));
            return map("profile", profile, "checkins", checkins, "growthEvents", events, "milestones", store.rows("SELECT * FROM milestones WHERE user_id=?", id));
        });
    }
    @DeleteMapping("/users/me") @ResponseStatus(HttpStatus.NO_CONTENT) void delete(Principal p) {
        store.update("DELETE FROM users WHERE id=?", uid(p));
    }
    // Retain the visual avatar feature, but only serve re-encoded raster PNGs.
    @PostMapping("/users/me/avatar") Map<String, Object> avatar(Principal p, @RequestParam("file") MultipartFile file) {
        try (var input = ImageIO.createImageInputStream(file.getInputStream())) {
            if (input == null || file.isEmpty() || file.getSize() > 2_000_000) throw bad("Invalid image.");
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw bad("Choose a PNG or JPEG image.");
            var reader = readers.next();
            try {
                if (!Set.of("png", "jpeg", "jpg").contains(reader.getFormatName().toLowerCase(Locale.ROOT))) throw bad("Choose a PNG or JPEG image.");
                reader.setInput(input, true, true);
                if (reader.getWidth(0) > 2048 || reader.getHeight(0) > 2048) throw bad("Maximum image size is 2048 × 2048 pixels.");
                BufferedImage image = reader.read(0), scaled = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
                var graphics = scaled.createGraphics();
                try { graphics.drawImage(image, 0, 0, 128, 128, null); } finally { graphics.dispose(); }
                var bytes = new ByteArrayOutputStream();
                ImageIO.write(scaled, "png", bytes);
                if (store.update("UPDATE users SET avatar=? WHERE id=?", bytes.toByteArray(), uid(p)) == 0) throw missing();
                return Map.of("message", "Avatar updated.");
            } finally { reader.dispose(); }
        } catch (IOException e) { throw bad("Invalid image."); }
    }
    @GetMapping("/users/{username}/avatar") ResponseEntity<byte[]> avatar(@PathVariable String username) {
        var row = store.one("SELECT avatar FROM users WHERE username=?", username);
        if (row == null || row.get("avatar") == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noCache()).body((byte[]) row.get("avatar"));
    }
}
