
package com.pratham.devpilot.service.impl;

import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pratham.devpilot.dto.request.DebugRequest;
import com.pratham.devpilot.dto.response.DebugResponse;
import com.pratham.devpilot.service.DebugService;
import com.pratham.devpilot.service.RedisService;
import com.pratham.devpilot.util.HashUtil;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DebugServiceImpl implements DebugService {

        private final ChatClient chatClient;
        private final ObjectMapper objectMapper;
        private final RedisService redisService;

        @Override
        public DebugResponse debug(DebugRequest request) {

                // 1. Generate cache key using language, code and error.
                String input = request.getLanguage() + ":"
                                + request.getCode() + ":"
                                + request.getError();

                String cacheKey = "devpilot:debugger:v1:"
                                + HashUtil.sha256(input);

                // 2. Check Redis cache.
                Object cachedResponse = redisService.get(cacheKey);

                if (cachedResponse != null) {

                        System.out.println("CACHE HIT: " + cacheKey);

                        return objectMapper.convertValue(
                                        cachedResponse,
                                        DebugResponse.class);
                }

                System.out.println("CACHE MISS: " + cacheKey);

                // 3. Call Gemini when cache misses.
                String response = chatClient
                                .prompt()
                                .system("""
                                                You are DevPilot, an expert software debugging assistant.

                                                Analyze the provided code and error/stack trace.

                                                Identify the most likely root cause and explain how to fix it.

                                                Return ONLY valid JSON.

                                                The JSON must contain exactly these fields:

                                                {
                                                  "errorType": "Type of exception or error",
                                                  "rootCause": "Root cause of the error",
                                                  "problematicCode": "Relevant problematic code",
                                                  "explanation": "Why the error occurs",
                                                  "fix": "Recommended fix",
                                                  "correctedCode": "Corrected version of the code",
                                                  "debuggingSteps": ["step 1", "step 2", "step 3"]
                                                }

                                                Rules:
                                                - Be technically accurate.
                                                - Base your analysis on the provided code and error.
                                                - Do not invent information that is not supported by the input.
                                                - Keep the explanation concise.
                                                - debuggingSteps MUST ALWAYS be an array of strings.
                                                - Even if there is only one debugging step, return an array.
                                                - Do not use Markdown.
                                                - Do not wrap the JSON in ```json.
                                                - Do not add text outside the JSON.
                                                """)
                                .user("""
                                                Programming Language:
                                                %s

                                                Code:
                                                %s

                                                Error / Stack Trace:
                                                %s
                                                """.formatted(
                                                request.getLanguage(),
                                                request.getCode(),
                                                request.getError()))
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

                        // 5. Normalize debuggingSteps.
                        List<String> arrayFields = List.of("debuggingSteps");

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
                        DebugResponse debugResponse = objectMapper.treeToValue(
                                        objectNode,
                                        DebugResponse.class);

                        // 7. Cache successful response for one hour.
                        redisService.set(
                                        cacheKey,
                                        debugResponse,
                                        3600);

                        return debugResponse;

                } catch (Exception e) {

                        throw new RuntimeException(
                                        "Failed to parse AI debugging response",
                                        e);
                }
        }
}
