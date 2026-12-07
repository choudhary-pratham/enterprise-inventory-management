package com.pratham.devpilot.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.pratham.devpilot.dto.request.CodeAnalysisRequest;
import com.pratham.devpilot.dto.response.CodeAnalysisResponse;

public interface CodeAnalysisService {

    CodeAnalysisResponse analyze(CodeAnalysisRequest request) throws JsonMappingException, JsonProcessingException;
}