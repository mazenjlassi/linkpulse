package com.linkpulse.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpHeaders;

public record HttpResult(int status, HttpHeaders headers, String body) {

    private static final ObjectMapper JSON = new ObjectMapper();

    public JsonNode json() {
        try {
            if (body == null || body.isBlank()) {
                return JSON.nullNode();
            }
            return JSON.readTree(body);
        } catch (JsonProcessingException ex) {
            throw new AssertionError("Response body is not valid JSON: " + body, ex);
        }
    }

    public String header(String name) {
        return headers.firstValue(name).orElse(null);
    }
}
