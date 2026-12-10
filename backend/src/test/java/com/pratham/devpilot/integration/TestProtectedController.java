package com.pratham.devpilot.integration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.pratham.devpilot.repository.UserRepository;

@RestController
public class TestProtectedController {
    @Autowired
    private UserRepository userRepository;

    @GetMapping("/api/v1/test/protected")
    public String protectedEndpoint() {
        return "Authenticated successfully";
    }
}