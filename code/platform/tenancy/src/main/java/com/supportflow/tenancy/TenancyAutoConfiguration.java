package com.supportflow.tenancy;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.annotation.ComponentScan;

/**
 * Lets any Spring Boot app use this module by just adding the dependency.
 * {@code @AutoConfigurationPackage} adds this package to JPA entity/repository scanning without replacing the app's own.
 */
@AutoConfiguration
@AutoConfigurationPackage
@ComponentScan
public class TenancyAutoConfiguration {
}
