package com.gateflow;

import com.gateflow.config.GatewayConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(GatewayConfig.class)
public class GateFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(GateFlowApplication.class, args);
    }
}
