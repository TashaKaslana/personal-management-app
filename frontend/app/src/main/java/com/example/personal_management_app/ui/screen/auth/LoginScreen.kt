package com.example.personal_management_app.ui.screen.auth

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.personal_management_app.ui.components.auth.AuthOrDivider
import com.example.personal_management_app.ui.components.auth.GoogleSignInButton
import com.example.personal_management_app.ui.theme.Loginblue
import com.example.personal_management_app.viewmodel.AuthViewModel
import com.example.personal_management_app.viewmodel.GoogleLoginOutcome
import retrofit2.HttpException
import java.io.IOException

@Composable
fun LoginScreen(
    modifier: Modifier = Modifier,
    navController: NavController,
    viewModel: AuthViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val requestScope = rememberCoroutineScope()
    var submitting by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf("") }

    val scrollState = rememberScrollState()

    Surface(
        modifier = modifier.fillMaxSize(),
        color = Color(0xFFF7F5F0)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Đăng nhập",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.Black
                )
                Text(
                    text = "Ứng dụng ghi chú của bạn",
                    fontSize = 14.sp,
                    color = Color.Gray
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    placeholder = { Text("Email") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White,
                        focusedBorderColor = Color(0xFF1A73E8),
                        unfocusedBorderColor = Color(0xFFE0E0E0)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Mật khẩu") },
                    placeholder = { Text("Mật khẩu") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White,
                        focusedBorderColor = Color(0xFF1A73E8),
                        unfocusedBorderColor = Color(0xFFE0E0E0)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    TextButton(
                        onClick = { navController.navigate("forgot_password_screen") },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Quên mật khẩu?", color = Loginblue, fontSize = 14.sp)
                    }
                }

                if (errorMessage.isNotEmpty()) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Button(
                    enabled = !submitting,
                    onClick = {
                        submitting = true
                        requestScope.launch {
                            val error = try {
                                viewModel.login(email, password)
                            } catch (error: IOException) {
                                error.localizedMessage ?: "Không thể kết nối máy chủ"
                            } catch (error: HttpException) {
                                "Yêu cầu thất bại (HTTP ${error.code()})"
                            }
                            submitting = false
                            errorMessage = error ?: ""
                            if (error == null) {
                                navController.navigate("home_screen") {
                                    popUpTo("login_screen") { inclusive = true }
                                }
                            }
                        }
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFF9A825),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .width(130.dp)
                ) {
                    Text("Đăng nhập", fontWeight = FontWeight.Bold)
                }

                TextButton(
                    onClick = { navController.navigate("register_screen") }
                ) {
                    Text(
                        text = "Chưa có tài khoản? Đăng ký",
                        color = Loginblue,
                        fontSize = 13.sp
                    )
                }
            }

            AuthOrDivider(modifier = Modifier.padding(vertical = 4.dp))

            GoogleSignInButton(
                enabled = !submitting,
                onClick = {
                    submitting = true
                    errorMessage = ""
                    requestScope.launch {
                        val outcome = try {
                            viewModel.loginWithGoogle(context)
                        } catch (error: IOException) {
                            GoogleLoginOutcome.Error(
                                error.localizedMessage ?: "Không thể kết nối máy chủ"
                            )
                        } catch (error: HttpException) {
                            GoogleLoginOutcome.Error("Yêu cầu thất bại (HTTP ${error.code()})")
                        }
                        submitting = false
                        when (outcome) {
                            GoogleLoginOutcome.Success -> {
                                navController.navigate("home_screen") {
                                    popUpTo("login_screen") { inclusive = true }
                                }
                            }

                            GoogleLoginOutcome.Cancelled -> Unit
                            is GoogleLoginOutcome.Error -> errorMessage = outcome.message
                        }
                    }
                }
            )
        }
    }
}
