package com.exposync.auth;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/portals")
@Profile("mysql & !provision-admin")
public class PortalController {
    @GetMapping({"/student", "/college", "/industry", "/admin"})
    Map<String, String> access() {
        return Map.of("status", "AUTHORIZED");
    }
}
