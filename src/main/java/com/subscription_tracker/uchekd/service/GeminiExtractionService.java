package com.subscription_tracker.uchekd.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.subscription_tracker.uchekd.dto.ExtractedSubscription;
import com.subscription_tracker.uchekd.dto.GeminiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Service
public class GeminiExtractionService {

    @Value("${google.gemini-api-key}")
    private String apiKey;

    private static final String MODEL = "gemini-3.5-flash";

    private final RestClient restClient = RestClient.create();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String PROMPT_TEMPLATE = """
            You are looking at a single email that may or may not be a subscription billing notice.
            Decide if it represents a recurring subscription charge — not a one-off purchase, not a bank statement, not spam.

            If a field cannot be determined: use null for numbers, "UNKNOWN" for billingCycle, false for booleans.
            isPriceChange should be true only if the email itself explicitly states or clearly implies the price increased from a stated previous amount.
            If isPriceChange is false, previousAmount MUST be null — do not populate it with any other number from the email.
            Do not infer a previousAmount from unrelated figures (fees, taxes, other line items) — only from an explicit "was X, now Y" statement.

            Email content:
            ---
            %s
            ---
            """;

    public ExtractedSubscription extract(String emailContent) {
        Map<String, Object> schema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "isSubscription", Map.of("type", "BOOLEAN"),
                        "merchantName", Map.of("type", "STRING"),
                        "amount", Map.of("type", "NUMBER"),
                        "currency", Map.of("type", "STRING"),
                        "billingCycle", Map.of("type", "STRING", "enum", List.of("WEEKLY", "MONTHLY", "QUARTERLY", "ANNUAL", "UNKNOWN")),
                        "isPriceChange", Map.of("type", "BOOLEAN"),
                        "previousAmount", Map.of("type", "NUMBER"),
                        "confidence", Map.of("type", "NUMBER")
                ),
                "required", List.of("isSubscription", "merchantName", "billingCycle", "isPriceChange", "confidence")
        );

        Map<String, Object> requestBody = Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", PROMPT_TEMPLATE.formatted(emailContent))))),
                "generationConfig", Map.of(
                        "responseMimeType", "application/json",
                        "responseSchema", schema
                )
        );

        GeminiResponse response = restClient.post()
                .uri("https://generativelanguage.googleapis.com/v1beta/models/" + MODEL + ":generateContent?key=" + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(requestBody)
                .retrieve()
                .body(GeminiResponse.class);

        if (response == null || response.candidates() == null || response.candidates().isEmpty()) {
            throw new IllegalStateException("Gemini returned no candidates");
        }

        String jsonText = response.candidates().get(0).content().parts().get(0).text();

        try {
            return objectMapper.readValue(jsonText, ExtractedSubscription.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse Gemini's JSON output: " + e.getMessage(), e);
        }
    }
}