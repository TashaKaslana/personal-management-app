package com.example.personal_management_app.user.core.exception;

import com.example.personal_management_app.user.core.enums.UserError;

public class UserAccessDeniedException extends UserDomainException {

    public UserAccessDeniedException(String details) {
        super(UserError.USER_ACCESS_DENIED, details);
    }
}
