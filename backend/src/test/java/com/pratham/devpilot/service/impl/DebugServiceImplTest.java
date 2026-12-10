
package com.pratham.devpilot.service.impl;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.ai.chat.client.ChatClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pratham.devpilot.dto.request.DebugRequest;
import com.pratham.devpilot.dto.response.DebugResponse;
import com.pratham.devpilot.service.RedisService;
import com.pratham.devpilot.util.HashUtil;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import static org.mockito.Mockito.*;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DebugServiceImplTest {

    @Mock
    private ChatClient chatClient;

    @Mock
    private ChatClient.ChatClientRequestSpec requestSpec;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    @Mock
    private RedisService redisService;

    private ObjectMapper objectMapper;

    private DebugServiceImpl debugService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();

        debugService = new DebugServiceImpl(
                chatClient,
                objectMapper,
                redisService);
    }

    private DebugRequest createRequest() {

        return new DebugRequest(
                "Java",
                "public int divide(int a, int b) { return a / b; }",
                "java.lang.ArithmeticException: / by zero");
    }

    private String getCacheKey(DebugRequest request) {

        String input = request.getLanguage() + ":"
                + request.getCode() + ":"
                + request.getError();

        return "devpilot:debugger:v1:" + HashUtil.sha256(input);
    }

    private void mockGeminiResponse(String aiResponse) {

        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callResponseSpec);
        when(callResponseSpec.content()).thenReturn(aiResponse);
    }

    @Test
    void debug_WhenCacheHit_ShouldReturnCachedResponse() {

        // Arrange
        DebugRequest request = createRequest();

        String cacheKey = getCacheKey(request);

        Map<String, Object> cachedData = Map.of(
                "errorType", "ArithmeticException",
                "rootCause", "Division by zero",
                "problematicCode", "return a / b;",
                "explanation", "The divisor is zero.",
                "fix", "Validate divisor before division.",
                "correctedCode", "if (b == 0) throw new IllegalArgumentException();",
                "debuggingSteps", List.of("Check divisor"));

        when(redisService.get(cacheKey)).thenReturn(cachedData);

        // Act
        DebugResponse result = debugService.debug(request);

        // Assert
        assertThat(result.getErrorType())
                .isEqualTo("ArithmeticException");

        assertThat(result.getDebuggingSteps())
                .containsExactly("Check divisor");

        verifyNoInteractions(chatClient);

        verify(redisService, never()).set(
                anyString(),
                any(),
                any(Long.class));
    }

    @Test
    void debug_WhenCacheMiss_ShouldCallGeminiAndSaveResponse() {

        // Arrange
        DebugRequest request = createRequest();

        String cacheKey = getCacheKey(request);

        String aiResponse = """
                {
                    "errorType": "ArithmeticException",
                    "rootCause": "Division by zero",
                    "problematicCode": "return a / b;",
                    "explanation": "The divisor is zero.",
                    "fix": "Validate divisor before division.",
                    "correctedCode": "if (b == 0) throw new IllegalArgumentException();",
                    "debuggingSteps": [
                        "Check divisor",
                        "Add input validation"
                    ]
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        DebugResponse result = debugService.debug(request);

        // Assert
        assertThat(result.getErrorType())
                .isEqualTo("ArithmeticException");

        assertThat(result.getDebuggingSteps())
                .containsExactly(
                        "Check divisor",
                        "Add input validation");

        verify(chatClient).prompt();

        verify(redisService).set(
                eq(cacheKey),
                any(DebugResponse.class),
                eq(3600L));
    }

    @Test
    void debug_WhenDebuggingStepsIsString_ShouldConvertToList() {

        // Arrange
        DebugRequest request = createRequest();

        String aiResponse = """
                {
                    "errorType": "ArithmeticException",
                    "rootCause": "Division by zero",
                    "problematicCode": "return a / b;",
                    "explanation": "The divisor is zero.",
                    "fix": "Validate divisor.",
                    "correctedCode": "Improved code",
                    "debuggingSteps": "Check whether divisor is zero"
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        DebugResponse result = debugService.debug(request);

        // Assert
        assertThat(result.getDebuggingSteps())
                .containsExactly("Check whether divisor is zero");
    }

    @Test
    void debug_WhenDebuggingStepsIsMissing_ShouldReturnEmptyList() {

        // Arrange
        DebugRequest request = createRequest();

        String aiResponse = """
                {
                    "errorType": "ArithmeticException",
                    "rootCause": "Division by zero",
                    "problematicCode": "return a / b;",
                    "explanation": "The divisor is zero.",
                    "fix": "Validate divisor.",
                    "correctedCode": "Improved code"
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        DebugResponse result = debugService.debug(request);

        // Assert
        assertThat(result.getDebuggingSteps()).isEmpty();
    }

    @Test
    void debug_WhenDebuggingStepsIsNull_ShouldReturnEmptyList() {

        // Arrange
        DebugRequest request = createRequest();

        String aiResponse = """
                {
                    "errorType": "ArithmeticException",
                    "rootCause": "Division by zero",
                    "problematicCode": "return a / b;",
                    "explanation": "The divisor is zero.",
                    "fix": "Validate divisor.",
                    "correctedCode": "Improved code",
                    "debuggingSteps": null
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        DebugResponse result = debugService.debug(request);

        // Assert
        assertThat(result.getDebuggingSteps()).isEmpty();
    }

    @Test
    void debug_WhenGeminiReturnsInvalidJson_ShouldThrowException() {

        // Arrange
        DebugRequest request = createRequest();

        mockGeminiResponse("This is not valid JSON");

        // Act and Assert
        assertThatThrownBy(() -> debugService.debug(request))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Failed to parse AI debugging response");

        verify(redisService, never()).set(
                anyString(),
                any(),
                any(Long.class));
    }
}
