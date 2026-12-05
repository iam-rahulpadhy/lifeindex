package com.lifeindex.repository;

import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class AccountRepository {
    private final Store store;
    public AccountRepository(Store store) { this.store = store; }

    public Map<String, Object> user(UUID id) { return store.require("SELECT * FROM users WHERE id=?", id); }
    public Map<String, Object> lockUser(UUID id) { return store.require("SELECT * FROM users WHERE id=? FOR UPDATE", id); }
    public Map<String, Object> byUsername(String username) { return store.one("SELECT * FROM users WHERE username=?", username); }
    public boolean exists(UUID id) { return store.one("SELECT id FROM users WHERE id=?", id) != null; }
    public void create(UUID id, String username, String email, String hash, String name, String timezone) {
        store.update("INSERT INTO users(id,username,email,password_hash,display_name,timezone) VALUES (?,?,?,?,?,?)", id, username, email, hash, name, timezone);
    }
    public void updateProfile(UUID id, String name, String bio, String quotation, String button, String disciplines, String timezone, boolean consent) {
        store.update("UPDATE users SET display_name=?,bio=?,quotation=?,capture_button_name=?,custom_disciplines=?,timezone=?,ai_analysis_opt_in=? WHERE id=?",
            name, bio, quotation, button, disciplines, timezone, consent, id);
    }
    public void delete(UUID id) { store.update("DELETE FROM users WHERE id=?", id); }
    public int saveAvatar(UUID id, byte[] png) { return store.update("UPDATE users SET avatar=? WHERE id=?", png, id); }
    public Map<String, Object> avatar(String username) { return store.one("SELECT avatar FROM users WHERE username=?", username); }
}
