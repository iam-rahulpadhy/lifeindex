package com.mub.myunfinishedbusiness.controller;

import com.mub.myunfinishedbusiness.dto.AuthFeaturesResponse;
import com.mub.myunfinishedbusiness.dto.AuthRequest;
import com.mub.myunfinishedbusiness.dto.AuthResponse;
import com.mub.myunfinishedbusiness.dto.ForgotPasswordRequest;
import com.mub.myunfinishedbusiness.dto.ResetPasswordRequest;
import com.mub.myunfinishedbusiness.dto.UpdateProfileRequest;
import com.mub.myunfinishedbusiness.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @GetMapping("/features")
    public ResponseEntity<AuthFeaturesResponse> getAuthFeatures() {
        return ResponseEntity.ok(authService.getAuthFeatures());
    }

    @GetMapping("/me")
    public ResponseEntity<AuthResponse> getCurrentUser(Authentication authentication) {
        UserDetails userDetails = (UserDetails) authentication.getPrincipal();
        return ResponseEntity.ok(authService.getCurrentProfile(userDetails.getUsername()));
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody AuthRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(authService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody AuthRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @PostMapping("/demo")
    public ResponseEntity<AuthResponse> createDemoSandbox(
        @RequestBody(required = false) Map<String, String> payload,
        HttpServletRequest httpRequest
    ) {
        String timezone = payload != null ? payload.get("timezone") : null;
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(authService.createDemoSandbox(timezone, httpRequest.getRemoteAddr()));
    }

    @PostMapping("/demo/reset")
    public ResponseEntity<AuthResponse> resetDemoSandbox(Authentication authentication) {
        UserDetails userDetails = (UserDetails) authentication.getPrincipal();
        return ResponseEntity.ok(authService.resetDemoSandbox(userDetails.getUsername()));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, String>> forgotPassword(
        @Valid @RequestBody ForgotPasswordRequest request,
        HttpServletRequest httpRequest
    ) {
        authService.requestPasswordReset(request, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(Map.of(
            "message", "If that email is registered, password reset instructions have been sent."
        ));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, String>> resetPassword(
        @Valid @RequestBody ResetPasswordRequest request,
        HttpServletRequest httpRequest
    ) {
        authService.resetPassword(request, httpRequest.getRemoteAddr());
        return ResponseEntity.ok(Map.of(
            "message", "Password reset successful."
        ));
    }

    @PutMapping("/profile")
    public ResponseEntity<AuthResponse> updateProfile(
        Authentication authentication,
        @Valid @RequestBody UpdateProfileRequest request
    ) {
        UserDetails userDetails = (UserDetails) authentication.getPrincipal();
        return ResponseEntity.ok(authService.updateProfile(userDetails.getUsername(), request));
    }
}
