package com.supportflow.notifications;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("supportflow.notifications")
public record NotificationProperties(
        @DefaultValue("SupportFlow <no-reply@supportflow.local>") String from) {
}
