package com.supportflow.aigateway;

import com.supportflow.tenancy.TenancyAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;

@AutoConfiguration(after = TenancyAutoConfiguration.class)
@AutoConfigurationPackage
@ComponentScan
@EnableConfigurationProperties(AiProperties.class)
public class AiGatewayAutoConfiguration {
}
