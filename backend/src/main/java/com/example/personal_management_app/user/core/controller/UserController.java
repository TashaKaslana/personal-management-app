package com.example.personal_management_app.user.core.controller;

import lombok.RequiredArgsConstructor;
import com.example.personal_management_app.core.responses.RestApiResponse;
import com.example.personal_management_app.user.core.dtos.ChangePasswordRequest;
import com.example.personal_management_app.user.core.dtos.CreateUserRequest;
import com.example.personal_management_app.user.core.dtos.UpdateAvatarRequest;
import com.example.personal_management_app.user.core.dtos.UpdateUserRequest;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.service.UserPermissionService;
import com.example.personal_management_app.user.core.service.UserService;
import com.example.personal_management_app.user.permission.dtos.PermissionDto;
import com.example.personal_management_app.user.role.enums.UserRoleEnum;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final UserPermissionService userPermissionService;

    @GetMapping("/me")
    public ResponseEntity<RestApiResponse<UserDto>> getCurrentUser() {
        UserDto user = userService.getCurrentUser();
        return RestApiResponse.success(user, "Current user retrieved successfully");
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<UserDto>> createUser(@Valid @RequestBody CreateUserRequest request) {
        UserDto createdUser = userService.createUser(request);
        return RestApiResponse.created(createdUser, "User created successfully");
    }

    @PostMapping("/bulk")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<List<UserDto>>> createUsers(@Valid @RequestBody List<CreateUserRequest> requests) {
        List<UserDto> createdUsers = userService.createUsers(requests);
        return RestApiResponse.created(createdUsers, "Users created successfully");
    }

    @GetMapping("/{id}")
    @PreAuthorize("authentication.name == #id.toString() or hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
    public ResponseEntity<RestApiResponse<UserDto>> getUserById(@PathVariable UUID id) {
        UserDto user = userService.findById(id);
        return RestApiResponse.success(user, "User retrieved successfully");
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
    public ResponseEntity<RestApiResponse<List<UserDto>>> getAllUsers() {
        List<UserDto> users = userService.findAll();
        return RestApiResponse.success(users, "Users retrieved successfully");
    }

    @GetMapping("/paginated")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
    public ResponseEntity<RestApiResponse<List<UserDto>>> getAllUsers(Pageable pageable) {
        Page<UserDto> users = userService.findAll(pageable);
        return RestApiResponse.success(users, "Users retrieved successfully");
    }

    @GetMapping("/email/{email}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
    public ResponseEntity<RestApiResponse<UserDto>> getUserByEmail(@PathVariable String email) {
        UserDto user = userService.findByEmail(email);
        return RestApiResponse.success(user, "User retrieved successfully");
    }

    @GetMapping("/username/{username}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
    public ResponseEntity<RestApiResponse<UserDto>> getUserByUsername(@PathVariable String username) {
        UserDto user = userService.findByUsername(username);
        return RestApiResponse.success(user, "User retrieved successfully");
    }

    @GetMapping("/role/{roleName}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
    public ResponseEntity<RestApiResponse<List<UserDto>>> getUsersByRole(@PathVariable UserRoleEnum roleName) {
        List<UserDto> users = userService.findByRole(roleName);
        return RestApiResponse.success(users, "Users retrieved successfully");
    }

    @PostMapping("/emails")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<List<UserDto>>> getUsersByEmails(@RequestBody List<String> emails) {
        List<UserDto> users = userService.findByEmails(emails);
        return RestApiResponse.success(users, "Users retrieved successfully");
    }

    @PostMapping("/usernames")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<List<UserDto>>> getUsersByUsernames(@RequestBody List<String> usernames) {
        List<UserDto> users = userService.findByUsernames(usernames);
        return RestApiResponse.success(users, "Users retrieved successfully");
    }

    @GetMapping("/active")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
    public ResponseEntity<RestApiResponse<List<UserDto>>> getActiveUsers() {
        List<UserDto> users = userService.findActiveUsers();
        return RestApiResponse.success(users, "Active users retrieved successfully");
    }

    @GetMapping("/deleted")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<List<UserDto>>> getDeletedUsers() {
        List<UserDto> users = userService.findDeletedUsers();
        return RestApiResponse.success(users, "Deleted users retrieved successfully");
    }

    @PutMapping("/{id}")
    @PreAuthorize("authentication.name == #id.toString() or hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<UserDto>> updateUser(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
        UserDto updatedUser = userService.updateUser(id, request);
        return RestApiResponse.success(updatedUser, "User updated successfully");
    }

    @PutMapping("/{id}/avatar")
    @PreAuthorize("authentication.name == #id.toString()")
    public ResponseEntity<RestApiResponse<UserDto>> updateUserAvatar(
            @PathVariable UUID id,
            @RequestBody UpdateAvatarRequest request) {
        UserDto updatedUser = userService.updateAvatar(id, request != null ? request.avatarUrl() : null);
        return RestApiResponse.success(updatedUser, "Avatar updated successfully");
    }

    @PutMapping("/{id}/password")
    @PreAuthorize("authentication.name == #id.toString()")
    public ResponseEntity<RestApiResponse<UserDto>> updateUserPassword(@PathVariable UUID id, @Valid @RequestBody ChangePasswordRequest request) {
        UserDto updatedUser = userService.updatePassword(id, request.getCurrentPassword(), request.getNewPassword());
        return RestApiResponse.success(updatedUser, "Password updated successfully");
    }

    @PutMapping("/{id}/roles/{newRole}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<UserDto>> changeUserRole(@PathVariable UUID id, @PathVariable UserRoleEnum newRole) {
        UserDto updatedUser = userService.changeUserRole(id, newRole);
        return RestApiResponse.success(updatedUser, "User role changed successfully");
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<Void>> deleteUser(@PathVariable UUID id) {
        userService.deleteUser(id);
        return RestApiResponse.success("User deleted successfully");
    }

    @DeleteMapping("/bulk")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<Void>> deleteUsers(@RequestBody List<UUID> ids) {
        userService.deleteUsers(ids);
        return RestApiResponse.success("Users deleted successfully");
    }

    @DeleteMapping("/{id}/hard")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<RestApiResponse<Void>> hardDeleteUser(@PathVariable UUID id) {
        userService.hardDeleteUser(id);
        return RestApiResponse.success("User permanently deleted successfully");
    }

    @PutMapping("/{id}/restore")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<UserDto>> restoreUser(@PathVariable UUID id) {
        UserDto restoredUser = userService.restoreUser(id);
        return RestApiResponse.success(restoredUser, "User restored successfully");
    }

    @GetMapping("/check/email/{email}")
    public ResponseEntity<RestApiResponse<Boolean>> checkEmailTaken(@PathVariable String email) {
        boolean taken = userService.isEmailTaken(email);
        return RestApiResponse.success(taken, "Email availability checked");
    }

    @GetMapping("/check/username/{username}")
    public ResponseEntity<RestApiResponse<Boolean>> checkUsernameTaken(@PathVariable String username) {
        boolean taken = userService.isUsernameTaken(username);
        return RestApiResponse.success(taken, "Username availability checked");
    }

    @GetMapping("/count")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MODERATION')")
    public ResponseEntity<RestApiResponse<Long>> getUserCount() {
        long count = userService.count();
        return RestApiResponse.success(count, "User count retrieved successfully");
    }

    @GetMapping("/emails")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<List<String>>> getAllEmails() {
        List<String> emails = userService.getAllEmails();
        return RestApiResponse.success(emails, "All emails retrieved successfully");
    }

    @GetMapping("/usernames")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<List<String>>> getAllUsernames() {
        List<String> usernames = userService.getAllUsernames();
        return RestApiResponse.success(usernames, "All usernames retrieved successfully");
    }

    // User Permission endpoints
    @GetMapping("/{id}/permissions")
    @PreAuthorize("authentication.name == #id.toString() or hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<List<PermissionDto>>> getUserPermissions(@PathVariable UUID id) {
        List<PermissionDto> permissions = userPermissionService.getUserPermissions(id);
        return RestApiResponse.success(permissions, "User permissions retrieved successfully");
    }

    @GetMapping("/{id}/permissions/check")
    @PreAuthorize("authentication.name == #id.toString() or hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<Boolean>> checkUserPermission(
            @PathVariable UUID id,
            @RequestParam String feature,
            @RequestParam String action) {
        boolean hasPermission = userPermissionService.userHasPermission(id, feature, action);
        return RestApiResponse.success(hasPermission, "User permission checked");
    }

    @PostMapping("/{id}/permissions/check-any")
    @PreAuthorize("authentication.name == #id.toString() or hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<Boolean>> checkUserHasAnyPermission(
            @PathVariable UUID id,
            @RequestParam List<String> features,
            @RequestParam List<String> actions) {
        boolean hasAnyPermission = userPermissionService.userHasAnyPermission(id, features, actions);
        return RestApiResponse.success(hasAnyPermission, "User permissions checked");
    }

    @PostMapping("/{id}/permissions/check-all")
    @PreAuthorize("authentication.name == #id.toString() or hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    public ResponseEntity<RestApiResponse<Boolean>> checkUserHasAllPermissions(
            @PathVariable UUID id,
            @RequestParam List<String> features,
            @RequestParam List<String> actions) {
        boolean hasAllPermissions = userPermissionService.userHasAllPermissions(id, features, actions);
        return RestApiResponse.success(hasAllPermissions, "User permissions checked");
    }
}
