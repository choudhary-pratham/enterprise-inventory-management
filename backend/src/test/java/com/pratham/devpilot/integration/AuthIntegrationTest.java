
package com.pratham.devpilot.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pratham.devpilot.common.enums.UserRole;
import com.pratham.devpilot.dto.request.RegisterRequest;
import com.pratham.devpilot.entity.User;
import com.pratham.devpilot.dto.request.LoginRequest;
import com.pratham.devpilot.repository.UserRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.pratham.devpilot.common.enums.UserRole;
import com.pratham.devpilot.entity.User;
import com.pratham.devpilot.repository.UserRepository;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.pratham.devpilot.dto.request.LoginRequest;

@SpringBootTest(properties = {
                "jwt.secret=devpilot-test-secret-key-must-be-at-least-32-bytes",
                "jwt.expiration=3600000",
                "spring.ai.google.genai.api-key=test-api-key"
})
@AutoConfigureMockMvc
@Testcontainers
class AuthIntegrationTest {

        @Container
        static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

        @DynamicPropertySource
        static void configureProperties(DynamicPropertyRegistry registry) {
                registry.add("spring.datasource.url", postgres::getJdbcUrl);
                registry.add("spring.datasource.username", postgres::getUsername);
                registry.add("spring.datasource.password", postgres::getPassword);
        }

        @Autowired
        private MockMvc mockMvc;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        private UserRepository userRepository;

        @Autowired
        private PasswordEncoder passwordEncoder;

        @Test
        void shouldRegisterUserSuccessfully() throws Exception {

                // Arrange
                String email = "test-" + UUID.randomUUID() + "@example.com";

                RegisterRequest request = new RegisterRequest(
                                "Test User",
                                email,
                                "Password@123");

                // Act & Assert: Send HTTP request
                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.id").exists())
                                .andExpect(jsonPath("$.name").value("Test User"))
                                .andExpect(jsonPath("$.email").value(email))
                                .andExpect(jsonPath("$.role").value("USER"));

                // Verify database persistence
                User savedUser = userRepository.findByEmail(email)
                                .orElseThrow();

                assertEquals("Test User", savedUser.getName());
                assertEquals(UserRole.USER, savedUser.getRole());
                assertTrue(savedUser.isEnabled());

                // Verify password is encrypted
                assertNotEquals("Password@123", savedUser.getPassword());

                assertTrue(
                                passwordEncoder.matches(
                                                "Password@123",
                                                savedUser.getPassword()));
        }

