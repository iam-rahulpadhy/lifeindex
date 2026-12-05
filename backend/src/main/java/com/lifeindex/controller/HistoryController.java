package com.lifeindex.controller;

import com.lifeindex.service.HistoryService;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;
import java.util.*;
import static com.lifeindex.exception.Api.uid;

@RestController
@RequestMapping("/api/stock")
public class HistoryController {
    private final HistoryService service;
    public HistoryController(HistoryService service) { this.service = service; }
    @GetMapping("/events") List<Map<String,Object>> events(Principal p) { return service.events(uid(p)); }
    @GetMapping("/summary") Map<String,Object> summary(Principal p) { return service.summary(uid(p)); }
    @GetMapping("/chart") List<Map<String,Object>> chart(Principal p,@RequestParam(defaultValue="ALL") String range) { return service.chart(uid(p),range); }
}
