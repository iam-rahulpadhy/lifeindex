package com.lifeindex.repository;

import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.*;

@Repository
public class MilestoneRepository {
    private final Store store;
    public MilestoneRepository(Store store) { this.store = store; }
    public List<Map<String,Object>> list(UUID user) {
        return store.rows("SELECT * FROM milestones WHERE user_id=? ORDER BY is_completed,target_date",user);
    }
    public Map<String,Object> find(UUID user,UUID id) {
        return store.require("SELECT * FROM milestones WHERE id=? AND user_id=?",id,user);
    }
    public void create(UUID user, UUID id, String title, LocalDate date, boolean done) {
        store.update("INSERT INTO milestones(id,user_id,title,target_date,is_completed) VALUES (?,?,?,?,?)",id,user,title,date,done);
    }
    public int update(UUID user, UUID id, String title, LocalDate date, boolean done) {
        return store.update("UPDATE milestones SET title=?,target_date=?,is_completed=? WHERE id=? AND user_id=?",title,date,done,id,user);
    }
    public int delete(UUID user,UUID id) { return store.update("DELETE FROM milestones WHERE id=? AND user_id=?",id,user); }
}
