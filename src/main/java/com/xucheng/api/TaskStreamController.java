package com.xucheng.api;

import com.xucheng.security.TenantContext;
import com.xucheng.stream.TaskEventBroadcaster;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class TaskStreamController {

    private final TaskEventBroadcaster broadcaster;

    public TaskStreamController(TaskEventBroadcaster broadcaster) {
        this.broadcaster = broadcaster;
    }

    @GetMapping(value = "/api/v1/tasks/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return broadcaster.subscribe(TenantContext.current());
    }
}