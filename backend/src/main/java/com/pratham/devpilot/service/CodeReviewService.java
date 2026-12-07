package com.pratham.devpilot.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.pratham.devpilot.dto.request.CodeReviewRequest;
import com.pratham.devpilot.dto.response.CodeReviewResponse;

public interface CodeReviewService {

    CodeReviewResponse review(CodeReviewRequest request) throws JsonMappingException, JsonProcessingException;
}