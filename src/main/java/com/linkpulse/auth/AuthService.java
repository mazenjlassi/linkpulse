package com.linkpulse.auth;

import com.linkpulse.auth.dto.LoginRequest;
import com.linkpulse.auth.dto.RegisterRequest;
import com.linkpulse.auth.dto.TokenResponse;
import com.linkpulse.auth.dto.UserResponse;
import com.linkpulse.common.exception.AccountDisabledException;
import com.linkpulse.common.exception.ConflictException;
import com.linkpulse.common.exception.InvalidCredentialsException;
import com.linkpulse.common.exception.InvalidTokenException;
import com.linkpulse.common.exception.ResourceNotFoundException;
import com.linkpulse.config.AppProperties;
import com.linkpulse.user.Role;
import com.linkpulse.user.User;
import com.linkpulse.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final int REFRESH_TOKEN_BYTES = 32;

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AppProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(UserRepository userRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       AppProperties properties) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.properties = properties;
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("Email is already registered");
        }
        User user = userRepository.save(new User(email, passwordEncoder.encode(request.password()), Role.USER));
        log.info("Registered user id={}", user.getId());
        return UserResponse.from(user);
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        String email = normalizeEmail(request.email());
        User user = userRepository.findByEmail(email).orElse(null);
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        if (!user.isEnabled()) {
            throw new AccountDisabledException();
        }
        return issueTokens(user);
    }

    /**
     * Refresh-token rotation with reuse detection: every refresh token is single-use. Presenting an already
     * rotated/revoked token is treated as theft and revokes every active session of that user.
     */
    @Transactional
    public TokenResponse refresh(String rawRefreshToken) {
        String hash = sha256Hex(rawRefreshToken);
        RefreshToken stored = refreshTokenRepository.findByTokenHashForUpdate(hash)
                .orElseThrow(() -> new InvalidTokenException("Invalid refresh token"));

        if (stored.isRevoked()) {
            int revoked = refreshTokenRepository.revokeAllActiveByUserId(stored.getUserId());
            log.warn("Refresh token reuse detected for user id={}; revoked {} active token(s)", stored.getUserId(), revoked);
            throw new InvalidTokenException("Refresh token has been revoked");
        }
        if (!stored.getExpiresAt().isAfter(Instant.now())) {
            throw new InvalidTokenException("Refresh token has expired");
        }

        User user = userRepository.findById(stored.getUserId())
                .orElseThrow(() -> new InvalidTokenException("Invalid refresh token"));
        if (!user.isEnabled()) {
            throw new AccountDisabledException();
        }

        stored.setRevoked(true);
        return issueTokens(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokenRepository.findByTokenHashForUpdate(sha256Hex(rawRefreshToken))
                .ifPresent(token -> token.setRevoked(true));
    }

    @Transactional(readOnly = true)
    public UserResponse getProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return UserResponse.from(user);
    }

    private TokenResponse issueTokens(User user) {
        String accessToken = jwtService.generateAccessToken(user);
        String rawRefreshToken = generateRefreshToken();
        Duration refreshTtl = properties.getSecurity().getJwt().getRefreshTtl();
        refreshTokenRepository.save(new RefreshToken(user.getId(), sha256Hex(rawRefreshToken), Instant.now().plus(refreshTtl)));
        return new TokenResponse(
                accessToken,
                rawRefreshToken,
                "Bearer",
                jwtService.getAccessTtl().toSeconds()
        );
    }

    private String generateRefreshToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
