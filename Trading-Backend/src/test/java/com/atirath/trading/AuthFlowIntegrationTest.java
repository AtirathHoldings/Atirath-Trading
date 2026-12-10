package com.atirath.trading;

import com.atirath.trading.common.AccountType;
import com.atirath.trading.common.ApiResponse;
import com.atirath.trading.common.OtpChannel;
import com.atirath.trading.common.OtpPurpose;
import com.atirath.trading.modules.auth.dto.*;
import com.atirath.trading.modules.auth.dto.common.AuthResponse;
import com.atirath.trading.modules.auth.dto.common.LogoutRequest;
import com.atirath.trading.modules.auth.dto.common.RefreshTokenRequest;
import com.atirath.trading.modules.auth.dto.mobile.MobileAuthResponse;
import com.atirath.trading.modules.market.model.MarketCompany;
import com.atirath.trading.modules.market.repository.MarketCompanyRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AuthFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MarketCompanyRepository marketCompanyRepository;

    @BeforeEach
    void ensureTestCompany() {
        if (marketCompanyRepository.findBySymbolIgnoreCase("ATG-H").isEmpty()) {
            marketCompanyRepository.save(MarketCompany.builder()
                    .companyCode("ATG")
                    .companyName("Atirath Holdings India Limited")
                    .symbol("ATG-H")
                    .sector("Financial Services")
                    .status("ACTIVE")
                    .issuedShares(100000L)
                    .availableShares(50000L)
                    .build());
        }
    }

    @Test
    @DisplayName("Web Portal Flow: Full Web Registration -> Full Web Login -> KYC -> Comprehensive Profile")
    void testWebPortalFlow() throws Exception {
        String testEmail = "web.investor." + System.currentTimeMillis() + "@test.com";
        String testMobile = "9" + (System.currentTimeMillis() % 1000000000L);

        // 1. Web Register Individual
        IndividualRegisterRequest regRequest = IndividualRegisterRequest.builder()
                .fullName("Web Investor")
                .email(testEmail)
                .mobileNumber(testMobile)
                .password("Password@123")
                .referralCode("WEB_REF_01")
                .build();

        MvcResult regResult = mockMvc.perform(post("/api/v1/auth/web/register/individual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.email").value(testEmail))
                .andReturn();

        ApiResponse<AuthResponse> regResponse = objectMapper.readValue(
                regResult.getResponse().getContentAsString(),
                new TypeReference<>() {}
        );
        String token = regResponse.getData().getAccessToken();
        assertNotNull(token);

        // 2. Submit KYC
        KycSubmitRequest kycRequest = KycSubmitRequest.builder()
                .panNumber("ABCDE1234F")
                .aadhaarNumber("123456789012")
                .panFullName("Web Investor")
                .dateOfBirth(LocalDate.of(1992, 6, 20))
                .build();

        mockMvc.perform(post("/api/v1/auth/kyc")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(kycRequest)))
                .andExpect(status().isOk());

        // 3. Web Get Comprehensive Profile
        mockMvc.perform(get("/api/v1/auth/web/profile")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(testEmail))
                .andExpect(jsonPath("$.data.individualProfile.fullName").value("Web Investor"))
                .andExpect(jsonPath("$.data.kycDetails.panNumber").value("ABCDE1234F"))
                .andExpect(jsonPath("$.data.kycDetails.maskedAadhaarNumber").value("XXXX-XXXX-9012"));
    }

    @Test
    @DisplayName("Mobile App Flow: Lightweight Registration -> Mobile Login -> Compact Mobile Profile")
    void testMobileAppFlow() throws Exception {
        String testEmail = "mobile.user." + System.currentTimeMillis() + "@test.com";
        String testMobile = "8" + (System.currentTimeMillis() % 1000000000L);

        // 1. Mobile Register Individual (Lightweight Payload)
        IndividualRegisterRequest regRequest = IndividualRegisterRequest.builder()
                .fullName("Mobile Trader")
                .email(testEmail)
                .mobileNumber(testMobile)
                .password("Password@123")
                .build();

        MvcResult regResult = mockMvc.perform(post("/api/v1/auth/mobile/register/individual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.displayName").value("Mobile Trader"))
                .andReturn();

        ApiResponse<MobileAuthResponse> regResponse = objectMapper.readValue(
                regResult.getResponse().getContentAsString(),
                new TypeReference<>() {}
        );
        String token = regResponse.getData().getAccessToken();

        // 2. Mobile Login (Phone number + Password)
        LoginRequest loginRequest = LoginRequest.builder()
                .identifier(testMobile)
                .password("Password@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/mobile/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.user.mobileNumber").value(testMobile));

        // 3. Mobile OTP Send & Verify must honor configured default-test-otp ("123456") in dev mode
        OtpSendRequest mobileOtpReq = OtpSendRequest.builder()
                .target(testMobile)
                .channel(OtpChannel.SMS)
                .purpose(OtpPurpose.LOGIN)
                .build();

        mockMvc.perform(post("/api/v1/auth/mobile/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileOtpReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.devOtp").value("123456"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(60));

        OtpVerifyRequest mobileVerifyReq = OtpVerifyRequest.builder()
                .target(testMobile)
                .otpCode("123456")
                .purpose(OtpPurpose.LOGIN)
                .build();

        mockMvc.perform(post("/api/v1/auth/mobile/otp/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileVerifyReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value(true));

        // 4. Mobile Get Compact Profile
        mockMvc.perform(get("/api/v1/auth/mobile/profile")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mobileNumber").value(testMobile))
                .andExpect(jsonPath("$.data.displayName").value("Mobile Trader"))
                .andExpect(jsonPath("$.data.kycCompleted").value(false))
                .andExpect(jsonPath("$.data.bankAdded").value(false));
    }

    @Test
    @DisplayName("Password Reset Flow: Email/Mobile OTP for Web and Mobile Reset")
    void testPasswordResetFlow() throws Exception {
        String testEmail = "reset." + System.currentTimeMillis() + "@test.com";
        String testMobile = "7" + (System.currentTimeMillis() % 1000000000L);

        // 1. Register User
        IndividualRegisterRequest regRequest = IndividualRegisterRequest.builder()
                .fullName("Reset User")
                .email(testEmail)
                .mobileNumber(testMobile)
                .password("OldPassword@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/register/individual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk());

        // 2. Web Forgot Password Request (Email -> sends OTP, no reset link)
        ForgotPasswordEmailRequest emailReq = ForgotPasswordEmailRequest.builder()
                .identifier(testEmail)
                .build();

        MvcResult resetInitResult = mockMvc.perform(post("/api/v1/auth/web/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(emailReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.channel").value("EMAIL"))
                .andExpect(jsonPath("$.data.devOtp").isNotEmpty())
                .andReturn();

        ApiResponse<ForgotPasswordResponse> resetInitResponse = objectMapper.readValue(
                resetInitResult.getResponse().getContentAsString(),
                new TypeReference<>() {}
        );
        String emailOtp = resetInitResponse.getData().getDevOtp();

        // 3. Web Reset Password with Email + OTP
        ResetPasswordWithTokenRequest resetRequest = ResetPasswordWithTokenRequest.builder()
                .identifier(testEmail)
                .otp(emailOtp)
                .newPassword("NewBrandPassword@123")
                .confirmPassword("NewBrandPassword@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/web/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(resetRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 4. Web Forgot Password with Mobile Number in unified field -> sends SMS OTP
        ForgotPasswordEmailRequest mobileInitReq = ForgotPasswordEmailRequest.builder()
                .identifier(testMobile)
                .build();

        MvcResult mobileInitRes = mockMvc.perform(post("/api/v1/auth/web/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileInitReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.channel").value("SMS"))
                .andExpect(jsonPath("$.data.devOtp").isNotEmpty())
                .andReturn();

        ApiResponse<ForgotPasswordResponse> mobileInitResponse = objectMapper.readValue(
                mobileInitRes.getResponse().getContentAsString(),
                new TypeReference<>() {}
        );

        ResetPasswordWithTokenRequest mobileOtpReset = ResetPasswordWithTokenRequest.builder()
                .identifier(testMobile)
                .otp(mobileInitResponse.getData().getDevOtp())
                .newPassword("SmsOtpPassword@123")
                .confirmPassword("SmsOtpPassword@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/web/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileOtpReset)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 5. Mobile Password Reset Flow must require verified OTP
        ForgotPasswordMobileRequest mobileResetReq = ForgotPasswordMobileRequest.builder()
                .mobileNumber(testMobile)
                .newPassword("MobileNewPassword@123")
                .confirmPassword("MobileNewPassword@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/mobile/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileResetReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        OtpSendRequest mobileOtpSend = OtpSendRequest.builder()
                .target(testMobile)
                .channel(OtpChannel.SMS)
                .purpose(OtpPurpose.PASSWORD_RESET)
                .build();
        mockMvc.perform(post("/api/v1/auth/mobile/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileOtpSend)))
                .andExpect(status().isOk());

        OtpVerifyRequest mobileOtpVerify = OtpVerifyRequest.builder()
                .target(testMobile)
                .otpCode("123456")
                .purpose(OtpPurpose.PASSWORD_RESET)
                .build();
        mockMvc.perform(post("/api/v1/auth/mobile/otp/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileOtpVerify)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/mobile/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileResetReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 6. Mobile Email/Mobile initiate + reset-password endpoint flow
        mockMvc.perform(post("/api/v1/auth/mobile/forgot-password/initiate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(emailReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.channel").value("EMAIL"))
                .andExpect(jsonPath("$.data.devOtp").isNotEmpty());

        ResetPasswordWithTokenRequest mobileEmailReset = ResetPasswordWithTokenRequest.builder()
                .identifier(testEmail)
                .otp("123456")
                .newPassword("MobileEmailPassword@123")
                .confirmPassword("MobileEmailPassword@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/mobile/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileEmailReset)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("Web Auth Security & Rules: 60s OTP, Verified Web Mobile Reset, Multipart Upload, Logout, and 18+ Trading Age Restriction")
    void testWebAuthSecurityAndAgeRestriction() throws Exception {
        long suffix = System.currentTimeMillis() % 1000000000L;
        String minorEmail = "minor." + suffix + "@test.com";
        String minorMobile = "9" + String.format("%09d", suffix);

        // 1. Register Minor User
        IndividualRegisterRequest regReq = IndividualRegisterRequest.builder()
                .fullName("Minor User")
                .email(minorEmail)
                .mobileNumber(minorMobile)
                .password("Password@123")
                .build();

        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/web/register/individual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regReq)))
                .andExpect(status().isOk())
                .andReturn();

        ApiResponse<AuthResponse> regBody = objectMapper.readValue(
                regRes.getResponse().getContentAsString(),
                new TypeReference<>() {}
        );
        String accessToken = regBody.getData().getAccessToken();
        String refreshToken = regBody.getData().getRefreshToken();

        // 2. Web OTP expiration must be 60 seconds (1 min)
        OtpSendRequest otpReq = OtpSendRequest.builder()
                .target(minorEmail)
                .channel(OtpChannel.EMAIL)
                .purpose(OtpPurpose.LOGIN)
                .build();

        mockMvc.perform(post("/api/v1/auth/web/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(otpReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.devOtp").value("123456"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(60));

        // 3. Submit KYC with DOB < 18 years ago
        KycSubmitRequest minorKyc = KycSubmitRequest.builder()
                .panNumber("ABCDE1234F")
                .aadhaarNumber("123456789012")
                .panFullName("Minor User")
                .dateOfBirth(LocalDate.now().minusYears(16))
                .build();

        mockMvc.perform(post("/api/v1/auth/kyc")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(minorKyc)))
                .andExpect(status().isOk());

        // Profile should report tradingEligible = false
        mockMvc.perform(get("/api/v1/auth/web/profile")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tradingEligible").value(false));

        // Under-18 user must be blocked from placing buy/sell share orders (403 Forbidden)
        Map<String, Object> buyOrderReq = Map.of(
                "symbol", "ATG-H",
                "orderSide", "BUY",
                "orderType", "LIMIT",
                "quantity", 10,
                "pricePerShare", new BigDecimal("242.00"),
                "validity", "Day Order",
                "acceptTerms", true
        );

        mockMvc.perform(post("/api/v1/trade/orders")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buyOrderReq)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.success").value(false));

        // 4. Multipart KYC document upload
        MockMultipartFile file = new MockMultipartFile(
                "file", "pan_card.pdf", "application/pdf", "dummy-pdf-bytes".getBytes());

        mockMvc.perform(multipart("/api/v1/auth/web/documents/upload")
                        .file(file)
                        .param("documentType", "IDENTITY_PROOF")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.documentName").value("pan_card.pdf"))
                .andExpect(jsonPath("$.data.documentType").value("IDENTITY_PROOF"));

        // 5. Web mobile forgot password must require prior OTP verification
        ForgotPasswordMobileRequest unverifiedReset = ForgotPasswordMobileRequest.builder()
                .mobileNumber(minorMobile)
                .newPassword("NewPassword@123")
                .confirmPassword("NewPassword@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/web/forgot-password/mobile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unverifiedReset)))
                .andExpect(status().isBadRequest());

        // After verifying PASSWORD_RESET OTP, web mobile password reset must succeed
        OtpSendRequest pwdOtpReq = OtpSendRequest.builder()
                .target(minorMobile)
                .channel(OtpChannel.SMS)
                .purpose(OtpPurpose.PASSWORD_RESET)
                .build();
        mockMvc.perform(post("/api/v1/auth/web/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(pwdOtpReq)))
                .andExpect(status().isOk());

        OtpVerifyRequest pwdVerifyReq = OtpVerifyRequest.builder()
                .target(minorMobile)
                .otpCode("123456")
                .purpose(OtpPurpose.PASSWORD_RESET)
                .build();
        mockMvc.perform(post("/api/v1/auth/web/otp/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(pwdVerifyReq)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/web/forgot-password/mobile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unverifiedReset)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Unregistered email or mobile must fail DB check with "Invalid credentials"
        ForgotPasswordEmailRequest unknownEmailReset = ForgotPasswordEmailRequest.builder()
                .email("not.in.db." + suffix + "@test.com")
                .build();
        mockMvc.perform(post("/api/v1/auth/web/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknownEmailReset)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid credentials"));

        ForgotPasswordEmailRequest unknownMobileUnifiedReset = ForgotPasswordEmailRequest.builder()
                .identifier("61" + String.format("%08d", suffix % 100000000L))
                .build();
        mockMvc.perform(post("/api/v1/auth/web/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknownMobileUnifiedReset)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid credentials"));

        OtpSendRequest unknownMobileResetOtp = OtpSendRequest.builder()
                .target("61" + String.format("%08d", suffix % 100000000L))
                .channel(OtpChannel.SMS)
                .purpose(OtpPurpose.PASSWORD_RESET)
                .build();
        mockMvc.perform(post("/api/v1/auth/web/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknownMobileResetOtp)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid credentials"));

        mockMvc.perform(post("/api/v1/auth/mobile/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(unknownMobileResetOtp)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid credentials"));

        // 6. Logout revokes both access and refresh tokens
        mockMvc.perform(post("/api/v1/auth/web/logout")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LogoutRequest(refreshToken))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/web/profile")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/web/refresh-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequest(refreshToken))))
                .andExpect(status().isBadRequest());

        // 7. Adult (18+) user can buy/sell shares
        long adultSuffix = (System.currentTimeMillis() + 123) % 1000000000L;
        String adultEmail = "adult." + adultSuffix + "@test.com";
        String adultMobile = "8" + String.format("%09d", adultSuffix);

        IndividualRegisterRequest adultReg = IndividualRegisterRequest.builder()
                .fullName("Adult Trader")
                .email(adultEmail)
                .mobileNumber(adultMobile)
                .password("Password@123")
                .build();

        MvcResult adultRegRes = mockMvc.perform(post("/api/v1/auth/web/register/individual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(adultReg)))
                .andExpect(status().isOk())
                .andReturn();

        ApiResponse<AuthResponse> adultBody = objectMapper.readValue(
                adultRegRes.getResponse().getContentAsString(),
                new TypeReference<>() {}
        );
        String adultToken = adultBody.getData().getAccessToken();

        KycSubmitRequest adultKyc = KycSubmitRequest.builder()
                .panNumber("ABCDE1234F")
                .aadhaarNumber("123456789012")
                .panFullName("Adult Trader")
                .dateOfBirth(LocalDate.now().minusYears(18))
                .build();

        mockMvc.perform(post("/api/v1/auth/kyc")
                        .header("Authorization", "Bearer " + adultToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(adultKyc)))
                .andExpect(status().isOk());

        // Verify Web and Mobile wallet endpoints are completely removed
        mockMvc.perform(get("/api/v1/trade/wallet")
                        .header("Authorization", "Bearer " + adultToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/trade/mobile/wallet")
                        .header("Authorization", "Bearer " + adultToken))
                .andExpect(status().isNotFound());

        // Verify Web BUY preview, place, modify (quantity increase), and cancel work without wallet balance
        mockMvc.perform(post("/api/v1/trade/orders/preview")
                        .header("Authorization", "Bearer " + adultToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buyOrderReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canProceed").value(true))
                .andExpect(jsonPath("$.data.isBalanceSufficient").value(true));

        MvcResult webBuyRes = mockMvc.perform(post("/api/v1/trade/orders")
                        .header("Authorization", "Bearer " + adultToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buyOrderReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();
        long webOrderId = objectMapper.readTree(webBuyRes.getResponse().getContentAsString())
                .path("data").path("orderId").asLong();

        Map<String, Object> webModReq = Map.of(
                "symbol", "ATG-H",
                "orderSide", "BUY",
                "orderType", "LIMIT",
                "quantity", 5,
                "pricePerShare", new BigDecimal("242.00")
        );
        mockMvc.perform(put("/api/v1/trade/orders/" + webOrderId)
                        .header("Authorization", "Bearer " + adultToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(webModReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.quantity").value(5));

        mockMvc.perform(post("/api/v1/trade/orders/" + webOrderId + "/cancel")
                        .header("Authorization", "Bearer " + adultToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Map<String, Object> mobileBuyReq = Map.of(
                "symbol", "ATG-H",
                "side", "BUY",
                "orderType", "LIMIT",
                "quantity", 1,
                "price", new BigDecimal("242.00")
        );

        mockMvc.perform(post("/api/v1/trade/mobile/preview")
                        .header("Authorization", "Bearer " + adultToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileBuyReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isSufficient").value(true));

        MvcResult mobileBuyRes = mockMvc.perform(post("/api/v1/trade/mobile/orders")
                        .header("Authorization", "Bearer " + adultToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mobileBuyReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();
        long mobileOrderId = objectMapper.readTree(mobileBuyRes.getResponse().getContentAsString())
                .path("data").path("orderId").asLong();

        mockMvc.perform(post("/api/v1/trade/mobile/orders/" + mobileOrderId + "/cancel")
                        .header("Authorization", "Bearer " + adultToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    @DisplayName("Duplicate email or mobile registration is rejected across Web and Mobile APIs")
    void testDuplicateEmailAndMobileRegistrationRejected() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis() % 10000000L);
        while (suffix.length() < 7) {
            suffix = "0" + suffix;
        }
        String baseEmail = "dup.check." + suffix + "@atirath.com";
        String baseMobile10 = "921" + suffix;

        IndividualRegisterRequest initialReq = IndividualRegisterRequest.builder()
                .fullName("Duplicate Check User")
                .email(baseEmail)
                .mobileNumber(baseMobile10)
                .password("Password@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/web/register/individual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(initialReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 1. Same email with different mobile (Web Individual) -> 409 Conflict
        IndividualRegisterRequest dupEmailWeb = IndividualRegisterRequest.builder()
                .fullName("Another User")
                .email(baseEmail.toUpperCase())
                .mobileNumber("931" + suffix)
                .password("Password@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/web/register/individual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupEmailWeb)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString("already exists")));

        // 2. Same 10-digit mobile with different email (Mobile Individual) -> 409 Conflict
        IndividualRegisterRequest dupMobileMobile = IndividualRegisterRequest.builder()
                .fullName("Mobile Dup User")
                .email("fresh." + suffix + "@atirath.com")
                .mobileNumber(baseMobile10)
                .password("Password@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/mobile/register/individual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupMobileMobile)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString("already exists")));

        // 3. Same mobile prefixed with 91 (Corporate Web) -> 409 Conflict
        CorporateRegisterRequest dupPrefixedMobileCorp = CorporateRegisterRequest.builder()
                .companyName("Dup Corp Pvt Ltd")
                .registrationId("CIN" + suffix + "AB")
                .contactPersonName("Auth Signatory")
                .email("corp." + suffix + "@atirath.com")
                .mobileNumber("91" + baseMobile10)
                .password("Password@123")
                .build();

        mockMvc.perform(post("/api/v1/auth/web/register/corporate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dupPrefixedMobileCorp)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString("already exists")));
    }
}
