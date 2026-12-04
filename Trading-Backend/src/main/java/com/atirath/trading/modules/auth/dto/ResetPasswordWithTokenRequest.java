package com.atirath.trading.modules.auth.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResetPasswordWithTokenRequest {

    @Schema(description = "Registered email address or mobile number", example = "sairam.v@atirathgroup.com")
    private String identifier;

    @Schema(description = "Registered email address (alias for identifier)", example = "sairam.v@atirathgroup.com")
    private String email;

    @Schema(description = "Registered mobile number (alias for identifier)", example = "9876543210")
    private String mobileNumber;

    @Schema(description = "Target email or mobile number (alias for identifier)", example = "sairam.v@atirathgroup.com")
    private String target;

    @Schema(description = "6-digit OTP received via email or SMS (optional if already verified via /otp/verify)", example = "123456")
    private String otp;

    @Schema(description = "6-digit OTP code (alias for otp)", example = "123456")
    private String otpCode;

    @Schema(description = "6-digit OTP (alias for otp)", example = "123456")
    private String token;

    @NotBlank(message = "New password is required")
    @Size(min = 8, max = 50, message = "Password must be between 8 and 50 characters")
    @Schema(description = "New password", example = "NewPassword@123")
    private String newPassword;

    @NotBlank(message = "Confirm password is required")
    @Schema(description = "Confirm new password", example = "NewPassword@123")
    private String confirmPassword;

    @JsonIgnore
    @AssertTrue(message = "Email or mobile number is required")
    public boolean isIdentifierProvided() {
        return resolveIdentifier() != null;
    }

    public String resolveIdentifier() {
        if (identifier != null && !identifier.isBlank()) return identifier.trim();
        if (email != null && !email.isBlank()) return email.trim();
        if (mobileNumber != null && !mobileNumber.isBlank()) return mobileNumber.trim();
        if (target != null && !target.isBlank()) return target.trim();
        return null;
    }

    public String resolveOtp() {
        if (otp != null && !otp.isBlank()) return otp.trim();
        if (otpCode != null && !otpCode.isBlank()) return otpCode.trim();
        if (token != null && !token.isBlank()) return token.trim();
        return null;
    }
}
