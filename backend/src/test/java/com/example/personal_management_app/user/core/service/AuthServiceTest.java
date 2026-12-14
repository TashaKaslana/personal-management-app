package com.example.personal_management_app.user.core.service;

import com.example.personal_management_app.core.services.JwtService;
import com.example.personal_management_app.user.core.dtos.AuthResponse;
import com.example.personal_management_app.user.core.dtos.FirebaseLoginRequest;
import com.example.personal_management_app.user.core.dtos.FirebaseUserInfo;
import com.example.personal_management_app.user.core.dtos.LoginRequest;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.exception.InvalidCredentialsException;
import com.example.personal_management_app.user.core.exception.InvalidFirebaseTokenException;
import com.example.personal_management_app.user.core.infrastructure.mapstruct.UserMapper;
import com.example.personal_management_app.user.core.infrastructure.persistence.entities.User;
import com.example.personal_management_app.user.core.infrastructure.persistence.repositories.UserRepository;
import com.example.personal_management_app.user.role.enums.UserRoleEnum;
import com.example.personal_management_app.user.role.infrastructure.persistence.entities.Role;
import com.example.personal_management_app.user.role.service.RoleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private UserService userService;
    @Mock
    private RoleService roleService;
    @Mock
    private UserMapper userMapper;
    @Mock
    private JwtService jwtService;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private FirebaseTokenVerifier firebaseTokenVerifier;

    @InjectMocks
    private AuthService authService;

    @Test
    void loginWithFirebase_shouldProvisionNewUser_whenNoMatchingUserExists() {
        FirebaseLoginRequest request = new FirebaseLoginRequest();
        request.setIdToken("valid-firebase-token");

        FirebaseUserInfo info = new FirebaseUserInfo(
                "firebase-uid-1",
                "Alice@Example.com",
                true,
                "Alice Nguyen",
                "https://lh3.googleusercontent.com/alice"
        );
        Role userRole = new Role();
        userRole.setName(UserRoleEnum.USER);

        when(firebaseTokenVerifier.verify("valid-firebase-token")).thenReturn(info);
        when(userRepository.findByFirebaseUidIncludingDeleted("firebase-uid-1")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIncludingDeleted("alice@example.com")).thenReturn(Optional.empty());
        when(roleService.findEntityByName(UserRoleEnum.USER)).thenReturn(Optional.of(userRole));
        when(userRepository.existsByUsernameIncludingDeleted("alice")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });

        UserDto expectedDto = new UserDto();
        expectedDto.setEmail("alice@example.com");
        expectedDto.setHasPassword(false);
        when(userMapper.toDto(any(User.class))).thenReturn(expectedDto);
        when(jwtService.generateToken(any(User.class))).thenReturn("app-jwt-token");

        AuthResponse response = authService.loginWithFirebase(request);

        assertThat(response.getToken()).isEqualTo("app-jwt-token");
        assertThat(response.getUser()).isSameAs(expectedDto);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getEmail()).isEqualTo("alice@example.com");
        assertThat(saved.getUsername()).isEqualTo("alice");
        assertThat(saved.getName()).isEqualTo("Alice Nguyen");
        assertThat(saved.getFirebaseUid()).isEqualTo("firebase-uid-1");
        assertThat(saved.getPasswordHash()).isNull();
        assertThat(saved.getAvatarUrl()).isEqualTo("https://lh3.googleusercontent.com/alice");
        assertThat(saved.getRole()).isSameAs(userRole);
    }

    @Test
    void loginWithFirebase_shouldReturnExistingUser_whenFirebaseUidMatches() {
        FirebaseLoginRequest request = new FirebaseLoginRequest();
        request.setIdToken("valid-token");

        User existing = new User();
        existing.setId(UUID.randomUUID());
        existing.setEmail("bob@example.com");
        existing.setFirebaseUid("firebase-uid-2");
        existing.setAvatarUrl("https://existing.avatar/bob.png");

        FirebaseUserInfo info = new FirebaseUserInfo(
                "firebase-uid-2",
                "bob@example.com",
                true,
                "Bob",
                "https://lh3.googleusercontent.com/bob"
        );
        UserDto dto = new UserDto();
        dto.setId(existing.getId());

        when(firebaseTokenVerifier.verify("valid-token")).thenReturn(info);
        when(userRepository.findByFirebaseUidIncludingDeleted("firebase-uid-2")).thenReturn(Optional.of(existing));
        when(userMapper.toDto(existing)).thenReturn(dto);
        when(jwtService.generateToken(existing)).thenReturn("jwt-bob");

        AuthResponse response = authService.loginWithFirebase(request);

        assertThat(response.getToken()).isEqualTo("jwt-bob");
        assertThat(response.getUser()).isSameAs(dto);
        verify(userRepository, never()).save(any());
    }

    @Test
    void loginWithFirebase_shouldLinkExistingAccount_whenVerifiedEmailMatches() {
        FirebaseLoginRequest request = new FirebaseLoginRequest();
        request.setIdToken("valid-token");

        User existing = new User();
        existing.setId(UUID.randomUUID());
        existing.setEmail("carol@example.com");
        existing.setPasswordHash("bcrypt-hash");

        FirebaseUserInfo info = new FirebaseUserInfo(
                "firebase-uid-3",
                "carol@example.com",
                true,
                "Carol",
                "https://lh3.googleusercontent.com/carol"
        );
        UserDto dto = new UserDto();
        dto.setId(existing.getId());
        dto.setHasPassword(true);

        when(firebaseTokenVerifier.verify("valid-token")).thenReturn(info);
        when(userRepository.findByFirebaseUidIncludingDeleted("firebase-uid-3")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIncludingDeleted("carol@example.com")).thenReturn(Optional.of(existing));
        when(userRepository.save(existing)).thenReturn(existing);
        when(userMapper.toDto(existing)).thenReturn(dto);
        when(jwtService.generateToken(existing)).thenReturn("jwt-carol");

        AuthResponse response = authService.loginWithFirebase(request);

        assertThat(response.getToken()).isEqualTo("jwt-carol");
        assertThat(existing.getFirebaseUid()).isEqualTo("firebase-uid-3");
        assertThat(existing.getAvatarUrl()).isEqualTo("https://lh3.googleusercontent.com/carol");
        verify(userRepository).save(existing);
    }

    @Test
    void loginWithFirebase_shouldDeduplicateUsername_whenPrefixIsTaken() {
        FirebaseLoginRequest request = new FirebaseLoginRequest();
        request.setIdToken("valid-token");

        FirebaseUserInfo info = new FirebaseUserInfo("uid-dup", "john@gmail.com", true, "John", null);
        Role userRole = new Role();
        userRole.setName(UserRoleEnum.USER);

        when(firebaseTokenVerifier.verify("valid-token")).thenReturn(info);
        when(userRepository.findByFirebaseUidIncludingDeleted("uid-dup")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIncludingDeleted("john@gmail.com")).thenReturn(Optional.empty());
        when(roleService.findEntityByName(UserRoleEnum.USER)).thenReturn(Optional.of(userRole));
        when(userRepository.existsByUsernameIncludingDeleted("john")).thenReturn(true);
        when(userRepository.existsByUsernameIncludingDeleted("john_2")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userMapper.toDto(any(User.class))).thenReturn(new UserDto());
        when(jwtService.generateToken(any(User.class))).thenReturn("jwt-john");

        authService.loginWithFirebase(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("john_2");
    }

    @Test
    void loginWithFirebase_shouldReject_whenEmailIsNotVerified() {
        FirebaseLoginRequest request = new FirebaseLoginRequest();
        request.setIdToken("unverified-token");

        FirebaseUserInfo info = new FirebaseUserInfo("uid-unverified", "unverified@example.com", false, "Test", null);
        when(firebaseTokenVerifier.verify("unverified-token")).thenReturn(info);
        when(userRepository.findByFirebaseUidIncludingDeleted("uid-unverified")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIncludingDeleted("unverified@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.loginWithFirebase(request))
                .isInstanceOf(InvalidFirebaseTokenException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void loginWithFirebase_shouldReject_whenMatchingAccountIsSoftDeleted() {
        FirebaseLoginRequest request = new FirebaseLoginRequest();
        request.setIdToken("deleted-token");

        User deleted = new User();
        deleted.setEmail("deleted@example.com");
        deleted.setDeletedAt(OffsetDateTime.now());

        FirebaseUserInfo info = new FirebaseUserInfo("uid-del", "deleted@example.com", true, "Deleted", null);
        when(firebaseTokenVerifier.verify("deleted-token")).thenReturn(info);
        when(userRepository.findByFirebaseUidIncludingDeleted("uid-del")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIncludingDeleted("deleted@example.com")).thenReturn(Optional.of(deleted));

        assertThatThrownBy(() -> authService.loginWithFirebase(request))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void login_shouldRejectCleanly_whenUserHasNoPasswordHash() {
        LoginRequest request = new LoginRequest();
        request.setEmail("google-only@example.com");
        request.setPassword("any-password");

        User googleOnlyUser = new User();
        googleOnlyUser.setEmail("google-only@example.com");
        googleOnlyUser.setPasswordHash(null);

        when(userRepository.findByEmail("google-only@example.com")).thenReturn(Optional.of(googleOnlyUser));

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(passwordEncoder, never()).matches(any(), any());
    }
}
