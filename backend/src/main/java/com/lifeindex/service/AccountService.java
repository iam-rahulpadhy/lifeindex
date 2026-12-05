package com.lifeindex.service;

import com.lifeindex.repository.*;
import com.lifeindex.security.Security;
import com.lifeindex.model.Goal;
import org.springframework.stereotype.Service;

import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.multipart.MultipartFile;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.lifeindex.exception.Api.*;

@Service
public class AccountService {
    private final Store store;
    private final Security security;
    private final PasswordEncoder passwords;
    private final JournalAI ai;
    private final AccountRepository accounts;
    private final CheckInRepository checkins;
    private final GrowthRepository growth;
    private final MilestoneRepository milestones;
    public AccountService(Store store, Security security, PasswordEncoder passwords, JournalAI ai, AccountRepository accounts, CheckInRepository checkins, GrowthRepository growth, MilestoneRepository milestones) {
        this.accounts = accounts; this.checkins = checkins; this.growth = growth; this.milestones = milestones;
        this.store = store;
        this.security = security;
        this.passwords = passwords;
        this.ai = ai;
    }
    public Map<String, Object> features() {
        return map("passwordResetEnabled", false, "demoEnabled", false, "aiMode", ai.mode(),
            "externalAiConfigured", ai.configured(), "aiProviderLabel", ai.mode().equals("gemini") ? "Google Gemini" : "Synthetic Demo (Offline)",
            "aiPrivacyNotice", "Gemini mode sends journal text and goals to Google only with your consent. Use fictional entries on free-tier APIs. Synthetic mode never calls an external provider.");
    }
    public Map<String, Object> register(Map<String, Object> body) {
        String username = text(body, "username", 40, true).trim().toLowerCase(Locale.ROOT);
        if (!username.matches("[a-z0-9_]{3,40}")) throw bad("Use 3–40 letters, digits or underscores for username.");
        String email = text(body, "email", 254, true).trim().toLowerCase(Locale.ROOT);
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw bad("Enter a valid email address.");
        String password = text(body, "password", 72, true);
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) throw bad("Password must be at least 8 characters and at most 72 UTF-8 bytes.");
        String name = text(body, "displayName", 80, false).trim();
        String timezone = zone(text(body, "timezone", 80, false));
        UUID user = UUID.randomUUID();
        accounts.create(user, username, email, passwords.encode(password), name.isBlank() ? username : name, timezone);
        return response(accounts.user(user));
    }
    public Map<String, Object> login(Map<String, Object> body) {
        String username = text(body, "username", 40, true).trim().toLowerCase(Locale.ROOT);
        String password = text(body, "password", 72, true);
        var user = accounts.byUsername(username);
        if (user == null || password.getBytes(StandardCharsets.UTF_8).length > 72 || !passwords.matches(password, (String) user.get("passwordHash")))
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password.");
        return response(user);
    }
    public Map<String, Object> me(UUID id) {
        return response(accounts.user(id));
    }
    public Map<String, Object> profile(UUID id, Map<String, Object> body) {
        return store.tx(() -> {
            var user = accounts.lockUser(id);
            String name = field(body, user, "displayName", 80), bio = field(body, user, "bio", 500);
            String quotation = field(body, user, "quotation", 300), button = field(body, user, "captureButtonName", 40);
            String disciplines = field(body, user, "customDisciplines", 1000), timezone = zone(field(body, user, "timezone", 80));
            boolean consent = body.containsKey("aiAnalysisOptIn") ? flag(body, "aiAnalysisOptIn") : Boolean.TRUE.equals(user.get("aiAnalysisOptIn"));
            accounts.updateProfile(id, name, bio, quotation, button, disciplines, timezone, consent);
            return response(accounts.user(id));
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
    public Map<String, Object> export(UUID id) {
        return store.tx(() -> {
            var user = accounts.lockUser(id);
            var profile = publicProfile(user);
            if (user.get("avatar") instanceof byte[] bytes) profile.put("avatarPngBase64", Base64.getEncoder().encodeToString(bytes));
            var entries = new ArrayList<>(checkins.history(id));
            Collections.reverse(entries);
            for (var checkin : entries) checkin.put("goals", store.decode((String) checkin.get("goals"), new com.fasterxml.jackson.core.type.TypeReference<List<Goal>>() {}));
            var events = new ArrayList<>(growth.events(id));
            Collections.reverse(events);
            for (var event : events) event.put("summaryPoints", store.decode((String) event.get("summaryPoints"), new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {}));
            return map("profile", profile, "checkins", entries, "growthEvents", events, "milestones", milestones.list(id));
        });
    }
    public void delete(UUID id) {
        accounts.delete(id);
    }
    // Retain the visual avatar feature, but only serve re-encoded raster PNGs.
    public Map<String, Object> avatar(UUID id, MultipartFile file) {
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
                if (accounts.saveAvatar(id, bytes.toByteArray()) == 0) throw missing();
                return Map.of("message", "Avatar updated.");
            } finally { reader.dispose(); }
        } catch (IOException e) { throw bad("Invalid image."); }
    }
    public byte[] avatar(String username) {
        var row = accounts.avatar(username);
        if (row == null || row.get("avatar") == null) throw missing();
        return (byte[]) row.get("avatar");
    }
}
