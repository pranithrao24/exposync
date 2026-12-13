package com.exposync.project;

import com.exposync.project.ProjectModels.Project;
import com.exposync.project.ProjectModels.ProjectFilters;
import com.exposync.project.ProjectModels.ProjectPage;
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
public class AdminProjectController {
    private final ProjectOperations projects;

    public AdminProjectController(ProjectOperations projects) {
        this.projects = projects;
    }

    @GetMapping("/projects")
    ResponseEntity<ProjectPage<Project>> listProjects(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "") @Size(max = 32) String industryId,
            @RequestParam(defaultValue = "") @Size(max = 32) String opportunityId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.listAdminProjects(actor(principal),
                        new ProjectFilters(search, exposureType, status, "", opportunityId, industryId, page, size)));
    }

    @GetMapping("/projects/{projectId}")
    ResponseEntity<Project> getProject(
            @PathVariable @Positive long projectId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(projects.getAdminProject(actor(principal), projectId));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
