package com.pratham.devpilot.service.impl;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.ai.chat.client.ChatClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pratham.devpilot.dto.request.CodeAnalysisRequest;
import com.pratham.devpilot.dto.response.CodeAnalysisResponse;
import com.pratham.devpilot.service.RedisService;
import com.pratham.devpilot.util.HashUtil;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import static org.mockito.Mockito.*;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CodeAnalysisServiceImplTest {

    @Mock
    private ChatClient chatClient;

    @Mock
    private ChatClient.ChatClientRequestSpec requestSpec;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    @Mock
    private RedisService redisService;

    private ObjectMapper objectMapper;

    private CodeAnalysisServiceImpl codeAnalysisService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();

        codeAnalysisService = new CodeAnalysisServiceImpl(
                chatClient,
                objectMapper,
                redisService);
    }

    private CodeAnalysisRequest createRequest() {

        CodeAnalysisRequest request = new CodeAnalysisRequest();

        request.setLanguage("Java");
        request.setContent("public int divide(int a, int b) { return a / b; }");

        return request;
    }

    private String getCacheKey(CodeAnalysisRequest request) {

        String input = request.getLanguage() + ":" + request.getContent();

        return "devpilot:code-analysis:v1:" + HashUtil.sha256(input);
    }

    private void mockGeminiResponse(String aiResponse) {

        when(chatClient.prompt()).thenReturn(requestSpec);

        when(requestSpec.system(anyString())).thenReturn(requestSpec);

        when(requestSpec.user(anyString())).thenReturn(requestSpec);

        when(requestSpec.call()).thenReturn(callResponseSpec);

        when(callResponseSpec.content()).thenReturn(aiResponse);
    }

    @Test
    void analyze_WhenCacheHit_ShouldReturnCachedResponse() throws Exception {

        // Arrange
        CodeAnalysisRequest request = createRequest();

        String cacheKey = getCacheKey(request);

        Map<String, Object> cachedData = Map.of(
                "summary", "Cached analysis",
                "rootCause", "Division by zero",
                "severity", "HIGH",
                "solution", "Validate divisor",
                "suggestedCode", "if (b == 0) throw new IllegalArgumentException();",
                "bestPractices", List.of("Validate input"));

        when(redisService.get(cacheKey)).thenReturn(cachedData);

        // Act
        CodeAnalysisResponse result = codeAnalysisService.analyze(request);

        // Assert
        assertThat(result.getSummary()).isEqualTo("Cached analysis");

        assertThat(result.getBestPractices())
                .containsExactly("Validate input");

        verify(redisService).get(cacheKey);

        // Gemini should not be called.
        verifyNoInteractions(chatClient);

        // No need to save an already cached response.
        verify(redisService, never()).set(
                anyString(),
                any(),
                any(Long.class));
    }

    @Test
    void analyze_WhenCacheMiss_ShouldCallGeminiAndSaveResponse() throws Exception {

        // Arrange
        CodeAnalysisRequest request = createRequest();

        String cacheKey = getCacheKey(request);

        String aiResponse = """
                {
                    "summary": "Division by zero risk",
                    "rootCause": "No divisor validation",
                    "severity": "HIGH",
                    "solution": "Validate divisor",
                    "suggestedCode": "if (b == 0) throw new IllegalArgumentException();",
                    "bestPractices": [
                        "Validate input",
                        "Handle invalid arguments"
                    ]
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        CodeAnalysisResponse result = codeAnalysisService.analyze(request);

        // Assert
        assertThat(result.getSummary()).isEqualTo("Division by zero risk");

        assertThat(result.getBestPractices())
                .containsExactly(
                        "Validate input",
                        "Handle invalid arguments");

        verify(redisService).get(cacheKey);

        verify(chatClient).prompt();

        verify(redisService).set(
                eq(cacheKey),
                any(CodeAnalysisResponse.class),
                eq(3600L));
    }

    @Test
    void analyze_WhenBestPracticesIsString_ShouldConvertToList() throws Exception {

        // Arrange
        CodeAnalysisRequest request = createRequest();

        String aiResponse = """
                {
                    "summary": "Analysis completed",
                    "rootCause": "Missing validation",
                    "severity": "MEDIUM",
                    "solution": "Add validation",
                    "suggestedCode": "Validate input",
                    "bestPractices": "Practice defensive programming"
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        CodeAnalysisResponse result = codeAnalysisService.analyze(request);

        // Assert
        assertThat(result.getBestPractices())
                .containsExactly("Practice defensive programming");
    }

    @Test
    void analyze_WhenBestPracticesIsMissing_ShouldReturnEmptyList() throws Exception {

        // Arrange
        CodeAnalysisRequest request = createRequest();

        String aiResponse = """
                {
                    "summary": "Analysis completed",
                    "rootCause": "Unknown",
                    "severity": "LOW",
                    "solution": "Review code",
                    "suggestedCode": "No changes",
                }
                """.replace(",\n}", "\n}");

        mockGeminiResponse(aiResponse);

        // Act
        CodeAnalysisResponse result = codeAnalysisService.analyze(request);

        // Assert
        assertThat(result.getBestPractices()).isEmpty();
    }

    @Test
    void analyze_WhenBestPracticesIsNull_ShouldReturnEmptyList() throws Exception {

        // Arrange
        CodeAnalysisRequest request = createRequest();

        String aiResponse = """
                {
                    "summary": "Analysis completed",
                    "rootCause": "Unknown",
                    "severity": "LOW",
                    "solution": "Review code",
                    "suggestedCode": "No changes",
                    "bestPractices": null
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        CodeAnalysisResponse result = codeAnalysisService.analyze(request);

        // Assert
        assertThat(result.getBestPractices()).isEmpty();
    }

    @Test
    void analyze_WhenGeminiReturnsInvalidJson_ShouldThrowException() {

        // Arrange
        CodeAnalysisRequest request = createRequest();

        mockGeminiResponse("This is not valid JSON");

        // Act and Assert
        assertThatThrownBy(() -> codeAnalysisService.analyze(request))
                .isInstanceOf(com.fasterxml.jackson.core.JsonProcessingException.class);

        // Invalid response must not be cached.
        verify(redisService, never()).set(
                anyString(),
                any(),
                any(Long.class));
    }
}
