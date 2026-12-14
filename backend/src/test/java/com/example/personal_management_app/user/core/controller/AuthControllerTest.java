package com.example.personal_management_app.user.core.controller;

import com.example.personal_management_app.core.config.SecurityConfig;
import com.example.personal_management_app.core.exception.GlobalExceptionHandler;
import com.example.personal_management_app.core.services.JwtService;
import com.example.personal_management_app.user.core.dtos.AuthResponse;
import com.example.personal_management_app.user.core.dtos.UserDto;
import com.example.personal_management_app.user.core.exception.InvalidFirebaseTokenException;
import com.example.personal_management_app.user.core.exception.UserSpecificExceptionHandler;
import com.example.personal_management_app.user.core.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthController.class)
@Import({SecurityConfig.class, UserSpecificExceptionHandler.class, GlobalExceptionHandler.class})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void loginWithFirebase_shouldReturnOk_withoutBearerToken() throws Exception {
        UserDto userDto = new UserDto();
        userDto.setId(UUID.randomUUID());
        userDto.setEmail("alice@example.com");
        userDto.setUsername("alice");
        userDto.setHasPassword(false);

        when(authService.loginWithFirebase(any()))
                .thenReturn(new AuthResponse("app-jwt-token", userDto));

        mockMvc.perform(post("/auth/firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"valid-firebase-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.token").value("app-jwt-token"))
                .andExpect(jsonPath("$.data.user.email").value("alice@example.com"))
                .andExpect(jsonPath("$.data.user.hasPassword").value(false));
    }

    @Test
    void loginWithFirebase_shouldReturnBadRequest_whenIdTokenIsBlank() throws Exception {
        mockMvc.perform(post("/auth/firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void loginWithFirebase_shouldReturnUnauthorized_whenTokenIsInvalid() throws Exception {
        when(authService.loginWithFirebase(any()))
                .thenThrow(new InvalidFirebaseTokenException());

        mockMvc.perform(post("/auth/firebase")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"expired-token\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }
}
