package com.mub.myunfinishedbusiness.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;

    @Value("${app.password-reset.enabled:false}")
    private boolean passwordResetEnabled;

    @Value("${spring.mail.host:}")
    private String mailHost;

    @Value("${app.password-reset.from-email:}")
    private String fromEmail;

    public EmailService(@Autowired(required = false) JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    public boolean isPasswordResetConfigured() {
        return passwordResetEnabled
            && mailSender != null
            && StringUtils.hasText(mailHost)
            && StringUtils.hasText(fromEmail);
    }

    public void sendPasswordResetToken(String toEmail, String resetToken) {
        if (!isPasswordResetConfigured()) {
            throw new IllegalStateException("Password reset email delivery is not configured.");
        }

        SimpleMailMessage mailMessage = new SimpleMailMessage();
        mailMessage.setFrom(fromEmail.trim());
        mailMessage.setTo(toEmail);
        mailMessage.setSubject("LifeIndex — Password Reset Instructions");
        mailMessage.setText(
            "You requested a password reset for your LifeIndex account.\n\n"
                + "Use this one-time reset token within 15 minutes:\n\n"
                + resetToken
                + "\n\nIf you did not request this change, you can safely ignore this message."
        );

        mailSender.send(mailMessage);
        log.info("Dispatched password reset email.");
    }
}
