package com.supportflow.notifications;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** Needs spring.mail.host (and friends) set: Boot then provides the JavaMailSender this module uses. */
@AutoConfiguration(after = MailSenderAutoConfiguration.class)
@EnableConfigurationProperties(NotificationProperties.class)
@ComponentScan
public class NotificationsAutoConfiguration {
}
