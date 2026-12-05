package com.lifeindex.service;

import com.lifeindex.repository.MilestoneRepository;
import com.lifeindex.exception.Api;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.lifeindex.exception.Api.*;

@Service
public class MilestoneService {
    private final MilestoneRepository repository;
    public MilestoneService(MilestoneRepository repository) { this.repository = repository; }
    public List<Map<String,Object>> list(UUID user) {
        return repository.list(user).stream().map(this::view).toList();
    }
    public Map<String,Object> create(UUID user, Map<String,Object> body) {
        UUID id = UUID.randomUUID();
        repository.create(user,id,text(body,"title",200,true),date(text(body,"targetDate",10,true)),flag(body,"isCompleted"));
        return view(repository.find(user,id));
    }
    public Map<String,Object> update(UUID user, String id, Map<String,Object> body) {
        UUID key = Api.id(id);
        if (repository.update(user,key,text(body,"title",200,true),date(text(body,"targetDate",10,true)),flag(body,"isCompleted")) == 0) throw missing();
        return view(repository.find(user,key));
    }
    public void delete(UUID user, String id) {
        if (repository.delete(user,Api.id(id)) == 0) throw missing();
    }
    private Map<String,Object> view(Map<String,Object> row) {
        row.remove("userId");
        row.put("status",Boolean.TRUE.equals(row.get("isCompleted")) ? "COMPLETED" : "ACTIVE");
        row.put("locked",false);
        return row;
    }
}
