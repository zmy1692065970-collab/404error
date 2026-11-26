package com.campus.trade.identity;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "app.identity.mode", havingValue = "formal", matchIfMissing = true)
public class FormalIdentityAdapter implements CampusIdentityAdapter {
    private final HttpClient client =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper mapper;
    private final String endpoint, secret;

    public FormalIdentityAdapter(
            ObjectMapper mapper,
            @Value("${app.identity.endpoint:}") String endpoint,
            @Value("${app.identity.secret:}") String secret) {
        this.mapper = mapper;
        this.endpoint = endpoint;
        this.secret = secret;
    }

    public String source() {
        return "IF01";
    }

    public Result check(String ticket, Claims expected) {
        if (secret.isBlank() || !endpoint.startsWith("https://")) return Result.UNAVAILABLE;
        try {
            var request =
                    HttpRequest.newBuilder(URI.create(endpoint))
                            .timeout(Duration.ofSeconds(3))
                            .header("Authorization", "Bearer " + secret)
                            .header("Content-Type", "application/json")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            mapper.writeValueAsString(Map.of("ticket", ticket))))
                            .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return Result.UNAVAILABLE;
            var claims = mapper.readTree(response.body());
            if (!claims.path("valid").isBoolean()) return Result.UNAVAILABLE;
            return claims.path("valid").asBoolean()
                            && claims.path("enrolled").isBoolean()
                            && claims.path("enrolled").asBoolean()
                            && expected.studentId().equals(claims.path("studentId").asText())
                            && expected.realName().equals(claims.path("realName").asText())
                            && expected.college().equals(claims.path("college").asText())
                    ? Result.APPROVED
                    : Result.INVALID;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.UNAVAILABLE;
        } catch (java.io.IOException | IllegalArgumentException e) {
            return Result.UNAVAILABLE;
        }
    }
}
