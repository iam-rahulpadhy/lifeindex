package com.lifeindex.controller;

import com.lifeindex.service.CheckInService;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.*;
import static com.lifeindex.exception.Api.uid;

@RestController
@RequestMapping("/api/checkins")
public class CheckInController {
    private final CheckInService service;
    public CheckInController(CheckInService service) { this.service = service; }
    @GetMapping("/today") Map<String,Object> today(Principal p) { return service.today(uid(p)); }
    @GetMapping List<Map<String,Object>> history(Principal p) { return service.history(uid(p)); }
    @GetMapping("/{id}") Map<String,Object> get(Principal p,@PathVariable String id) { return service.get(uid(p),id); }
    @PutMapping("/today/plan") Map<String,Object> draft(Principal p,@RequestBody Map<String,Object> body) { return service.draft(uid(p),body); }
    @PostMapping("/today/plan/commit") Map<String,Object> commit(Principal p,@RequestBody(required=false) Map<String,Object> body) { return service.commit(uid(p),body); }
    @PutMapping("/today/evening") Map<String,Object> evening(Principal p,@RequestBody Map<String,Object> body) { return service.evening(uid(p),body); }
    @PostMapping("/today/preview") Map<String,Object> preview(Principal p,@RequestBody Map<String,Object> body) { return service.preview(uid(p),body); }
    @PostMapping("/today/submit") Map<String,Object> submit(Principal p,@RequestBody(required=false) Map<String,Object> body) { return service.submit(uid(p),body); }
}
