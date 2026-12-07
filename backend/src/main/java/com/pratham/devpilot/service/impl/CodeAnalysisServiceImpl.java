
package com.pratham.devpilot.service.impl;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pratham.devpilot.dto.request.CodeAnalysisRequest;
import com.pratham.devpilot.dto.response.CodeAnalysisResponse;
import com.pratham.devpilot.service.CodeAnalysisService;
import com.pratham.devpilot.service.RedisService;
import com.pratham.devpilot.util.HashUtil;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CodeAnalysisServiceImpl implements CodeAnalysisService {

        private final ChatClient chatClient;
        private final ObjectMapper objectMapper;
        private final RedisService redisService;

        @Override
        public CodeAnalysisResponse analyze(CodeAnalysisRequest request)
                        throws JsonMappingException, JsonProcessingException {

                // Generate cache key using language and content.
                String input = request.getLanguage() + ":" + request.getContent();

                String cacheKey = "devpilot:code-analysis:v1:"
                                + HashUtil.sha256(input);

                // Check Redis cache first.
                Object cachedResponse = redisService.get(cacheKey);

                if (cachedResponse != null) {

                        System.out.println("CACHE HIT: " + cacheKey);

                        return objectMapper.convertValue(
                                        cachedResponse,
                                        CodeAnalysisResponse.class);
                }

                System.out.println("CACHE MISS: " + cacheKey);

                // Call Gemini when cache misses.
                String response = chatClient
                                .prompt()
                                .system("""
                                                You are an expert software engineer and code reviewer.

                                                Analyze the provided code and return ONLY valid JSON.

                                                The JSON must contain exactly these fields:
                                                summary,
                                                rootCause,
                                                severity,
                                                solution,
                                                suggestedCode,
                                                bestPractices

                                                Expected data types:
                                                - summary: String
                                                - rootCause: String
                                                - severity: String
                                                - solution: String
                                                - suggestedCode: String
                                                - bestPractices: Array of Strings

                                                IMPORTANT:
                                                - bestPractices MUST ALWAYS be a JSON array.
                                                - Even if there is only one best practice, return an array.
                                                - Never return bestPractices as a single string.

                                                Example:
                                                {
                                                    "summary": "Code analysis summary",
                                                    "rootCause": "Identified root cause",
                                                    "severity": "MEDIUM",
                                                    "solution": "Suggested solution",
                                                    "suggestedCode": "Improved code",
                                                    "bestPractices": [
                                                        "Validate input arguments",
                                                        "Handle exceptions appropriately"
                                                    ]
                                                }

                                                Keep the response concise.
                                                Do not use Markdown.
                                                Do not wrap the JSON in ```json.
                                                Do not add text outside the JSON.
                                                """)
                                .user("""
                                                Language:
                                                %s

                                                Code:
                                                %s
                                                """.formatted(
                                                request.getLanguage(),
                                                request.getContent()))
                                .call()
                                .content();

                // Normalize AI response before mapping it to the DTO.
                JsonNode rootNode = objectMapper.readTree(response);

                if (!rootNode.isObject()) {
                        throw new IllegalArgumentException(
                                        "AI response must be a JSON object");
                }

                ObjectNode objectNode = (ObjectNode) rootNode;

                JsonNode bestPracticesNode = objectNode.get("bestPractices");

                if (bestPracticesNode == null || bestPracticesNode.isNull()) {

                        objectNode.set(
                                        "bestPractices",
                                        objectMapper.createArrayNode());

                } else if (bestPracticesNode.isTextual()) {

                        ArrayNode bestPracticesArray = objectMapper.createArrayNode();

                        String practice = bestPracticesNode.asText();

                        if (!practice.isBlank()) {
                                bestPracticesArray.add(practice);
                        }

                        objectNode.set("bestPractices", bestPracticesArray);
                }

                // Convert normalized JSON into response DTO.
                CodeAnalysisResponse analysisResponse = objectMapper.treeToValue(
                                objectNode,
                                CodeAnalysisResponse.class);

                // Store successful response in Redis for one hour.
                redisService.set(
                                cacheKey,
                                analysisResponse,
                                3600);

                return analysisResponse;
        }
}
