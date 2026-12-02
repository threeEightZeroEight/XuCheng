package com.xucheng.worker;

import java.net.InetAddress;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class WorkerIdentity {

    private final String workerId;

    public WorkerIdentity() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            host = "host";
        }
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        this.workerId = "worker-" + sanitize(host) + "-" + suffix;
    }

    public String id() {
        return workerId;
    }

    private static String sanitize(String value) {
        String cleaned = value.replaceAll("[^A-Za-z0-9-]", "-");
        return cleaned.length() > 24 ? cleaned.substring(0, 24) : cleaned;
    }
}