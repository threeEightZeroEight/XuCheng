package com.xucheng.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xucheng.application.TaskQueryService;
import com.xucheng.application.dto.TaskPage;
import com.xucheng.support.JsonSupport;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class TaskEventBroadcasterTest {

    @Test
    void tracksSubscribersAndPushesWithoutError() {
        TaskQueryService queryService = Mockito.mock(TaskQueryService.class);
        Mockito.when(queryService.list(Mockito.anyString(), Mockito.any(), Mockito.any(), Mockito.anyInt()))
                .thenReturn(new TaskPage(List.of(), null));
        TaskEventBroadcaster broadcaster = new TaskEventBroadcaster(queryService,
                new JsonSupport(new ObjectMapper()));

        SseEmitter emitter = broadcaster.subscribe("tenant-a");
        assertEquals(1, broadcaster.subscriberCount());

        broadcaster.pushToAll();
        assertEquals(1, broadcaster.subscriberCount());
        emitter.complete();
    }
}