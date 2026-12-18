package com.linkpulse.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Strongly typed application settings (prefix {@code linkpulse}).
 * Defaults mirror {@code application.yml} so unit tests can instantiate the class directly.
 */
@ConfigurationProperties(prefix = "linkpulse")
public class AppProperties {

    private String baseUrl = "http://localhost:8080";
    private Security security = new Security();
    private Cache cache = new Cache();
    private RateLimit rateLimit = new RateLimit();
    private Analytics analytics = new Analytics();
    private BootstrapAdmin bootstrapAdmin = new BootstrapAdmin();

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Security getSecurity() {
        return security;
    }

    public void setSecurity(Security security) {
        this.security = security;
    }

    public Cache getCache() {
        return cache;
    }

    public void setCache(Cache cache) {
        this.cache = cache;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimit rateLimit) {
        this.rateLimit = rateLimit;
    }

    public Analytics getAnalytics() {
        return analytics;
    }

    public void setAnalytics(Analytics analytics) {
        this.analytics = analytics;
    }

    public BootstrapAdmin getBootstrapAdmin() {
        return bootstrapAdmin;
    }

    public void setBootstrapAdmin(BootstrapAdmin bootstrapAdmin) {
        this.bootstrapAdmin = bootstrapAdmin;
    }

    public static class Security {
        private Jwt jwt = new Jwt();

        public Jwt getJwt() {
            return jwt;
        }

        public void setJwt(Jwt jwt) {
            this.jwt = jwt;
        }
    }

    public static class Jwt {
        private String secret = "change-me-in-production-linkpulse-dev-secret-key-0123456789";
        private String issuer = "linkpulse";
        private Duration accessTtl = Duration.ofMinutes(15);
        private Duration refreshTtl = Duration.ofDays(7);

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public Duration getAccessTtl() {
            return accessTtl;
        }

        public void setAccessTtl(Duration accessTtl) {
            this.accessTtl = accessTtl;
        }

        public Duration getRefreshTtl() {
            return refreshTtl;
        }

        public void setRefreshTtl(Duration refreshTtl) {
            this.refreshTtl = refreshTtl;
        }
    }

    public static class Cache {
        private RedirectCache redirect = new RedirectCache();
        private AnalyticsCache analytics = new AnalyticsCache();

        public RedirectCache getRedirect() {
            return redirect;
        }

        public void setRedirect(RedirectCache redirect) {
            this.redirect = redirect;
        }

        public AnalyticsCache getAnalytics() {
            return analytics;
        }

        public void setAnalytics(AnalyticsCache analytics) {
            this.analytics = analytics;
        }
    }

    public static class RedirectCache {
        private boolean enabled = true;
        private Duration ttl = Duration.ofMinutes(30);
        private Duration jitter = Duration.ofMinutes(5);
        private Duration negativeTtl = Duration.ofSeconds(30);
        private Duration inactiveTtl = Duration.ofMinutes(2);
        private Duration lockTtl = Duration.ofSeconds(3);
        private int lockWaitAttempts = 12;
        private long lockWaitIntervalMs = 25;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Duration getTtl() {
            return ttl;
        }

        public void setTtl(Duration ttl) {
            this.ttl = ttl;
        }

        public Duration getJitter() {
            return jitter;
        }

        public void setJitter(Duration jitter) {
            this.jitter = jitter;
        }

        public Duration getNegativeTtl() {
            return negativeTtl;
        }

        public void setNegativeTtl(Duration negativeTtl) {
            this.negativeTtl = negativeTtl;
        }

        public Duration getInactiveTtl() {
            return inactiveTtl;
        }

        public void setInactiveTtl(Duration inactiveTtl) {
            this.inactiveTtl = inactiveTtl;
        }

        public Duration getLockTtl() {
            return lockTtl;
        }

        public void setLockTtl(Duration lockTtl) {
            this.lockTtl = lockTtl;
        }

        public int getLockWaitAttempts() {
            return lockWaitAttempts;
        }

        public void setLockWaitAttempts(int lockWaitAttempts) {
            this.lockWaitAttempts = lockWaitAttempts;
        }

        public long getLockWaitIntervalMs() {
            return lockWaitIntervalMs;
        }

        public void setLockWaitIntervalMs(long lockWaitIntervalMs) {
            this.lockWaitIntervalMs = lockWaitIntervalMs;
        }
    }

    public static class AnalyticsCache {
        private Duration ttl = Duration.ofSeconds(60);
        private Duration versionTtl = Duration.ofDays(30);

        public Duration getTtl() {
            return ttl;
        }

        public void setTtl(Duration ttl) {
            this.ttl = ttl;
        }

        public Duration getVersionTtl() {
            return versionTtl;
        }

        public void setVersionTtl(Duration versionTtl) {
            this.versionTtl = versionTtl;
        }
    }

    public static class RateLimit {
        private UrlCreate urlCreate = new UrlCreate();

        public UrlCreate getUrlCreate() {
            return urlCreate;
        }

        public void setUrlCreate(UrlCreate urlCreate) {
            this.urlCreate = urlCreate;
        }
    }

    public static class UrlCreate {
        private boolean enabled = true;
        private int capacity = 20;
        private double refillPerMinute = 20;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        public double getRefillPerMinute() {
            return refillPerMinute;
        }

        public void setRefillPerMinute(double refillPerMinute) {
            this.refillPerMinute = refillPerMinute;
        }
    }

    public static class Analytics {
        private Async async = new Async();

        public Async getAsync() {
            return async;
        }

        public void setAsync(Async async) {
            this.async = async;
        }
    }

    public static class Async {
        private boolean enabled = true;
        private int corePoolSize = 2;
        private int maxPoolSize = 4;
        private int queueCapacity = 5000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getCorePoolSize() {
            return corePoolSize;
        }

        public void setCorePoolSize(int corePoolSize) {
            this.corePoolSize = corePoolSize;
        }

        public int getMaxPoolSize() {
            return maxPoolSize;
        }

        public void setMaxPoolSize(int maxPoolSize) {
            this.maxPoolSize = maxPoolSize;
        }

        public int getQueueCapacity() {
            return queueCapacity;
        }

        public void setQueueCapacity(int queueCapacity) {
            this.queueCapacity = queueCapacity;
        }
    }

    public static class BootstrapAdmin {
        private String email = "";
        private String password = "";

        public String getEmail() {
            return email;
        }

        public void setEmail(String email) {
            this.email = email;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }
}
