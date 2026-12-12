package com.finflow.notification.delivery;

import com.finflow.notification.entity.NotificationChannel;
import com.finflow.notification.entity.NotificationEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Delivers a notification through the configured adapter.
 *
 * <p>A WEBHOOK notification is POSTed as JSON when {@code NOTIFICATION_WEBHOOK_URL} is set. An EMAIL notification
 * is sent through Spring Mail when {@code NOTIFICATION_EMAIL_FROM} and {@code SPRING_MAIL_HOST} are set. Otherwise
 * the notification is logged as simulated, which keeps the local stack usable without a provider (rule 6).
 */
@Component
public class ConfigurableNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(ConfigurableNotificationSender.class);

    private final RestClient client;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String webhookUrl;
    private final String emailFrom;

    public ConfigurableNotificationSender(RestClient.Builder builder,
                                          ObjectProvider<JavaMailSender> mailSender,
                                          @Value("${finflow.notification.webhook-url:}") String webhookUrl,
                                          @Value("${finflow.notification.email-from:}") String emailFrom) {
        this.client = builder.build();
        this.mailSender = mailSender;
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.emailFrom = emailFrom == null ? "" : emailFrom.trim();
    }

    @Override
    public void send(NotificationEntity notification) {
        if (notification.getChannel() == NotificationChannel.WEBHOOK && !webhookUrl.isBlank()) {
            sendWebhook(notification);
            return;
        }
        if (notification.getChannel() == NotificationChannel.EMAIL && !emailFrom.isBlank()) {
            JavaMailSender sender = mailSender.getIfAvailable();
            if (sender != null) {
                sendEmail(sender, notification, emailFrom);
                return;
            }
        }
        log.info("Simulated {} notification {} to {}: [{}] {}",
                notification.getChannel(),
                notification.getId(),
                notification.getRecipient(),
                notification.getSubject(),
                notification.getBody().replace('\n', ' ').trim());
    }

    private void sendWebhook(NotificationEntity notification) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("notificationId", notification.getId());
        body.put("eventId", notification.getEventId());
        body.put("channel", notification.getChannel().name());
        body.put("recipient", notification.getRecipient());
        body.put("subject", notification.getSubject());
        body.put("body", notification.getBody());
        client.post()
                .uri(webhookUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    private static void sendEmail(JavaMailSender sender, NotificationEntity notification, String emailFrom) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(emailFrom);
        message.setTo(notification.getRecipient());
        message.setSubject(notification.getSubject());
        message.setText(notification.getBody());
        sender.send(message);
    }
}
