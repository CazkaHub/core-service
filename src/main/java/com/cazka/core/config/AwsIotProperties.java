package com.cazka.core.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "aws.iot")
public class AwsIotProperties {

    private String region = "ap-southeast-1";
    private String brokerEndpoint = "localhost.iot.ap-southeast-1.amazonaws.com";
    private int mqttPort = 8883;
    private String defaultPolicyName = "ChargeLocker-Device-Policy";
    private String rootCaPem = "";
    private String certificatePem = "";
    private String privateKeyPem = "";
    private String clientIdPrefix = "cazka-core-service-";
    private int connectTimeoutSeconds = 15;
    private int keepAliveIntervalSeconds = 30;
    private long connectionRetryDelayMs = 2000;
    private long healthCheckIntervalMs = 5000;
    private long listenerHeartbeatLogIntervalMs = 10000;
    private int maxInflight = 100;
    private long publishTimeoutMs = 10000;
}
