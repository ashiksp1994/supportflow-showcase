package com.supportflow.approvals;

import com.supportflow.tenancy.TenancyAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.annotation.ComponentScan;

@AutoConfiguration(after = TenancyAutoConfiguration.class)
@AutoConfigurationPackage
@ComponentScan
public class ApprovalsAutoConfiguration {
}
