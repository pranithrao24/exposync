package com.exposync.customrequest;

import com.exposync.customrequest.CustomRequestModels.CustomExposureRequest;
import com.exposync.customrequest.CustomRequestModels.CustomRequestFilters;
import com.exposync.customrequest.CustomRequestModels.CustomRequestPage;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/admin")
@Profile("mysql & !provision-admin")
public class AdminCustomRequestController {
    private final CustomRequestOperations customRequests;

    public AdminCustomRequestController(CustomRequestOperations customRequests) {
        this.customRequests = customRequests;
    }

    @GetMapping("/custom-requests")
    ResponseEntity<CustomRequestPage> listRequests(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "") @Size(max = 32) String industryId,
            @RequestParam(defaultValue = "") @Size(max = 32) String collegeId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.listAdminRequests(actor(principal),
                        new CustomRequestFilters(search, exposureType, status, industryId, collegeId, page, size)));
    }

    @GetMapping("/custom-requests/{requestId}")
    ResponseEntity<CustomExposureRequest> getRequest(
            @PathVariable @Positive long requestId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(customRequests.getAdminRequest(actor(principal), requestId));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
