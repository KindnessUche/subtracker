package com.subscription_tracker.uchekd.controller;

import com.subscription_tracker.uchekd.dto.ReviewQueueItemResponse;
import com.subscription_tracker.uchekd.model.ReviewQueueItem;
import com.subscription_tracker.uchekd.model.Subscription;
import com.subscription_tracker.uchekd.model.User;
import com.subscription_tracker.uchekd.repository.ReviewQueueItemRepository;
import com.subscription_tracker.uchekd.repository.SubscriptionRepository;
import com.subscription_tracker.uchekd.repository.UserRepository;
import com.subscription_tracker.uchekd.service.ReviewQueueService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/review-queue")
public class ReviewQueueController {

    @Autowired private UserRepository userRepository;
    @Autowired private ReviewQueueItemRepository reviewQueueItemRepository;
    @Autowired private SubscriptionRepository subscriptionRepository;
    @Autowired private ReviewQueueService reviewQueueService;

    @PostMapping("/sync")
    public ResponseEntity<?> sync(@AuthenticationPrincipal UserDetails userDetails) {
        User user = userRepository.findByEmail(userDetails.getUsername()).orElseThrow();
        try {
            int queued = reviewQueueService.syncAndQueue(user);
            return ResponseEntity.ok(Map.of("queued", queued));
        } catch (Exception e) {
            return ResponseEntity.status(502).body(Map.of("error", "Sync failed: " + e.getMessage()));
        }
    }

    @GetMapping
    public ResponseEntity<?> list(@AuthenticationPrincipal UserDetails userDetails) {
        User user = userRepository.findByEmail(userDetails.getUsername()).orElseThrow();
        List<ReviewQueueItemResponse> items = reviewQueueItemRepository
                .findByUserAndStatusOrderByCreatedAtDesc(user, "PENDING")
                .stream()
                .map(this::toResponse)
                .toList();
        return ResponseEntity.ok(items);
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<?> approve(@AuthenticationPrincipal UserDetails userDetails, @PathVariable UUID id) {
        User user = userRepository.findByEmail(userDetails.getUsername()).orElseThrow();
        ReviewQueueItem item = reviewQueueItemRepository.findByIdAndUser(id, user).orElse(null);

        if (item == null) {
            return ResponseEntity.status(404).body(Map.of("error", "Not found"));
        }
        if (!"PENDING".equals(item.getStatus())) {
            return ResponseEntity.status(409).body(Map.of("error", "Already " + item.getStatus().toLowerCase()));
        }

        Subscription sub = new Subscription();
        sub.setUser(user);
        sub.setMerchantName(item.getMerchantName());
        sub.setAmount(item.getAmount());
        sub.setCurrency(item.getCurrency());
        sub.setBillingCycle(item.getBillingCycle());
        sub.setNextBillingDate(LocalDate.now().plusMonths(1));
        sub.setStatus("ACTIVE");
        sub.setIsTrial(false);
        sub.setCreatedAt(Instant.now());
        subscriptionRepository.save(sub);

        item.setStatus("APPROVED");
        reviewQueueItemRepository.save(item);

        return ResponseEntity.ok(toResponse(item));
    }

    @PostMapping("/{id}/dismiss")
    public ResponseEntity<?> dismiss(@AuthenticationPrincipal UserDetails userDetails, @PathVariable UUID id) {
        User user = userRepository.findByEmail(userDetails.getUsername()).orElseThrow();
        ReviewQueueItem item = reviewQueueItemRepository.findByIdAndUser(id, user).orElse(null);

        if (item == null) {
            return ResponseEntity.status(404).body(Map.of("error", "Not found"));
        }

        item.setStatus("DISMISSED");
        reviewQueueItemRepository.save(item);

        return ResponseEntity.ok(toResponse(item));
    }

    private ReviewQueueItemResponse toResponse(ReviewQueueItem item) {
        return new ReviewQueueItemResponse(
                item.getId(),
                item.getType(),
                item.getMerchantName(),
                item.getAmount(),
                item.getCurrency(),
                item.getBillingCycle(),
                item.getPreviousAmount(),
                item.getConfidenceScore(),
                item.getRawSnippet(),
                item.getStatus(),
                item.getCreatedAt()
        );
    }
}