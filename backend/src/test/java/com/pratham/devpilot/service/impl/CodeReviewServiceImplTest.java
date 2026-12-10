
package com.pratham.devpilot.service.impl;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.ai.chat.client.ChatClient;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pratham.devpilot.dto.request.CodeReviewRequest;
import com.pratham.devpilot.dto.response.CodeReviewResponse;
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
class CodeReviewServiceImplTest {

    @Mock
    private ChatClient chatClient;

    @Mock
    private ChatClient.ChatClientRequestSpec requestSpec;

    @Mock
    private ChatClient.CallResponseSpec callResponseSpec;

    @Mock
    private RedisService redisService;

    private ObjectMapper objectMapper;

    private CodeReviewServiceImpl codeReviewService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();

        codeReviewService = new CodeReviewServiceImpl(
                chatClient,
                objectMapper,
                redisService);
    }

    private CodeReviewRequest createRequest() {

        return new CodeReviewRequest(
                "Java",
                "public int divide(int a, int b) { return a / b; }");
    }

    private String getCacheKey(CodeReviewRequest request) {

        String input = request.getLanguage() + ":" + request.getCode();

        return "devpilot:code-review:v1:" + HashUtil.sha256(input);
    }

    private void mockGeminiResponse(String aiResponse) {

        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callResponseSpec);
        when(callResponseSpec.content()).thenReturn(aiResponse);
    }

    @Test
    void review_WhenCacheHit_ShouldReturnCachedResponse() {

        // Arrange
        CodeReviewRequest request = createRequest();

        String cacheKey = getCacheKey(request);

        Map<String, Object> cachedData = Map.of(
                "overallAssessment", "Cached code review",
                "qualityScore", "8/10",
                "issues", List.of("Missing input validation"),
                "improvements", List.of("Add validation"),
                "bestPractices", List.of("Use defensive programming"),
                "improvedCode", "Improved Java code");

        when(redisService.get(cacheKey)).thenReturn(cachedData);

        // Act
        CodeReviewResponse result = codeReviewService.review(request);

        // Assert
        assertThat(result.getOverallAssessment())
                .isEqualTo("Cached code review");

        assertThat(result.getQualityScore()).isEqualTo("8/10");

        assertThat(result.getIssues())
                .containsExactly("Missing input validation");

        verifyNoInteractions(chatClient);

        verify(redisService, never()).set(
                anyString(),
                any(),
                any(Long.class));
    }

    @Test
    void review_WhenCacheMiss_ShouldCallGeminiAndSaveResponse() {

        // Arrange
        CodeReviewRequest request = createRequest();

        String cacheKey = getCacheKey(request);

        String aiResponse = """
                {
                    "overallAssessment": "Code needs validation",
                    "qualityScore": "6/10",
                    "issues": ["Division by zero risk"],
                    "improvements": ["Validate divisor"],
                    "bestPractices": ["Handle invalid inputs"],
                    "improvedCode": "Improved code"
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        CodeReviewResponse result = codeReviewService.review(request);

        // Assert
        assertThat(result.getOverallAssessment())
                .isEqualTo("Code needs validation");

        assertThat(result.getIssues())
                .containsExactly("Division by zero risk");

        verify(chatClient).prompt();

        verify(redisService).set(
                eq(cacheKey),
                any(CodeReviewResponse.class),
                eq(3600L));
    }

    @Test
    void review_WhenArrayFieldsAreStrings_ShouldConvertThemToLists() {

        // Arrange
        CodeReviewRequest request = createRequest();

        String aiResponse = """
                {
                    "overallAssessment": "Needs improvement",
                    "qualityScore": "5/10",
                    "issues": "Missing input validation",
                    "improvements": "Add divisor validation",
                    "bestPractices": "Use defensive programming",
                    "improvedCode": "Improved code"
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        CodeReviewResponse result = codeReviewService.review(request);

        // Assert
        assertThat(result.getIssues())
                .containsExactly("Missing input validation");

        assertThat(result.getImprovements())
                .containsExactly("Add divisor validation");

        assertThat(result.getBestPractices())
                .containsExactly("Use defensive programming");
    }

    @Test
    void review_WhenArrayFieldsAreMissing_ShouldReturnEmptyLists() {

        // Arrange
        CodeReviewRequest request = createRequest();

        String aiResponse = """
                {
                    "overallAssessment": "Review completed",
                    "qualityScore": "7/10",
                    "improvedCode": "Improved code"
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        CodeReviewResponse result = codeReviewService.review(request);

        // Assert
        assertThat(result.getIssues()).isEmpty();
        assertThat(result.getImprovements()).isEmpty();
        assertThat(result.getBestPractices()).isEmpty();
    }

    @Test
    void review_WhenArrayFieldsAreNull_ShouldReturnEmptyLists() {

        // Arrange
        CodeReviewRequest request = createRequest();

        String aiResponse = """
                {
                    "overallAssessment": "Review completed",
                    "qualityScore": "7/10",
                    "issues": null,
                    "improvements": null,
                    "bestPractices": null,
                    "improvedCode": "Improved code"
                }
                """;

        mockGeminiResponse(aiResponse);

        // Act
        CodeReviewResponse result = codeReviewService.review(request);

        // Assert
        assertThat(result.getIssues()).isEmpty();
        assertThat(result.getImprovements()).isEmpty();
        assertThat(result.getBestPractices()).isEmpty();
    }

    @Test
    void review_WhenGeminiReturnsInvalidJson_ShouldThrowException() {

        // Arrange
        CodeReviewRequest request = createRequest();

        mockGeminiResponse("This is not valid JSON");

        // Act and Assert
        assertThatThrownBy(() -> codeReviewService.review(request))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Failed to parse AI code review response");

        verify(redisService, never()).set(
                anyString(),
                any(),
                any(Long.class));
    }
}
