package com.cazka.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cazka.core.integration.device.AwsIotMqttDeviceMessagingAdapter;
import com.cazka.core.integration.device.DeviceMessagingPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
        properties = {
            "cazka.core.mqtt-enabled=true",
            "cazka.core.mqtt-transport-mode=stub",
            "aws.iot.connection-retry-delay-ms=60000"
        })
class AwsIotContextWiringTest {

    @Autowired private DeviceMessagingPort deviceMessagingPort;

    @DynamicPropertySource
    static void jwtProps(DynamicPropertyRegistry registry) {
        registry.add("cazka.security.jwt.public-key", TestJwtSupport::publicKeyPem);
    }

    @Test
    void awsIotMqttAdapterIsWiredWithoutCircularDependency() {
        assertThat(deviceMessagingPort).isInstanceOf(AwsIotMqttDeviceMessagingAdapter.class);
        assertThat(((AwsIotMqttDeviceMessagingAdapter) deviceMessagingPort).isRunning()).isTrue();
    }
}
