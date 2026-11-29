package com.cazka.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cazka")
public class CoreProperties {

    private Security security = new Security();
    private Core core = new Core();

    public Security getSecurity() {
        return security;
    }

    public void setSecurity(Security security) {
        this.security = security;
    }

    public Core getCore() {
        return core;
    }

    public void setCore(Core core) {
        this.core = core;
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

        private String publicKey;
        private String issuer = "cazka-auth-service";

        public String getPublicKey() {
            return publicKey;
        }

        public void setPublicKey(String publicKey) {
            this.publicKey = publicKey;
        }

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }
    }

    public static class Core {

        private String deviceRegistryBaseUrl = "http://localhost:8082";
        private String sessionServiceBaseUrl = "http://localhost:8087";
        private String billingServiceBaseUrl = "http://localhost:8084";
        private String cardServiceBaseUrl = "http://localhost:8085";
        private String telemetryServiceBaseUrl = "http://localhost:8088";
        private String analyticsServiceBaseUrl = "http://localhost:8089";
        private int httpConnectTimeoutMs = 2000;
        private int httpReadTimeoutMs = 5000;
        private boolean analyticsIngestEnabled = true;
        private String mqttTransportMode = "stub";

        public String getDeviceRegistryBaseUrl() {
            return deviceRegistryBaseUrl;
        }

        public void setDeviceRegistryBaseUrl(String deviceRegistryBaseUrl) {
            this.deviceRegistryBaseUrl = deviceRegistryBaseUrl;
        }

        public String getSessionServiceBaseUrl() {
            return sessionServiceBaseUrl;
        }

        public void setSessionServiceBaseUrl(String sessionServiceBaseUrl) {
            this.sessionServiceBaseUrl = sessionServiceBaseUrl;
        }

        public String getBillingServiceBaseUrl() {
            return billingServiceBaseUrl;
        }

        public void setBillingServiceBaseUrl(String billingServiceBaseUrl) {
            this.billingServiceBaseUrl = billingServiceBaseUrl;
        }

        public String getCardServiceBaseUrl() {
            return cardServiceBaseUrl;
        }

        public void setCardServiceBaseUrl(String cardServiceBaseUrl) {
            this.cardServiceBaseUrl = cardServiceBaseUrl;
        }

        public String getTelemetryServiceBaseUrl() {
            return telemetryServiceBaseUrl;
        }

        public void setTelemetryServiceBaseUrl(String telemetryServiceBaseUrl) {
            this.telemetryServiceBaseUrl = telemetryServiceBaseUrl;
        }

        public String getAnalyticsServiceBaseUrl() {
            return analyticsServiceBaseUrl;
        }

        public void setAnalyticsServiceBaseUrl(String analyticsServiceBaseUrl) {
            this.analyticsServiceBaseUrl = analyticsServiceBaseUrl;
        }

        public int getHttpConnectTimeoutMs() {
            return httpConnectTimeoutMs;
        }

        public void setHttpConnectTimeoutMs(int httpConnectTimeoutMs) {
            this.httpConnectTimeoutMs = httpConnectTimeoutMs;
        }

        public int getHttpReadTimeoutMs() {
            return httpReadTimeoutMs;
        }

        public void setHttpReadTimeoutMs(int httpReadTimeoutMs) {
            this.httpReadTimeoutMs = httpReadTimeoutMs;
        }

        public boolean isAnalyticsIngestEnabled() {
            return analyticsIngestEnabled;
        }

        public void setAnalyticsIngestEnabled(boolean analyticsIngestEnabled) {
            this.analyticsIngestEnabled = analyticsIngestEnabled;
        }

        public String getMqttTransportMode() {
            return mqttTransportMode;
        }

        public void setMqttTransportMode(String mqttTransportMode) {
            this.mqttTransportMode = mqttTransportMode;
        }
    }
}
