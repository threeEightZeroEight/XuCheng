package com.xucheng.config;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "xucheng")
public class XuchengProperties {

    private final Worker worker = new Worker();
    private final Retry retry = new Retry();
    private final Task task = new Task();
    private final Demo demo = new Demo();
    private final Report report = new Report();
    private final Storage storage = new Storage();
    private final Auth auth = new Auth();
    private final Cors cors = new Cors();

    public Worker getWorker() {
        return worker;
    }

    public Retry getRetry() {
        return retry;
    }

    public Task getTask() {
        return task;
    }

    public Demo getDemo() {
        return demo;
    }

    public Report getReport() {
        return report;
    }

    public Storage getStorage() {
        return storage;
    }

    public Auth getAuth() {
        return auth;
    }

    public Cors getCors() {
        return cors;
    }

    @PostConstruct
    void validate() {
        if (worker.getConcurrency() < 1) {
            throw new IllegalStateException("xucheng.worker.concurrency must be >= 1");
        }
        if (worker.getBatchSize() < 1) {
            throw new IllegalStateException("xucheng.worker.batch-size must be >= 1");
        }
        if (!worker.getHeartbeatInterval().multipliedBy(2).minus(worker.getLeaseDuration()).isNegative()) {
            throw new IllegalStateException(
                    "xucheng.worker.heartbeat-interval must be well below xucheng.worker.lease-duration");
        }
        if (retry.getBaseDelay().isNegative() || retry.getMaxDelay().compareTo(retry.getBaseDelay()) < 0) {
            throw new IllegalStateException("retry delays are inconsistent");
        }
        if (task.getMaxPayloadBytes() < 1) {
            throw new IllegalStateException("xucheng.task.max-payload-bytes must be >= 1");
        }
        ensureHttpUrl("xucheng.demo.webhook.url", demo.getWebhook().getUrl());
        ensureHttpUrl("xucheng.report.openai.base-url", report.getOpenai().getBaseUrl());
    }

    private void ensureHttpUrl(String name, String url) {
        if (url != null && !url.isBlank() && !(url.startsWith("http://") || url.startsWith("https://"))) {
            throw new IllegalStateException(name + " must be an http(s) URL");
        }
    }

    public static class Worker {
        private boolean enabled = true;
        private int concurrency = 4;
        private Duration pollInterval = Duration.ofMillis(500);
        private Duration leaseDuration = Duration.ofSeconds(30);
        private Duration heartbeatInterval = Duration.ofSeconds(5);
        private int batchSize = 4;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getConcurrency() {
            return concurrency;
        }

        public void setConcurrency(int concurrency) {
            this.concurrency = concurrency;
        }

        public Duration getPollInterval() {
            return pollInterval;
        }

        public void setPollInterval(Duration pollInterval) {
            this.pollInterval = pollInterval;
        }

        public Duration getLeaseDuration() {
            return leaseDuration;
        }

        public void setLeaseDuration(Duration leaseDuration) {
            this.leaseDuration = leaseDuration;
        }

        public Duration getHeartbeatInterval() {
            return heartbeatInterval;
        }

        public void setHeartbeatInterval(Duration heartbeatInterval) {
            this.heartbeatInterval = heartbeatInterval;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }
    }

    public static class Retry {
        private Duration baseDelay = Duration.ofSeconds(1);
        private Duration maxDelay = Duration.ofSeconds(60);
        private int defaultMaxAttempts = 3;
        private double jitterRatio = 0.2;

        public Duration getBaseDelay() {
            return baseDelay;
        }

        public void setBaseDelay(Duration baseDelay) {
            this.baseDelay = baseDelay;
        }

        public Duration getMaxDelay() {
            return maxDelay;
        }

        public void setMaxDelay(Duration maxDelay) {
            this.maxDelay = maxDelay;
        }

        public int getDefaultMaxAttempts() {
            return defaultMaxAttempts;
        }

        public void setDefaultMaxAttempts(int defaultMaxAttempts) {
            this.defaultMaxAttempts = defaultMaxAttempts;
        }

        public double getJitterRatio() {
            return jitterRatio;
        }

        public void setJitterRatio(double jitterRatio) {
            this.jitterRatio = jitterRatio;
        }
    }

    public static class Task {
        private int maxPayloadBytes = 65536;
        private Duration maxRuntime = Duration.ofMinutes(10);

        public int getMaxPayloadBytes() {
            return maxPayloadBytes;
        }

        public void setMaxPayloadBytes(int maxPayloadBytes) {
            this.maxPayloadBytes = maxPayloadBytes;
        }

        public Duration getMaxRuntime() {
            return maxRuntime;
        }

        public void setMaxRuntime(Duration maxRuntime) {
            this.maxRuntime = maxRuntime;
        }
    }

    public static class Demo {
        private boolean allowFaultInjection = false;
        private final Webhook webhook = new Webhook();

        public boolean isAllowFaultInjection() {
            return allowFaultInjection;
        }

        public void setAllowFaultInjection(boolean allowFaultInjection) {
            this.allowFaultInjection = allowFaultInjection;
        }

        public Webhook getWebhook() {
            return webhook;
        }
    }

    public static class Webhook {
        private String url = "";
        private String secret = "local-demo-secret";
        private int maxAttempts = 5;

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }
    }

    public static class Report {
        private String generator = "fake";
        private final OpenAi openai = new OpenAi();

        public String getGenerator() {
            return generator;
        }

        public void setGenerator(String generator) {
            this.generator = generator;
        }

        public OpenAi getOpenai() {
            return openai;
        }
    }

    public static class OpenAi {
        private String baseUrl = "https://api.openai.com/v1";
        private String apiKey = "";
        private String model = "gpt-4o-mini";
        private Duration timeout = Duration.ofSeconds(30);

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }
    }

    public static class Storage {
        private String root = "data/files";
        private long maxBytes = 26214400L;
        private List<String> allowedExtensions = new ArrayList<>(List.of("txt", "md", "markdown", "csv", "json", "log"));

        public String getRoot() {
            return root;
        }

        public void setRoot(String root) {
            this.root = root;
        }

        public long getMaxBytes() {
            return maxBytes;
        }

        public void setMaxBytes(long maxBytes) {
            this.maxBytes = maxBytes;
        }

        public List<String> getAllowedExtensions() {
            return allowedExtensions;
        }

        public void setAllowedExtensions(List<String> allowedExtensions) {
            this.allowedExtensions = allowedExtensions;
        }
    }

    public static class Auth {
        private boolean enabled = false;
        private int rateLimitPerSecond = 0;
        private String bootstrapApiKey = "";
        private String keyPepper = "";
        private String adminToken = "";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getRateLimitPerSecond() {
            return rateLimitPerSecond;
        }

        public void setRateLimitPerSecond(int rateLimitPerSecond) {
            this.rateLimitPerSecond = rateLimitPerSecond;
        }

        public String getBootstrapApiKey() {
            return bootstrapApiKey;
        }

        public void setBootstrapApiKey(String bootstrapApiKey) {
            this.bootstrapApiKey = bootstrapApiKey;
        }

        public String getKeyPepper() {
            return keyPepper;
        }

        public void setKeyPepper(String keyPepper) {
            this.keyPepper = keyPepper;
        }

        public String getAdminToken() {
            return adminToken;
        }

        public void setAdminToken(String adminToken) {
            this.adminToken = adminToken;
        }
    }

    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>();

        public List<String> getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(List<String> allowedOrigins) {
            this.allowedOrigins = allowedOrigins;
        }
    }
}