        @Test
        void shouldRejectDuplicateEmail() throws Exception {

                String email = "duplicate@example.com";

                RegisterRequest request = new RegisterRequest(
                                "Test User",
                                email,
                                "Password@123");

                String json = objectMapper.writeValueAsString(request);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json))
                                .andExpect(status().isCreated());

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json))
                                .andExpect(status().isConflict());
        }

        @Test
        void shouldRejectInvalidRegistrationData() throws Exception {

                RegisterRequest request = new RegisterRequest(
                                "Test User",
                                "invalid-email",
                                "123");

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isBadRequest());
        }

        @Test
        void shouldLoginUserSuccessfully() throws Exception {

                // Arrange: Register a user first
                String email = "login-" + UUID.randomUUID() + "@example.com";
                String password = "Password@123";

                RegisterRequest registerRequest = new RegisterRequest(
                                "Login Test User",
                                email,
                                password);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                // Act: Login using the registered credentials
                LoginRequest loginRequest = new LoginRequest(
                                email,
                                password);

                // Assert: Verify successful login response
                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.token").isNotEmpty())
                                .andExpect(jsonPath("$.userId").isNotEmpty())
                                .andExpect(jsonPath("$.name").value("Login Test User"))
                                .andExpect(jsonPath("$.email").value(email))
                                .andExpect(jsonPath("$.role").value("USER"));
        }

        @Test
        void shouldRejectLoginWithIncorrectPassword() throws Exception {

                String email = "wrong-pass-" + UUID.randomUUID() + "@example.com";

                RegisterRequest registerRequest = new RegisterRequest(
                                "Test User",
                                email,
                                "Password@123");

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                LoginRequest loginRequest = new LoginRequest(
                                email,
                                "WrongPassword@123");

                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.message")
                                                .value("Invalid email or password"));
        }

        @Test
        void shouldRejectLoginWithNonExistentEmail() throws Exception {

                LoginRequest loginRequest = new LoginRequest(
                                "unknown@example.com",
                                "Password@123");

                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.message")
                                                .value("Invalid email or password"));
        }

        @Test
        void shouldRejectRequestWithoutToken() throws Exception {

                mockMvc.perform(get("/api/v1/test/protected"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void shouldRejectRequestWithInvalidToken() throws Exception {

                mockMvc.perform(get("/api/v1/test/protected")
                                .header("Authorization", "Bearer invalid-token"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void shouldAllowAccessWithValidToken() throws Exception {

                // Register user
                String email = "jwt-" + UUID.randomUUID() + "@example.com";
                String password = "Password@123";

                RegisterRequest registerRequest = new RegisterRequest(
                                "JWT Test User",
                                email,
                                password);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                // Login and obtain JWT
                LoginRequest loginRequest = new LoginRequest(email, password);

                String loginResponse = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String token = objectMapper.readTree(loginResponse)
                                .get("token")
                                .asText();

                // Access protected endpoint using JWT
                mockMvc.perform(get("/api/v1/test/protected")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(content().string("Authenticated successfully"));
        }

        @Test
        void shouldAllowUserAccessToProtectedEndpoint() throws Exception {

                String email = "user-" + UUID.randomUUID() + "@example.com";
                String password = "Password@123";

                RegisterRequest registerRequest = new RegisterRequest("Normal User", email, password);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                LoginRequest loginRequest = new LoginRequest(email, password);

                String response = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String token = objectMapper.readTree(response).get("token").asText();

                mockMvc.perform(get("/api/v1/test/protected")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(content().string("Authenticated successfully"));
        }

        @Test
        void shouldDenyUserAccessToAdminEndpoint() throws Exception {

                String email = "user-admin-" + UUID.randomUUID() + "@example.com";
                String password = "Password@123";

                RegisterRequest registerRequest = new RegisterRequest("Normal User", email, password);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                LoginRequest loginRequest = new LoginRequest(email, password);

                String response = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String token = objectMapper.readTree(response).get("token").asText();

                mockMvc.perform(get("/api/v1/admin/test")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isForbidden());
        }

        @Test
        void shouldAllowAdminAccessToAdminEndpoint() throws Exception {

                String email = "admin-" + UUID.randomUUID() + "@example.com";
                String password = "Password@123";

                RegisterRequest registerRequest = new RegisterRequest("Admin User", email, password);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                // Promote the registered user to ADMIN in the test database
                User user = userRepository.findByEmail(email).orElseThrow();

                user.setRole(UserRole.ADMIN);
                userRepository.save(user);

                // Login after promotion
                LoginRequest loginRequest = new LoginRequest(email, password);

                String response = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String token = objectMapper.readTree(response).get("token").asText();

                mockMvc.perform(get("/api/v1/admin/test")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(content().string("Welcome Admin! You have access."));
        }

        @Test
        void shouldRejectLoginForDisabledUser() throws Exception {

                // 1. Register a user
                String email = "disabled-" + UUID.randomUUID() + "@example.com";
                String password = "Password@123";

                RegisterRequest registerRequest = new RegisterRequest(
                                "Disabled User",
                                email,
                                password);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                // 2. Disable the user in the test database
                User user = userRepository.findByEmail(email).orElseThrow();

                user.setEnabled(false);
                userRepository.save(user);

                // 3. Attempt login
                LoginRequest loginRequest = new LoginRequest(email, password);

                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.message")
                                                .value("Invalid email or password"));
        }

        @Test
        void shouldRejectPreviouslyIssuedTokenForDisabledUser() throws Exception {

                String email = "disabled-jwt-" + UUID.randomUUID() + "@example.com";
                String password = "Password@123";

                // 1. Register user
                RegisterRequest registerRequest = new RegisterRequest(
                                "Disabled JWT User",
                                email,
                                password);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                // 2. Login and obtain JWT
                LoginRequest loginRequest = new LoginRequest(email, password);

                String response = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String token = objectMapper.readTree(response)
                                .get("token")
                                .asText();

                // 3. Disable user after token generation
                User user = userRepository.findByEmail(email).orElseThrow();

                user.setEnabled(false);
                userRepository.save(user);

                // 4. Attempt protected access with the old JWT
                mockMvc.perform(get("/api/v1/test/protected")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void shouldRecognizeRoleChangeWithExistingToken() throws Exception {

                String email = "role-change-" + UUID.randomUUID() + "@example.com";
                String password = "Password@123";

                // 1. Register as USER
                RegisterRequest registerRequest = new RegisterRequest(
                                "Role Change User",
                                email,
                                password);

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(registerRequest)))
                                .andExpect(status().isCreated());

                // 2. Login and obtain JWT
                LoginRequest loginRequest = new LoginRequest(email, password);

                String response = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(loginRequest)))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String token = objectMapper.readTree(response)
                                .get("token")
                                .asText();

                // 3. Verify USER cannot access ADMIN endpoint
                mockMvc.perform(get("/api/v1/admin/test")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isForbidden());

                // 4. Promote user to ADMIN in test database
                User user = userRepository.findByEmail(email).orElseThrow();

                user.setRole(UserRole.ADMIN);
                userRepository.save(user);

                // 5. Reuse the SAME JWT
                mockMvc.perform(get("/api/v1/admin/test")
                                .header("Authorization", "Bearer " + token))
                                .andExpect(status().isOk())
                                .andExpect(content().string("Welcome Admin! You have access."));
        }

        @Test
        void shouldRejectUnauthenticatedAccessToAdminEndpoint() throws Exception {

                mockMvc.perform(get("/api/v1/admin/test"))
                                .andExpect(status().isUnauthorized());
        }

}
