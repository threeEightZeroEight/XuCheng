package com.xucheng.handler;

import com.xucheng.application.exception.InvalidTaskRequestException;
import com.xucheng.domain.TaskHandler;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class TaskHandlerRegistry {

    private final Map<String, TaskHandler> handlers;

    public TaskHandlerRegistry(List<TaskHandler> taskHandlers) {
        Map<String, TaskHandler> map = new LinkedHashMap<>();
        for (TaskHandler handler : taskHandlers) {
            map.put(handler.taskType(), handler);
        }
        this.handlers = Map.copyOf(map);
    }

    public TaskHandler require(String taskType) {
        TaskHandler handler = handlers.get(taskType);
        if (handler == null) {
            throw new InvalidTaskRequestException("Unknown taskType: " + taskType);
        }
        return handler;
    }

    public Optional<TaskHandler> find(String taskType) {
        return Optional.ofNullable(handlers.get(taskType));
    }

    public Set<String> taskTypes() {
        return handlers.keySet();
    }
}