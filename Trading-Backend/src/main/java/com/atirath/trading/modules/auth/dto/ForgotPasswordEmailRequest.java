package com.atirath.trading.modules.auth.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ForgotPasswordEmailRequest {

    @Schema(description = "Registered email address or mobile number to receive password reset OTP", example = "sairam.v@atirathgroup.com")
    private String identifier;

    @Schema(description = "Registered email or mobile number (alias for identifier)", example = "sairam.v@atirathgroup.com")
    private String email;

    @Schema(description = "Registered mobile number (alias for identifier)", example = "9876543210")
    private String mobileNumber;

    @Schema(description = "Target email or mobile number (alias for identifier)", example = "sairam.v@atirathgroup.com")
    private String target;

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
}
