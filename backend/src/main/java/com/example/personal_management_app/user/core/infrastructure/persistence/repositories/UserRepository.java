package com.example.personal_management_app.user.core.infrastructure.persistence.repositories;

import com.example.personal_management_app.user.core.infrastructure.persistence.entities.User;
import com.example.personal_management_app.user.core.infrastructure.persistence.projections.UserEmailProjection;
import com.example.personal_management_app.user.core.infrastructure.persistence.projections.UserRoleCountProjection;
import com.example.personal_management_app.user.core.infrastructure.persistence.projections.UserUsernameProjection;
import com.example.personal_management_app.user.role.enums.UserRoleEnum;
import com.example.personal_management_app.user.role.infrastructure.persistence.entities.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    @Query("select u.role.name from User u where u.id = :id and u.deletedAt is null")
    Optional<UserRoleEnum> findActiveRoleNameById(@Param("id") UUID id);

    @Query("select count(u) from User u where u.role.name = :roleName and u.deletedAt is null")
    long countActiveByRoleName(@Param("roleName") UserRoleEnum roleName);

    @Query("select count(u) from User u where u.deletedAt is null")
    long countActiveUsers();

    @Query("select count(u) from User u where u.deletedAt is not null")
    long countDeletedUsers();

    @Query("select count(u) from User u where u.createdAt >= :since")
    long countCreatedSince(@Param("since") OffsetDateTime since);

    @Query("select u.role.name as roleName, count(u) as count from User u where u.deletedAt is null and u.role is not null group by u.role.name")
    List<UserRoleCountProjection> countActiveGroupedByRole();

    @Query("select u.email from User u where u.id = :id and u.deletedAt is null")
    Optional<String> findActiveEmail(@Param("id") UUID id);

    // Find by email
    @Query("SELECT u FROM User u WHERE u.email = :email AND u.deletedAt IS NULL")
    Optional<User> findByEmail(@Param("email") String email);

    @Query("SELECT u FROM User u WHERE LOWER(u.email) = LOWER(:email)")
    Optional<User> findByEmailIncludingDeleted(@Param("email") String email);

    // Find by Firebase UID
    @Query("SELECT u FROM User u WHERE u.firebaseUid = :firebaseUid AND u.deletedAt IS NULL")
    Optional<User> findByFirebaseUid(@Param("firebaseUid") String firebaseUid);

    @Query("SELECT u FROM User u WHERE u.firebaseUid = :firebaseUid")
    Optional<User> findByFirebaseUidIncludingDeleted(@Param("firebaseUid") String firebaseUid);

    // Find by username
    @Query("SELECT u FROM User u WHERE u.username = :username AND u.deletedAt IS NULL")
    Optional<User> findByUsername(@Param("username") String username);

    // Find by role
    @Query("SELECT u FROM User u WHERE u.role = :role AND u.deletedAt IS NULL")
    List<User> findByRole(@Param("role") Role role);

    // Find active users
    @Query("SELECT u FROM User u WHERE u.deletedAt IS NULL")
    List<User> findActiveUsers();

    // Find deleted users
    @Query("SELECT u FROM User u WHERE u.deletedAt IS NOT NULL")
    List<User> findDeletedUsers();

    // Check existence by email
    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.email = :email AND u.deletedAt IS NULL")
    boolean existsByEmail(@Param("email") String email);

    // Check existence by username
    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.username = :username AND u.deletedAt IS NULL")
    boolean existsByUsername(@Param("username") String username);

    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.username = :username")
    boolean existsByUsernameIncludingDeleted(@Param("username") String username);

    // Bulk operations
    @Query("SELECT u FROM User u WHERE u.id IN :ids")
    List<User> findByIdIn(@Param("ids") List<UUID> ids);

    @Query("SELECT u FROM User u WHERE u.role IN :roles AND u.deletedAt IS NULL")
    List<User> findByRoleIn(@Param("roles") List<Role> roles);

    @Query("SELECT u FROM User u WHERE u.email IN :emails AND u.deletedAt IS NULL")
    List<User> findByEmailIn(@Param("emails") List<String> emails);

    @Query("SELECT u FROM User u WHERE u.username IN :usernames AND u.deletedAt IS NULL")
    List<User> findByUsernameIn(@Param("usernames") List<String> usernames);

    // Projections for efficient queries
    @Query("SELECT DISTINCT u.email FROM User u WHERE u.deletedAt IS NULL")
    List<UserEmailProjection> findAllEmails();

    @Query("SELECT DISTINCT u.username FROM User u WHERE u.deletedAt IS NULL")
    List<UserUsernameProjection> findAllUsernames();
}
