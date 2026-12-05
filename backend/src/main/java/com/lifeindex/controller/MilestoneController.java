package com.lifeindex.controller;

import com.lifeindex.service.MilestoneService;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.*;
import static com.lifeindex.exception.Api.*;

@RestController
@RequestMapping("/api/milestones")
public class MilestoneController {
    private final MilestoneService service;
    public MilestoneController(MilestoneService service) { this.service = service; }
    @GetMapping List<Map<String,Object>> list(Principal p) { return service.list(uid(p)); }
    @PostMapping Map<String,Object> create(Principal p,@RequestBody Map<String,Object> body) { return service.create(uid(p),body); }
    @PutMapping("/{id}") Map<String,Object> update(Principal p,@PathVariable String id,@RequestBody Map<String,Object> body) { return service.update(uid(p),id,body); }
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void delete(Principal p,@PathVariable String id) { service.delete(uid(p),id); }
}
