package com.xucheng.security;

/**
 * Holds the tenant resolved for the current request. When API-key auth is disabled the filter
 * falls back to the {@code X-Tenant} header or {@link #DEFAULT}.
 */
public final class TenantContext {

    public static final String DEFAULT = "default";
    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(String tenantId) {
        HOLDER.set(tenantId);
    }

    public static String current() {
        String tenant = HOLDER.get();
        return tenant == null || tenant.isBlank() ? DEFAULT : tenant;
    }

    public static void clear() {
        HOLDER.remove();
    }
}