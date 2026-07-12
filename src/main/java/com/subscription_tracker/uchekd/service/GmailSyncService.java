package com.subscription_tracker.uchekd.service;

import com.subscription_tracker.uchekd.dto.*;
import com.subscription_tracker.uchekd.model.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

@Service
public class GmailSyncService {

    @Autowired private GmailTokenService gmailTokenService;

    private final RestClient restClient = RestClient.create();

    private static final String QUERY =
            "subject:(receipt OR invoice OR subscription OR payment OR billing OR renewal) newer_than:90d";

    public List<GmailMessageSummary> searchBillingEmails(User user) {
        String accessToken = gmailTokenService.getValidAccessToken(user);

        GmailListMessagesResponse listResponse = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .scheme("https").host("gmail.googleapis.com")
                        .path("/gmail/v1/users/me/messages")
                        .queryParam("q", QUERY)
                        .queryParam("maxResults", 15)
                        .build())
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(GmailListMessagesResponse.class);

        if (listResponse == null || listResponse.messages() == null) {
            return List.of();
        }

        List<GmailMessageSummary> summaries = new ArrayList<>();
        for (GmailMessageRef ref : listResponse.messages()) {
            GmailMessageDetail detail = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .scheme("https").host("gmail.googleapis.com")
                            .path("/gmail/v1/users/me/messages/" + ref.id())
                            .queryParam("format", "metadata")
                            .queryParam("metadataHeaders", "Subject")
                            .queryParam("metadataHeaders", "From")
                            .queryParam("metadataHeaders", "Date")
                            .build())
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(GmailMessageDetail.class);

            if (detail != null) {
                summaries.add(toSummary(detail));
            }
        }

        return summaries;
    }

    public String getMessageBody(User user, String messageId) {
        String accessToken = gmailTokenService.getValidAccessToken(user);

        GmailFullMessage message = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .scheme("https").host("gmail.googleapis.com")
                        .path("/gmail/v1/users/me/messages/" + messageId)
                        .queryParam("format", "full")
                        .build())
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(GmailFullMessage.class);

        if (message == null || message.payload() == null) {
            return "";
        }

        String plainText = findPart(message.payload(), "text/plain");
        if (plainText != null) return plainText;

        String htmlText = findPart(message.payload(), "text/html");
        if (htmlText != null) return stripHtml(htmlText);

        return "";
    }

    private String findPart(GmailFullPayload payload, String mimeType) {
        if (mimeType.equals(payload.mimeType()) && payload.body() != null && payload.body().data() != null) {
            return decodeBase64Url(payload.body().data());
        }
        if (payload.parts() != null) {
            for (GmailFullPayload part : payload.parts()) {
                String found = findPart(part, mimeType);
                if (found != null) return found;
            }
        }
        return null;
    }

    private String decodeBase64Url(String data) {
        byte[] decoded = Base64.getUrlDecoder().decode(data);
        return new String(decoded, StandardCharsets.UTF_8);
    }

    private String stripHtml(String html) {
        return html.replaceAll("<[^>]+>", " ").replaceAll("&nbsp;", " ").replaceAll("\\s+", " ").trim();
    }

    private GmailMessageSummary toSummary(GmailMessageDetail detail) {
        return new GmailMessageSummary(
                detail.id(),
                header(detail, "Subject"),
                header(detail, "From"),
                header(detail, "Date"),
                detail.snippet()
        );
    }

    private String header(GmailMessageDetail detail, String name) {
        if (detail.payload() == null || detail.payload().headers() == null) return null;
        return detail.payload().headers().stream()
                .filter(h -> h.name().equalsIgnoreCase(name))
                .map(GmailHeader::value)
                .findFirst()
                .orElse(null);
    }
}