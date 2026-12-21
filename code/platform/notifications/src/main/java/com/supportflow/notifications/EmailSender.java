package com.supportflow.notifications;

import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * The one place outgoing email goes through. Plain text for now.
 * Call it from an event listener, not inside a business transaction: SMTP is slow and can fail,
 * and the event registry retries the listener for you.
 */
@Service
public class EmailSender {

    private final JavaMailSender mail;
    private final NotificationProperties props;

    EmailSender(JavaMailSender mail, NotificationProperties props) {
        this.mail = mail;
        this.props = props;
    }

    // ponytail: plain text; add HTML templates (e.g. JTE) when emails need branding.
    public void send(String to, String subject, String body) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(props.from());
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        mail.send(message);
    }
}
