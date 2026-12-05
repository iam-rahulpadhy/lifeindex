package com.lifeindex.controller;

import com.lifeindex.service.AccountService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.security.Principal;
import java.util.*;
import static com.lifeindex.exception.Api.uid;

@RestController
@RequestMapping("/api")
public class AccountController {
    private final AccountService service;
    public AccountController(AccountService service) { this.service = service; }
    @GetMapping("/health") Map<String,String> health() { return Map.of("status","ok"); }
    @GetMapping("/auth/features") Map<String,Object> features() { return service.features(); }
    @PostMapping("/auth/register") Map<String,Object> register(@RequestBody Map<String,Object> body) { return service.register(body); }
    @PostMapping("/auth/login") Map<String,Object> login(@RequestBody Map<String,Object> body) { return service.login(body); }
    @GetMapping("/auth/me") Map<String,Object> me(Principal p) { return service.me(uid(p)); }
    @PutMapping("/auth/profile") Map<String,Object> profile(Principal p,@RequestBody Map<String,Object> body) { return service.profile(uid(p),body); }
    @GetMapping("/users/me/export") Map<String,Object> export(Principal p) { return service.export(uid(p)); }
    @DeleteMapping("/users/me") @ResponseStatus(HttpStatus.NO_CONTENT) void delete(Principal p) { service.delete(uid(p)); }
    @PostMapping("/users/me/avatar") Map<String,Object> avatar(Principal p,@RequestParam("file") MultipartFile file) { return service.avatar(uid(p),file); }
    @GetMapping("/users/{username}/avatar") ResponseEntity<byte[]> avatar(@PathVariable String username) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noCache()).body(service.avatar(username));
    }
}
