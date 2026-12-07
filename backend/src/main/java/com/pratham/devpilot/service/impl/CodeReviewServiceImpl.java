
package com.pratham.devpilot.service.impl;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pratham.devpilot.dto.request.CodeReviewRequest;
import com.pratham.devpilot.dto.response.CodeReviewResponse;
import com.pratham.devpilot.service.CodeReviewService;
import com.pratham.devpilot.service.RedisService;
import com.pratham.devpilot.util.HashUtil;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CodeReviewServiceImpl implements CodeReviewService {

        private final ChatClient chatClient;
        private final ObjectMapper objectMapper;
        private final RedisService redisService;

        @Override
        public CodeReviewResponse review(CodeReviewRequest request) {

                // 1. Generate cache key using language and code.
                String input = request.getLanguage() + ":" + request.getCode();

                String cacheKey = "devpilot:code-review:v1:"
                                + HashUtil.sha256(input);

                // 2. Check Redis cache.
                Object cachedResponse = redisService.get(cacheKey);

                if (cachedResponse != null) {

                        System.out.println("CACHE HIT: " + cacheKey);

                        return objectMapper.convertValue(
                                        cachedResponse,
                                        CodeReviewResponse.class);
                }

                System.out.println("CACHE MISS: " + cacheKey);

                // 3. Call Gemini when cache misses.
                String response = chatClient
                                .prompt()
                                .system("""
                                                You are DevPilot, an expert software engineer and code reviewer.

                                                Review the provided source code.

                                                Return ONLY valid JSON.

                                                The JSON must contain exactly these fields:

                                                {
                                                  "overallAssessment": "Short overall assessment",
                                                  "qualityScore": "Score from 1/10 to 10/10",
                                                  "issues": ["issue 1", "issue 2"],
                                                  "improvements": ["improvement 1", "improvement 2"],
                                                  "bestPractices": ["practice 1", "practice 2"],
                                                  "improvedCode": "Improved version of the code"
                                                }

                                                Rules:
                                                - Identify correctness, readability, maintainability and performance issues.
                                                - Mention security issues when relevant.
                                                - Keep explanations concise.
                                                - issues MUST ALWAYS be an array of strings.
                                                - improvements MUST ALWAYS be an array of strings.
                                                - bestPractices MUST ALWAYS be an array of strings.
                                                - Even if there is only one item, return an array.
                                                - Do not use Markdown.
                                                - Do not wrap the JSON in ```json.
                                                - Do not add text outside the JSON.
                                                """)
                                .user("""
                                                Programming Language: %s

                                                Code:
                                                %s
                                                """.formatted(
                                                request.getLanguage(),
                                                request.getCode()))
                                .call()
                                .content();

                try {

                        // 4. Parse AI response into Jackson tree.
                        JsonNode rootNode = objectMapper.readTree(response);

                        if (!rootNode.isObject()) {
                                throw new IllegalArgumentException(
                                                "AI response must be a JSON object");
                        }

                        ObjectNode objectNode = (ObjectNode) rootNode;

                        // 5. Normalize array fields.
                        List<String> arrayFields = List.of(
                                        "issues",
                                        "improvements",
                                        "bestPractices");

                        for (String field : arrayFields) {

                                JsonNode fieldNode = objectNode.get(field);

                                if (fieldNode == null || fieldNode.isNull()) {

                                        objectNode.set(
                                                        field,
                                                        objectMapper.createArrayNode());

                                } else if (fieldNode.isTextual()) {

                                        ArrayNode arrayNode = objectMapper.createArrayNode();

                                        String value = fieldNode.asText();

                                        if (!value.isBlank()) {
                                                arrayNode.add(value);
                                        }

                                        objectNode.set(field, arrayNode);
                                }
                        }

                        // 6. Convert normalized JSON into response DTO.
                        CodeReviewResponse reviewResponse = objectMapper.treeToValue(
                                        objectNode,
                                        CodeReviewResponse.class);

                        // 7. Cache successful response for one hour.
                        redisService.set(
                                        cacheKey,
                                        reviewResponse,
                                        3600);

                        return reviewResponse;

                } catch (Exception e) {

                        throw new RuntimeException(
                                        "Failed to parse AI code review response",
                                        e);
                }
        }
}
