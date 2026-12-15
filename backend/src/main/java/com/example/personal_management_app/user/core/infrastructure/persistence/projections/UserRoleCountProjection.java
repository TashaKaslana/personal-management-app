package com.example.personal_management_app.user.core.infrastructure.persistence.projections;

import com.example.personal_management_app.user.role.enums.UserRoleEnum;

public interface UserRoleCountProjection {
    UserRoleEnum getRoleName();
    long getCount();
}
