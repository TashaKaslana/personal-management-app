package com.example.personal_management_app.user.core.service;

import com.example.personal_management_app.core.services.JwtService;
import com.example.personal_management_app.user.core.dtos.AuthResponse;
import com.example.personal_management_app.user.core.dtos.CreateUserRequest;
import com.example.personal_management_app.user.core.dtos.FirebaseLoginRequest;
import com.example.personal_management_app.user.core.dtos.FirebaseUserInfo;
import com.example.personal_management_app.user.core.dtos.LoginRequest;
import com.example.personal_management_app.user.core.dtos.RegisterRequest;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.exception.InvalidCredentialsException;
import com.example.personal_management_app.user.core.exception.InvalidFirebaseTokenException;
import com.example.personal_management_app.user.core.exception.UserEmailExistsException;
import com.example.personal_management_app.user.core.infrastructure.mapstruct.UserMapper;
import com.example.personal_management_app.user.core.infrastructure.persistence.entities.User;
import com.example.personal_management_app.user.core.infrastructure.persistence.repositories.UserRepository;
import com.example.personal_management_app.user.role.enums.UserRoleEnum;
import com.example.personal_management_app.user.role.exception.RoleNotFoundException;
import com.example.personal_management_app.user.role.infrastructure.persistence.entities.Role;
import com.example.personal_management_app.user.role.service.RoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthService {

    private final UserRepository userRepository;
    private final UserService userService;
    private final RoleService roleService;
    private final UserMapper userMapper;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final FirebaseTokenVerifier firebaseTokenVerifier;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new UserEmailExistsException(request.getEmail());
        }

        CreateUserRequest createUserRequest = new CreateUserRequest();
        createUserRequest.setName(request.getName().trim());
        createUserRequest.setEmail(request.getEmail().trim());
        createUserRequest.setPassword(request.getPassword());

        UserDto user = userService.createUser(createUserRequest);
        return issueToken(user);
    }

    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail())
            .orElseThrow(InvalidCredentialsException::new);

        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        UserDto userDto = userMapper.toDto(user);
        String token = jwtService.generateToken(user);
        return new AuthResponse(token, userDto);
    }

    @Transactional
    public AuthResponse loginWithFirebase(FirebaseLoginRequest request) {
        FirebaseUserInfo info = firebaseTokenVerifier.verify(request.getIdToken());
        String normalizedEmail = info.email().trim().toLowerCase(Locale.ROOT);

        // 1. Existing user matched by Firebase UID
        Optional<User> existingByUid = userRepository.findByFirebaseUidIncludingDeleted(info.uid());
        if (existingByUid.isPresent()) {
            User user = existingByUid.get();
            if (user.getDeletedAt() != null) {
                throw new InvalidCredentialsException();
            }
            if (isBlank(user.getAvatarUrl()) && !isBlank(info.avatarUrl())) {
                user.setAvatarUrl(info.avatarUrl().trim());
                user = userRepository.save(user);
            }
            return new AuthResponse(jwtService.generateToken(user), userMapper.toDto(user));
        }

        // 2. Existing user matched by email (auto-link only when email is verified)
        Optional<User> existingByEmail = userRepository.findByEmailIncludingDeleted(normalizedEmail);
        if (existingByEmail.isPresent()) {
            User user = existingByEmail.get();
            if (user.getDeletedAt() != null) {
                throw new InvalidCredentialsException();
            }
            if (!info.emailVerified()) {
                throw new InvalidFirebaseTokenException("Email is not verified");
            }
            if (user.getFirebaseUid() != null && !user.getFirebaseUid().equals(info.uid())) {
                throw new InvalidCredentialsException();
            }
            user.setFirebaseUid(info.uid());
            if (isBlank(user.getAvatarUrl()) && !isBlank(info.avatarUrl())) {
                user.setAvatarUrl(info.avatarUrl().trim());
            }
            User savedUser = userRepository.save(user);
            return new AuthResponse(jwtService.generateToken(savedUser), userMapper.toDto(savedUser));
        }

        // 3. New user JIT provisioning
        if (!info.emailVerified()) {
            throw new InvalidFirebaseTokenException("Email is not verified");
        }

        Role role = roleService.findEntityByName(UserRoleEnum.USER)
            .orElseThrow(() -> new RoleNotFoundException("name", UserRoleEnum.USER));

        String username = generateUniqueUsername(normalizedEmail);
        String displayName = !isBlank(info.name()) ? info.name().trim() : username;

        User newUser = new User();
        newUser.setName(displayName);
        newUser.setEmail(normalizedEmail);
        newUser.setUsername(username);
        newUser.setFirebaseUid(info.uid());
        newUser.setPasswordHash(null);
        if (!isBlank(info.avatarUrl())) {
            newUser.setAvatarUrl(info.avatarUrl().trim());
        }
        newUser.setRole(role);

        User savedUser = userRepository.save(newUser);
        return new AuthResponse(jwtService.generateToken(savedUser), userMapper.toDto(savedUser));
    }

    @Transactional
    public AuthResponse issueToken(UserDto userDto) {
        User user = userRepository.findById(userDto.getId())
            .orElseThrow(InvalidCredentialsException::new);
        return new AuthResponse(jwtService.generateToken(user), userDto);
    }

    private String generateUniqueUsername(String email) {
        int atIndex = email.indexOf('@');
        String rawPrefix = atIndex > 0 ? email.substring(0, atIndex) : email;
        String base = rawPrefix.replaceAll("[^a-zA-Z0-9._-]", "");
        if (base.isBlank()) {
            base = "user";
        }

        if (!userRepository.existsByUsernameIncludingDeleted(base)) {
            return base;
        }

        for (int suffix = 2; suffix <= 20; suffix++) {
            String candidate = base + "_" + suffix;
            if (!userRepository.existsByUsernameIncludingDeleted(candidate)) {
                return candidate;
            }
        }

        return base + "_" + UUID.randomUUID().toString().substring(0, 8);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
