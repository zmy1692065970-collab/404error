package com.campus.trade.api;

import com.campus.trade.service.HandoverEvidence;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/orders/{id}/evidence")
public class HandoverEvidenceController {
    private final HandoverEvidence evidence;
    public HandoverEvidenceController(HandoverEvidence evidence) { this.evidence = evidence; }

    @PostMapping(consumes = "multipart/form-data")
    public ApiResponse<?> upload(@PathVariable String id, @RequestParam MultipartFile file, Authentication actor) {
        return ApiResponse.ok(Map.of("id", evidence.upload(id, actor.getName(), file)));
    }

    @GetMapping
    public ApiResponse<?> list(@PathVariable String id, Authentication actor) {
        boolean staff = actor.getAuthorities().stream().anyMatch(grant ->
                grant.getAuthority().equals("ROLE_ADMIN") || grant.getAuthority().equals("ROLE_AUDITOR"));
        return ApiResponse.ok(evidence.links(id, actor.getName(), staff));
    }
}
