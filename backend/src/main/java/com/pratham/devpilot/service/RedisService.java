package com.pratham.devpilot.service;

public interface RedisService {

    void set(String key, Object value, long expirationSeconds);

    Object get(String key);

    void delete(String key);
}