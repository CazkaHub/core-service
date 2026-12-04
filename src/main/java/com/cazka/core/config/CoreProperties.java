package com.cazka.core.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "cazka")
public class CoreProperties {

    private Security security = new Security();
    private Core core = new Core();

    @Getter
    @Setter
    public static class Security {

        private Jwt jwt = new Jwt();
    }

    @Getter
    @Setter
    public static class Jwt {

        private String publicKey;
        private String issuer = "cazka-auth-service";
    }

    @Getter
    @Setter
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
        private boolean mqttEnabled = true;
        private String mqttTransportMode = "aws-iot";
    }
}
