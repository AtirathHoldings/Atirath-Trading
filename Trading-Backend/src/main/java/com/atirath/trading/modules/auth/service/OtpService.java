package com.atirath.trading.modules.auth.service;

import com.atirath.trading.common.ApiException;
import com.atirath.trading.common.InvalidCredentialsException;
import com.atirath.trading.common.OtpChannel;
import com.atirath.trading.common.OtpPurpose;
import com.atirath.trading.config.AppProperties;
import com.atirath.trading.modules.auth.dto.OtpResponse;
import com.atirath.trading.modules.auth.dto.OtpSendRequest;
import com.atirath.trading.modules.auth.dto.OtpVerifyRequest;
import com.atirath.trading.modules.auth.repository.UserAccountRepository;
import com.atirath.trading.modules.auth.service.gateway.EmailService;
import com.atirath.trading.modules.auth.service.gateway.SmsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class OtpService {

    private final EmailService emailService;
    private final SmsService smsService;
    private final AppProperties appProperties;
    private final UserAccountRepository userAccountRepository;

    // Fast in-memory cache for OTP storage with TTL (Zero DB changes)
    private final Map<String, OtpRecord> otpStore = new ConcurrentHashMap<>();
    // Short-lived verified marker after OTP verification (used by web/mobile password reset)
    private final Map<String, VerifiedOtpRecord> verifiedStore = new ConcurrentHashMap<>();

    private record OtpRecord(String code, Instant expiresAt, OtpPurpose purpose, String sessionToken) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    private record VerifiedOtpRecord(String code, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    public OtpResponse sendOtp(OtpSendRequest request) {
        String target = request.getTarget().trim();

        if (request.getPurpose() == OtpPurpose.PASSWORD_RESET) {
            if (request.getChannel() == OtpChannel.EMAIL) {
                if (!userAccountRepository.existsByEmailIgnoreCase(target)) {
                    throw new InvalidCredentialsException("Invalid credentials");
                }
            } else {
                if (!userAccountRepository.existsByMobileNumber(target)) {
                    throw new InvalidCredentialsException("Invalid credentials");
                }
            }
        }

        long expirySeconds = (request.getChannel() == OtpChannel.EMAIL)
                ? appProperties.getOtp().getExpirationSeconds()
                : appProperties.getOtp().getMobileExpirationSeconds();

        // In dev mode, use configured defaultTestOtp (e.g. "123456") so web & mobile receive consistent OTPs
        boolean devMode = appProperties.getOtp().isDevModeEnabled();
        String configuredTestOtp = appProperties.getOtp().getDefaultTestOtp();
        String otpCode = (devMode && configuredTestOtp != null && !configuredTestOtp.isBlank())
                ? configuredTestOtp.trim()
                : String.valueOf(100000 + new SecureRandom().nextInt(900000));
        String sessionToken = UUID.randomUUID().toString();

        Instant expiresAt = Instant.now().plusSeconds(expirySeconds);
        String cacheKey = buildCacheKey(target, request.getPurpose());
        otpStore.put(cacheKey, new OtpRecord(otpCode, expiresAt, request.getPurpose(), sessionToken));

        // Dispatch via chosen Gateway
        if (request.getChannel() == OtpChannel.EMAIL) {
            emailService.sendEmailOtp(target, otpCode, request.getPurpose().name());
        } else {
            smsService.sendSmsOtp(target, otpCode, request.getPurpose().name());
        }

        String devOtp = appProperties.getOtp().isDevModeEnabled() ? otpCode : null;

        return OtpResponse.builder()
                .success(true)
                .message("OTP sent successfully to " + maskTarget(target))
                .expiresInSeconds(expirySeconds)
                .sessionToken(sessionToken)
                .devOtp(devOtp)
                .build();
    }

    public boolean verifyOtp(OtpVerifyRequest request) {
        String target = request.getTarget().trim();
        if (request.getPurpose() == OtpPurpose.PASSWORD_RESET
                && userAccountRepository.findByEmailOrMobile(target).isEmpty()) {
            throw new InvalidCredentialsException("Invalid credentials");
        }

        String cacheKey = buildCacheKey(target, request.getPurpose());
        String submittedCode = request.getOtpCode().trim();
        OtpRecord record = otpStore.get(cacheKey);

        // Universal test OTP support in dev mode
        if (isDevTestOtpMatch(submittedCode)) {
            otpStore.remove(cacheKey);
            verifiedStore.put(cacheKey, new VerifiedOtpRecord(submittedCode, Instant.now().plusSeconds(600)));
            return true;
        }

        if (record == null) {
            throw new ApiException("No active OTP found for " + maskTarget(target) + ". Please request a new code.");
        }

        if (record.isExpired()) {
            otpStore.remove(cacheKey);
            throw new ApiException("OTP has expired. Please request a new code.");
        }

        if (!record.code().equals(submittedCode)) {
            throw new ApiException("Invalid OTP code. Please enter the correct 6-digit code.");
        }

        // Successfully verified -> Invalidate OTP and record short-lived verified state
        otpStore.remove(cacheKey);
        verifiedStore.put(cacheKey, new VerifiedOtpRecord(record.code(), Instant.now().plusSeconds(600)));
        return true;
    }

    /**
     * Verifies an OTP directly (from otpStore or an already-verified otp/verify session) and consumes it immediately.
     */
    public void verifyAndConsumeOtp(String target, String otpCode, OtpPurpose purpose) {
        String trimmedTarget = target.trim();
        String cacheKey = buildCacheKey(trimmedTarget, purpose);
        String submittedCode = otpCode.trim();

        if (isDevTestOtpMatch(submittedCode)) {
            otpStore.remove(cacheKey);
            verifiedStore.remove(cacheKey);
            return;
        }

        OtpRecord record = otpStore.get(cacheKey);
        if (record != null) {
            if (record.isExpired()) {
                otpStore.remove(cacheKey);
                throw new ApiException("OTP has expired. Please request a new code.");
            }
            if (!record.code().equals(submittedCode)) {
                throw new ApiException("Invalid OTP code. Please enter the correct 6-digit code.");
            }
            otpStore.remove(cacheKey);
            verifiedStore.remove(cacheKey);
            return;
        }

        VerifiedOtpRecord verifiedRecord = verifiedStore.get(cacheKey);
        if (verifiedRecord != null) {
            if (verifiedRecord.isExpired()) {
                verifiedStore.remove(cacheKey);
                throw new ApiException("OTP verification has expired. Please request a new code.");
            }
            if (!verifiedRecord.code().equals(submittedCode)) {
                throw new ApiException("Invalid OTP code. Please enter the correct 6-digit code.");
            }
            verifiedStore.remove(cacheKey);
            return;
        }

        throw new ApiException("No active OTP found for " + maskTarget(trimmedTarget) + ". Please request a new code.");
    }

    /**
     * Verifies and consumes the one-time verified OTP state for sensitive follow-up actions (e.g. password reset).
     */
    public void consumeVerifiedOtp(String target, OtpPurpose purpose) {
        String cacheKey = buildCacheKey(target.trim(), purpose);
        VerifiedOtpRecord verified = verifiedStore.remove(cacheKey);
        if (verified == null || verified.isExpired()) {
            throw new ApiException("OTP verification is required or has expired. Please verify OTP first.");
        }
    }

    private boolean isDevTestOtpMatch(String submittedCode) {
        String configuredTestOtp = appProperties.getOtp().getDefaultTestOtp();
        return appProperties.getOtp().isDevModeEnabled()
                && configuredTestOtp != null && !configuredTestOtp.isBlank()
                && configuredTestOtp.trim().equals(submittedCode);
    }

    private String buildCacheKey(String target, OtpPurpose purpose) {
        return target.toLowerCase() + ":" + purpose.name();
    }

    private String maskTarget(String target) {
        if (target.contains("@")) {
            int atIndex = target.indexOf('@');
            if (atIndex <= 2) return target;
            return target.charAt(0) + "***" + target.substring(atIndex - 1);
        } else if (target.length() >= 6) {
            return "******" + target.substring(target.length() - 4);
        }
        return target;
    }
}
