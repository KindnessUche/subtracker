package com.subscription_tracker.uchekd.service;

import com.subscription_tracker.uchekd.dto.ExtractedSubscription;
import com.subscription_tracker.uchekd.dto.GmailMessageSummary;
import com.subscription_tracker.uchekd.model.ReviewQueueItem;
import com.subscription_tracker.uchekd.model.User;
import com.subscription_tracker.uchekd.repository.ReviewQueueItemRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
public class ReviewQueueService {

    @Autowired private GmailSyncService gmailSyncService;
    @Autowired private GeminiExtractionService geminiExtractionService;
    @Autowired private ReviewQueueItemRepository reviewQueueItemRepository;

    private static final double MIN_CONFIDENCE = 0.5;

    public int syncAndQueue(User user) {
        List<GmailMessageSummary> candidates = gmailSyncService.searchBillingEmails(user);
        int queued = 0;

        for (GmailMessageSummary candidate : candidates) {
            if (reviewQueueItemRepository.existsByUserAndSourceMessageId(user, candidate.id())) {
                continue;
            }

            String body;
            try {
                body = gmailSyncService.getMessageBody(user, candidate.id());
            } catch (Exception e) {
                continue;
            }
            if (body.isBlank()) continue;

            ExtractedSubscription extracted;
            try {
                extracted = geminiExtractionService.extract(body);
            } catch (Exception e) {
                continue;
            }

            if (!extracted.isSubscription() || extracted.confidence() < MIN_CONFIDENCE) {
                continue;
            }

            ReviewQueueItem item = new ReviewQueueItem();
            item.setUser(user);
            item.setType(extracted.isPriceChange() ? "PRICE_CHANGE" : "NEW_SUBSCRIPTION");
            item.setMerchantName(extracted.merchantName() != null ? extracted.merchantName() : "Unknown");
            item.setAmount(extracted.amount() != null ? extracted.amount() : BigDecimal.ZERO);
            item.setCurrency(extracted.currency() != null && !extracted.currency().isBlank() ? extracted.currency() : "USD");
            item.setBillingCycle(extracted.billingCycle() != null ? extracted.billingCycle() : "UNKNOWN");
            item.setPreviousAmount(extracted.isPriceChange() ? extracted.previousAmount() : null);
            item.setConfidenceScore(extracted.confidence());
            item.setRawSnippet(candidate.snippet());
            item.setSourceMessageId(candidate.id());
            item.setStatus("PENDING");
            item.setCreatedAt(Instant.now());

            reviewQueueItemRepository.save(item);
            queued++;
        }

        return queued;
    }
}