package com.healthcare.service;

import com.healthcare.dto.AuthDTOs.*;
import com.healthcare.entity.User;
import com.healthcare.exception.ConflictException;
import com.healthcare.repository.UserRepository;
import com.healthcare.security.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import com.healthcare.exception.BadRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AuthenticationManager authenticationManager;
    private final JdbcTemplate jdbc;
    @Value("${platform.demo-enrollment:false}")
    private boolean demoEnrollment;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String tenantId = request.getTenantId() == null ? "demo-alpha" : request.getTenantId();
        if (!demoEnrollment || !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM tenants WHERE id=? AND public_enrollment)", Boolean.class, tenantId))) {
            throw new BadRequestException("Self-registration is unavailable for this tenant");
        }
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new ConflictException("Email already registered: " + request.getEmail());
        }

        User user = User.builder()
            .tenantId(tenantId)
            .name(request.getName())
            .email(request.getEmail())
            .password(passwordEncoder.encode(request.getPassword()))
            .phone(request.getPhone())
            .role("PATIENT")
            .build();

        user = userRepository.save(user);
        String token = jwtUtil.generateToken(user);

        log.info("Registered user id={} tenant={}", user.getId(), user.getTenantId());

        return AuthResponse.builder()
            .token(token)
            .tokenType("Bearer")
            .userId(user.getId())
            .name(user.getName())
            .email(user.getEmail())
            .role(user.getRole())
            .tenantId(user.getTenantId())
            .build();
    }

    public AuthResponse login(LoginRequest request) {
        authenticationManager.authenticate(
            new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword())
        );

        User user = userRepository.findByEmail(request.getEmail())
            .orElseThrow(() -> new RuntimeException("User not found"));

        String token = jwtUtil.generateToken(user);

        log.info("Authenticated user id={}", user.getId());

        return AuthResponse.builder()
            .token(token)
            .tokenType("Bearer")
            .userId(user.getId())
            .name(user.getName())
            .email(user.getEmail())
            .role(user.getRole())
            .tenantId(user.getTenantId())
            .build();
    }
}
