package com.lifeindex;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.*;
import static com.lifeindex.Api.*;
import static com.lifeindex.Accounts.uid;

@RestController
@RequestMapping("/api/milestones")
class Milestones {
    private final Store store;
    Milestones(Store store) {
        this.store=store;
    }
    @GetMapping List<Map<String,Object>> list(Principal p) {
        return store.rows("SELECT * FROM milestones WHERE user_id=? ORDER BY is_completed,target_date",uid(p)).stream().map(this::view).toList();
    }
    @PostMapping Map<String,Object> create(Principal p,@RequestBody Map<String,Object> body) {
        UUID user=uid(p), id=UUID.randomUUID();
        store.update("INSERT INTO milestones(id,user_id,title,target_date,is_completed) VALUES (?,?,?,?,?)",id,user,text(body,"title",200,true),date(text(body,"targetDate",10,true)),flag(body,"isCompleted"));
        return find(user,id);
    }
    @PutMapping("/{id}") Map<String,Object> update(Principal p,@PathVariable String id,@RequestBody Map<String,Object> body) {
        UUID user=uid(p), key=Api.id(id);
        if(store.update("UPDATE milestones SET title=?,target_date=?,is_completed=? WHERE id=? AND user_id=?",text(body,"title",200,true),date(text(body,"targetDate",10,true)),flag(body,"isCompleted"),key,user)==0) throw missing();
        return find(user,key);
    }
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void delete(Principal p,@PathVariable String id) {
        if(store.update("DELETE FROM milestones WHERE id=? AND user_id=?",Api.id(id),uid(p))==0) throw missing();
    }
    private Map<String,Object> find(UUID user,UUID id) {
        return view(store.require("SELECT * FROM milestones WHERE id=? AND user_id=?",id,user));
    }
    private Map<String,Object> view(Map<String,Object> row) {
        row.remove("userId");
        row.put("status",Boolean.TRUE.equals(row.get("isCompleted"))?"COMPLETED":"ACTIVE");
        row.put("locked",false);
        return row;
    }
}
