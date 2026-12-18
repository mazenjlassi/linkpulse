package com.linkpulse.auth;

import com.linkpulse.auth.dto.LoginRequest;
import com.linkpulse.auth.dto.RegisterRequest;
import com.linkpulse.auth.dto.TokenResponse;
import com.linkpulse.auth.dto.UserResponse;
import com.linkpulse.common.exception.AccountDisabledException;
import com.linkpulse.common.exception.ConflictException;
import com.linkpulse.common.exception.InvalidCredentialsException;
import com.linkpulse.common.exception.InvalidTokenException;
import com.linkpulse.config.AppProperties;
import com.linkpulse.user.Role;
import com.linkpulse.user.User;
import com.linkpulse.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        AppProperties properties = new AppProperties();
        lenient().when(jwtService.generateAccessToken(any(User.class))).thenReturn("access-token");
        lenient().when(jwtService.getAccessTtl()).thenReturn(java.time.Duration.ofMinutes(15));
        authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder, jwtService, properties);
    }

    @Test
    void registerNormalizesEmailHashesPasswordAndPersistsUser() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("encoded");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            ReflectionTestUtils.setField(user, "id", 7L);
            return user;
        });

        UserResponse response = authService.register(new RegisterRequest("  Alice@Example.COM ", "password123"));

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.email()).isEqualTo("alice@example.com");
        assertThat(response.role()).isEqualTo(Role.USER);
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getPasswordHash()).isEqualTo("encoded");
    }

    @Test
    void registerDuplicateEmailThrowsConflict() {
        when(userRepository.existsByEmail("taken@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(new RegisterRequest("taken@example.com", "password123")))
                .isInstanceOf(ConflictException.class);

        verify(userRepository, never()).save(any());
    }

    @Test
    void loginRejectsUnknownUserAndWrongPasswordWithTheSameError() {
        when(userRepository.findByEmail("ghost@example.com")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> authService.login(new LoginRequest("ghost@example.com", "password123")))
                .isInstanceOf(InvalidCredentialsException.class);

        User alice = user(1L, "alice@example.com");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(alice));
        when(passwordEncoder.matches("wrong-pass", "hash")).thenReturn(false);
        assertThatThrownBy(() -> authService.login(new LoginRequest("alice@example.com", "wrong-pass")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void loginRejectsDisabledAccountAfterCorrectPassword() {
        User alice = user(1L, "alice@example.com");
        alice.setEnabled(false);
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(alice));
        when(passwordEncoder.matches("password123", "hash")).thenReturn(true);

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice@example.com", "password123")))
                .isInstanceOf(AccountDisabledException.class);
    }

    @Test
    void loginStoresOnlyTheHashOfTheIssuedRefreshToken() {
        User alice = user(1L, "alice@example.com");
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(alice));
        when(passwordEncoder.matches("password123", "hash")).thenReturn(true);
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TokenResponse response = authService.login(new LoginRequest("alice@example.com", "password123"));

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(900);
        assertThat(response.refreshToken()).isNotBlank();

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(captor.capture());
        RefreshToken stored = captor.getValue();
        assertThat(stored.getTokenHash()).isEqualTo(AuthService.sha256Hex(response.refreshToken()));
        assertThat(stored.getTokenHash()).isNotEqualTo(response.refreshToken());
        assertThat(stored.getTokenHash()).hasSize(64);
        assertThat(stored.getExpiresAt()).isAfter(Instant.now());
    }

    @Test
    void refreshRotatesTokenAndRevokesTheOldOne() {
        User alice = user(1L, "alice@example.com");
        RefreshToken stored = new RefreshToken(1L, AuthService.sha256Hex("old-refresh"), Instant.now().plusSeconds(3600));
        when(refreshTokenRepository.findByTokenHashForUpdate(stored.getTokenHash())).thenReturn(Optional.of(stored));
        when(userRepository.findById(1L)).thenReturn(Optional.of(alice));
        when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TokenResponse response = authService.refresh("old-refresh");

        assertThat(stored.isRevoked()).isTrue();
        assertThat(response.refreshToken()).isNotEqualTo("old-refresh");
        verify(refreshTokenRepository).save(any(RefreshToken.class));
    }

    @Test
    void reusingARevokedRefreshTokenRevokesEveryActiveSession() {
        RefreshToken stored = new RefreshToken(1L, AuthService.sha256Hex("stolen"), Instant.now().plusSeconds(3600));
        stored.setRevoked(true);
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> authService.refresh("stolen"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("revoked");

        verify(refreshTokenRepository).revokeAllActiveByUserId(1L);
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void unknownOrExpiredRefreshTokenIsRejected() {
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> authService.refresh("nope")).isInstanceOf(InvalidTokenException.class);

        RefreshToken expired = new RefreshToken(1L, AuthService.sha256Hex("expired"), Instant.now().minusSeconds(10));
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(expired));
        assertThatThrownBy(() -> authService.refresh("expired"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void refreshRejectsDisabledUser() {
        User alice = user(1L, "alice@example.com");
        alice.setEnabled(false);
        RefreshToken stored = new RefreshToken(1L, AuthService.sha256Hex("valid"), Instant.now().plusSeconds(3600));
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(stored));
        when(userRepository.findById(1L)).thenReturn(Optional.of(alice));

        assertThatThrownBy(() -> authService.refresh("valid")).isInstanceOf(AccountDisabledException.class);
    }

    @Test
    void logoutRevokesPresentedTokenAndIgnoresUnknownOnes() {
        RefreshToken stored = new RefreshToken(1L, AuthService.sha256Hex("live"), Instant.now().plusSeconds(3600));
        when(refreshTokenRepository.findByTokenHashForUpdate(AuthService.sha256Hex("live"))).thenReturn(Optional.of(stored));

        authService.logout("live");
        authService.logout("unknown");
        authService.logout("   ");

        assertThat(stored.isRevoked()).isTrue();
        verify(refreshTokenRepository, never()).revokeAllActiveByUserId(any());
    }

    private static User user(Long id, String email) {
        User user = new User(email, "hash", Role.USER);
        ReflectionTestUtils.setField(user, "id", id);
        ReflectionTestUtils.setField(user, "createdAt", Instant.now());
        return user;
    }
}
