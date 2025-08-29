
package com.bfh;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.web.client.RestTemplate;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@SpringBootApplication
public class Application implements CommandLineRunner {

    @Value("${app.name}") private String name;
    @Value("${app.regNo}") private String regNo;
    @Value("${app.email}") private String email;
    @Value("${endpoint.register}") private String registerUrl;

    private final RestTemplate restTemplate = new RestTemplate();

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }

    @Override
    public void run(String... args) throws Exception {
        System.out.println("=== BFH Qualifier Startup ===");

        // 1) Call generateWebhook (POST)
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, String> requestBody = Map.of(
                "name", name,
                "regNo", regNo,
                "email", email
        );
        HttpEntity<Map<String, String>> request = new HttpEntity<>(requestBody, headers);

        ResponseEntity<Map> response = restTemplate.postForEntity(registerUrl, request, Map.class);

        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            System.err.println("Registration failed: " + response.getStatusCode());
            System.err.println("Body: " + response.getBody());
            return;
        }

        Map<String, Object> resp = response.getBody();
        String webhookUrl = (String) resp.get("webhook");
        String accessToken = (String) resp.get("accessToken");

        if (webhookUrl == null || accessToken == null) {
            System.err.println("Missing webhook or accessToken in response: " + resp);
            return;
        }

        System.out.println("Got webhook: " + webhookUrl);
        System.out.println("Got accessToken (first 8 chars): " + accessToken.substring(0, Math.min(8, accessToken.length())) + "...");

        // 2) Determine question file (your regNo ends with 95 -> question1.sql)
        // (keeps logic generic if you later change regNo)
        String digits = regNo.replaceAll("\\D+", "");
        int lastTwo = Integer.parseInt(digits.substring(Math.max(0, digits.length()-2)));
        String sqlPath = (lastTwo % 2 == 1) ? "sql/question1.sql" : "sql/question2.sql";

        // 3) Load SQL from resources
        ClassPathResource sqlResource = new ClassPathResource(sqlPath);
        if (!sqlResource.exists()) {
            System.err.println("SQL file not found: " + sqlPath);
            return;
        }
        String finalQuery;
        try (InputStream is = sqlResource.getInputStream()) {
            finalQuery = new String(is.readAllBytes(), StandardCharsets.UTF_8).trim();
        }

        System.out.println("Final SQL loaded (" + sqlPath + "). Length: " + finalQuery.length());

        // 4) Submit finalQuery to webhook with Authorization header = accessToken (no "Bearer ")
        HttpHeaders submitHeaders = new HttpHeaders();
        submitHeaders.setContentType(MediaType.APPLICATION_JSON);
        submitHeaders.set("Authorization", accessToken); // per spec: Authorization: <accessToken>

        Map<String, String> submitBody = Map.of("finalQuery", finalQuery);
        HttpEntity<Map<String, String>> submitReq = new HttpEntity<>(submitBody, submitHeaders);

        ResponseEntity<String> submitResp = restTemplate.postForEntity(webhookUrl, submitReq, String.class);
        System.out.println("Submission status: " + submitResp.getStatusCode());
        System.out.println("Submission response body: " + submitResp.getBody());

        // Done - exit so process ends (optional)
        System.exit(0);
    }
}
