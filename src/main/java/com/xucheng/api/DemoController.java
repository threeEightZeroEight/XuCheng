package com.xucheng.api;

import com.xucheng.application.DemoService;
import com.xucheng.domain.TaskRecord;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local-only convenience endpoints for the demo. Not registered outside the {@code local} profile.
 */
@RestController
@RequestMapping("/api/v1/demo")
@Profile("local")
public class DemoController {

    private final DemoService demoService;

    public DemoController(DemoService demoService) {
        this.demoService = demoService;
    }

    @PostMapping("/tasks/{taskId}/expire-lease")
    public Map<String, Object> expireLease(@PathVariable String taskId) {
        TaskRecord task = demoService.forceExpireLease(taskId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("taskId", task.id());
        body.put("status", task.status().name());
        body.put("leaseOwner", task.leaseOwner());
        body.put("leaseExpiresAt", task.leaseExpiresAt());
        body.put("message", "Lease expired; recovery scheduler will reschedule the task shortly.");
        return body;
    }
}