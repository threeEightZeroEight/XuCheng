package com.xucheng.stream;

import com.xucheng.application.TaskQueryService;
import com.xucheng.application.dto.TaskPage;
import com.xucheng.domain.TaskRecord;
import com.xucheng.support.JsonSupport;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Pushes tenant-scoped task snapshots to subscribed SSE clients. A snapshot is sent immediately on
 * subscribe and refreshed on an interval, giving the console near real-time updates without the
 * client polling. (A production upgrade would push deltas from a status-change event bus.)
 */
@Component
public class TaskEventBroadcaster {

    private static final long TIMEOUT_MILLIS = TimeUnit.HOURS.toMillis(1);

    private final TaskQueryService queryService;
    private final JsonSupport json;
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();

    public TaskEventBroadcaster(TaskQueryService queryService, JsonSupport json) {
        this.queryService = queryService;
        this.json = json;
    }

    private record Subscriber(SseEmitter emitter, String tenant) {
    }

    public SseEmitter subscribe(String tenant) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MILLIS);
        Subscriber subscriber = new Subscriber(emitter, tenant);
        subscribers.add(subscriber);
        Runnable remove = () -> subscribers.remove(subscriber);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> subscribers.remove(subscriber));
        sendSnapshot(subscriber);
        return emitter;
    }

    @Scheduled(fixedRateString = "${xucheng.stream.push-interval:2000}")
    public void pushToAll() {
        for (Subscriber subscriber : subscribers) {
            sendSnapshot(subscriber);
        }
    }

    public int subscriberCount() {
        return subscribers.size();
    }

    private void sendSnapshot(Subscriber subscriber) {
        try {
            TaskPage page = queryService.list(subscriber.tenant(), null, null, 50);
            List<Map<String, Object>> items = new ArrayList<>();
            for (TaskRecord task : page.items()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("taskId", task.id());
                item.put("taskType", task.taskType());
                item.put("status", task.status().name());
                item.put("attemptCount", task.attemptCount());
                item.put("maxAttempts", task.maxAttempts());
                item.put("progress", json.parse(task.progressJson()));
                item.put("createdAt", task.createdAt());
                items.add(item);
            }
            subscriber.emitter().send(SseEmitter.event().name("tasks").data(json.toJson(items)));
        } catch (Exception e) {
            subscribers.remove(subscriber);
        }
    }
}