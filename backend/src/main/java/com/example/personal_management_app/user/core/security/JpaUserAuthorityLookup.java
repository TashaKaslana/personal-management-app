package com.example.personal_management_app.user.core.security;

import com.example.personal_management_app.core.security.UserAuthorityLookup;
import com.example.personal_management_app.user.core.infrastructure.persistence.repositories.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class JpaUserAuthorityLookup implements UserAuthorityLookup {

    private final UserRepository userRepository;

    @SuppressWarnings("null")
    @Override
    @Transactional(readOnly = true)
    public Optional<String> findActiveRoleName(UUID userId) {
        return userRepository.findActiveRoleNameById(userId)
                .map(Enum::name);
    }
}
