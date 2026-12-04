package com.atirath.trading.modules.auth.service.gateway;

import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.time.Year;

@Slf4j
@Service
public class EmailService {

    @Autowired(required = false)
    private JavaMailSender mailSender;

    @Value("${spring.mail.username:noreply@atirathgroup.com}")
    private String fromEmail;

    public boolean sendEmailOtp(String toEmail, String otpCode, String purpose) {
        if ("PASSWORD_RESET".equalsIgnoreCase(purpose)) {
            return sendPasswordResetOtpEmail(toEmail, otpCode);
        }

        log.info("=================================================================");
        log.info("📧 [EMAIL GATEWAY] Sending OTP to: {}", toEmail);
        log.info("👉 OTP CODE: [{}] for {}", otpCode, purpose);
        log.info("=================================================================");

        if (mailSender != null) {
            try {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(fromEmail);
                message.setTo(toEmail);
                message.setSubject("Atirath Trading Platform - Your Verification OTP: " + otpCode);
                message.setText("Dear User,\n\nYour verification OTP for " + purpose + " is: " + otpCode
                        + "\n\nThis code will expire in 60 seconds. Do not share this OTP with anyone.\n\nRegards,\nAtirath Security Team");
                mailSender.send(message);
                log.info("✅ Email successfully dispatched via SMTP gateway to {}", toEmail);
                return true;
            } catch (Exception e) {
                log.warn("⚠️ SMTP server not reachable ({}), OTP was logged to console.", e.getMessage());
            }
        }
        return true;
    }

    public boolean sendPasswordResetOtpEmail(String toEmail, String otpCode) {
        log.info("=================================================================");
        log.info("📧 [PASSWORD RESET OTP] Preparing to send reset OTP email to: {}", toEmail);
        log.info("🔑 Reset OTP: {}", otpCode);
        log.info("=================================================================");

        if (mailSender != null) {
            try {
                MimeMessage mimeMessage = mailSender.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");
                helper.setFrom(fromEmail);
                helper.setTo(toEmail);
                helper.setSubject("Atirath Trading Platform - Password Reset OTP: " + otpCode);

                String html = "<div style=\"font-family: 'Segoe UI', Tahoma, Geneva, Verdana, sans-serif; max-width: 600px; margin: 0 auto; padding: 28px; border: 1px solid #e2e8f0; border-radius: 12px; background-color: #ffffff;\">"
                        + "<div style=\"text-align: center; margin-bottom: 24px;\">"
                        + "<h2 style=\"color: #0b2265; margin: 0; font-size: 24px; font-weight: 800; letter-spacing: 0.5px;\">ATIRATH GROUP</h2>"
                        + "<p style=\"color: #64748b; font-size: 13px; margin: 4px 0 0 0;\">Invest. Grow. Together.</p>"
                        + "</div>"
                        + "<div style=\"border-bottom: 2px solid #f1f5f9; margin-bottom: 20px;\"></div>"
                        + "<h3 style=\"color: #1e293b; font-size: 18px; margin-top: 0;\">Password Reset Verification OTP</h3>"
                        + "<p style=\"color: #475569; font-size: 14px; line-height: 1.6;\">We received a request to reset your password for your Atirath Trading account. Use the 6-digit One-Time Password (OTP) below to complete your password reset:</p>"
                        + "<div style=\"background-color: #f8fafc; padding: 18px; border-radius: 8px; margin: 24px 0; border: 1px solid #e2e8f0; text-align: center;\">"
                        + "<span style=\"color: #64748b; font-size: 12px; font-weight: 600; display: block; margin-bottom: 6px;\">Your Password Reset OTP</span>"
                        + "<code style=\"color: #0b2265; font-size: 28px; font-weight: bold; letter-spacing: 6px;\">" + otpCode + "</code>"
                        + "</div>"
                        + "<p style=\"color: #94a3b8; font-size: 12px; line-height: 1.5;\">⚠️ This OTP will expire in <strong>60 seconds</strong>. Do not share this code with anyone. If you did not request this password reset, please ignore this email or contact support.</p>"
                        + "<hr style=\"border: none; border-top: 1px solid #f1f5f9; margin: 24px 0;\" />"
                        + "<p style=\"color: #94a3b8; font-size: 11px; text-align: center; margin: 0;\">© " + Year.now().getValue() + " Atirath Trading Platform. All rights reserved.</p>"
                        + "</div>";

                helper.setText(html, true);
                mailSender.send(mimeMessage);
                log.info("✅ Password reset OTP email successfully dispatched via SMTP to {}", toEmail);
                return true;
            } catch (Exception e) {
                log.warn("⚠️ SMTP server dispatch failed ({}). Ensure SMTP credentials are configured.", e.getMessage());
            }
        } else {
            log.warn("⚠️ JavaMailSender is not initialized. Please verify spring.mail configuration.");
        }
        return true;
    }
}
