package com.example.personal_management_app.user.core.service;

import com.example.personal_management_app.core.security.CurrentUserProvider;
import com.example.personal_management_app.media.core.service.MediaService;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.exception.UserAccessDeniedException;
import com.example.personal_management_app.user.core.infrastructure.mapstruct.UserMapper;
import com.example.personal_management_app.user.core.infrastructure.persistence.entities.User;
import com.example.personal_management_app.user.core.infrastructure.persistence.repositories.UserRepository;
import com.example.personal_management_app.user.role.enums.UserRoleEnum;
import com.example.personal_management_app.user.role.infrastructure.persistence.entities.Role;
import com.example.personal_management_app.user.role.service.RoleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserRoleServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private RoleService roleService;
    @Mock private UserMapper userMapper;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private CurrentUserProvider currentUserProvider;
    @Mock private MediaService mediaService;

    @InjectMocks
    private UserService userService;

    private User buildUser(UUID id, UserRoleEnum roleEnum) {
        Role role = new Role();
        role.setName(roleEnum);
        User user = new User();
        user.setId(id);
        user.setRole(role);
        return user;
    }

    @Test
    void changeUserRole_shouldRejectSelfRoleChange() {
        UUID actorId = UUID.randomUUID();
        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actorId));

        assertThatThrownBy(() -> userService.changeUserRole(actorId, UserRoleEnum.USER))
                .isInstanceOf(UserAccessDeniedException.class)
                .hasMessageContaining("own role");
    }

    @Test
    void changeUserRole_shouldAllowAdminToPromoteUserToModeration() {
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User target = buildUser(targetId, UserRoleEnum.USER);
        Role modRole = new Role();
        modRole.setName(UserRoleEnum.MODERATION);
        UserDto expectedDto = new UserDto();
        expectedDto.setId(targetId);

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actorId));
        when(currentUserProvider.hasAnyRole("SUPER_ADMIN")).thenReturn(false);
        when(currentUserProvider.hasAnyRole("ADMIN")).thenReturn(true);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));
        when(roleService.findEntityByName(UserRoleEnum.MODERATION)).thenReturn(Optional.of(modRole));
        when(userRepository.save(target)).thenReturn(target);
        when(userMapper.toDto(target)).thenReturn(expectedDto);

        UserDto result = userService.changeUserRole(targetId, UserRoleEnum.MODERATION);

        assertThat(result).isSameAs(expectedDto);
        assertThat(target.getRole().getName()).isEqualTo(UserRoleEnum.MODERATION);
        verify(userRepository).save(target);
    }

    @Test
    void changeUserRole_shouldRejectAdminPromotingToAdminOrSuperAdmin() {
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User target = buildUser(targetId, UserRoleEnum.USER);

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actorId));
        when(currentUserProvider.hasAnyRole("SUPER_ADMIN")).thenReturn(false);
        when(currentUserProvider.hasAnyRole("ADMIN")).thenReturn(true);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> userService.changeUserRole(targetId, UserRoleEnum.ADMIN))
                .isInstanceOf(UserAccessDeniedException.class)
                .hasMessageContaining("SUPER_ADMIN");
    }

    @Test
    void changeUserRole_shouldRejectDemotingLastActiveSuperAdmin() {
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User target = buildUser(targetId, UserRoleEnum.SUPER_ADMIN);

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actorId));
        when(currentUserProvider.hasAnyRole("SUPER_ADMIN")).thenReturn(true);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));
        when(userRepository.countActiveByRoleName(UserRoleEnum.SUPER_ADMIN)).thenReturn(1L);

        assertThatThrownBy(() -> userService.changeUserRole(targetId, UserRoleEnum.ADMIN))
                .isInstanceOf(UserAccessDeniedException.class)
                .hasMessageContaining("last active SUPER_ADMIN");
    }

    @Test
    void changeUserRole_shouldRejectDeletedUser() {
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User target = buildUser(targetId, UserRoleEnum.USER);
        target.setDeletedAt(OffsetDateTime.now());

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actorId));
        when(currentUserProvider.hasAnyRole("SUPER_ADMIN")).thenReturn(true);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> userService.changeUserRole(targetId, UserRoleEnum.MODERATION))
                .isInstanceOf(UserAccessDeniedException.class)
                .hasMessageContaining("deleted user");
    }

    @Test
    void changeUserRole_shouldAllowSuperAdminToPromoteUserToAdmin() {
        UUID actorId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        User target = buildUser(targetId, UserRoleEnum.USER);
        Role adminRole = new Role();
        adminRole.setName(UserRoleEnum.ADMIN);
        UserDto expectedDto = new UserDto();
        expectedDto.setId(targetId);

        when(currentUserProvider.getCurrentUserId()).thenReturn(Optional.of(actorId));
        when(currentUserProvider.hasAnyRole("SUPER_ADMIN")).thenReturn(true);
        when(userRepository.findById(targetId)).thenReturn(Optional.of(target));
        when(roleService.findEntityByName(UserRoleEnum.ADMIN)).thenReturn(Optional.of(adminRole));
        when(userRepository.save(any(User.class))).thenReturn(target);
        when(userMapper.toDto(target)).thenReturn(expectedDto);

        UserDto result = userService.changeUserRole(targetId, UserRoleEnum.ADMIN);

        assertThat(result).isSameAs(expectedDto);
        assertThat(target.getRole().getName()).isEqualTo(UserRoleEnum.ADMIN);
    }
}
