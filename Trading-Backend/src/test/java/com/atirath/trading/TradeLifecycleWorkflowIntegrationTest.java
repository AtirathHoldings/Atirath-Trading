package com.atirath.trading;

import com.atirath.trading.common.AccountStatus;
import com.atirath.trading.common.AccountType;
import com.atirath.trading.config.JwtTokenProvider;
import com.atirath.trading.modules.auth.model.IndividualProfile;
import com.atirath.trading.modules.auth.model.UserAccount;
import com.atirath.trading.modules.auth.repository.IndividualProfileRepository;
import com.atirath.trading.modules.auth.repository.UserAccountRepository;
import com.atirath.trading.modules.market.model.Escrow;
import com.atirath.trading.modules.market.model.EscrowAccount;
import com.atirath.trading.modules.market.model.MarketCompany;
import com.atirath.trading.modules.market.model.MarketOrder;
import com.atirath.trading.modules.market.model.UserShareHolding;
import com.atirath.trading.modules.market.repository.EscrowAccountRepository;
import com.atirath.trading.modules.market.repository.EscrowRepository;
import com.atirath.trading.modules.market.repository.MarketCompanyRepository;
import com.atirath.trading.modules.market.repository.MarketOrderRepository;
import com.atirath.trading.modules.market.repository.UserShareHoldingRepository;
import com.atirath.trading.modules.negotiation.dto.CounterOfferRequestDto;
import com.atirath.trading.modules.negotiation.dto.InitiateNegotiationRequestDto;
import com.atirath.trading.modules.negotiation.dto.TradeAgreementConfirmRequestDto;
import com.atirath.trading.modules.negotiation.dto.mobile.MobileCounterOfferRequestDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TradeLifecycleWorkflowIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtTokenProvider jwtTokenProvider;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private IndividualProfileRepository individualProfileRepository;
    @Autowired private MarketCompanyRepository companyRepository;
    @Autowired private UserShareHoldingRepository shareHoldingRepository;
    @Autowired private EscrowAccountRepository escrowAccountRepository;
    @Autowired private MarketOrderRepository orderRepository;
    @Autowired private EscrowRepository escrowRepository;

    private record TestUsers(UserAccount buyer, UserAccount seller, String buyerToken, String sellerToken, MarketCompany company) {}

    private TestUsers setupBuyerAndSeller(long suffix, long sellerShares, BigDecimal buyerCash) {
        UserAccount buyer = userAccountRepository.save(UserAccount.builder()
                .accountType(AccountType.INDIVIDUAL)
                .email("buyer." + suffix + "@test.com")
                .mobileNumber("7" + String.format("%09d", suffix % 1_000_000_000L))
                .accountStatus(AccountStatus.ACTIVE)
                .build());
        individualProfileRepository.save(IndividualProfile.builder().userAccount(buyer).fullName("Buyer " + suffix).build());

        long s2 = suffix + 17;
        UserAccount seller = userAccountRepository.save(UserAccount.builder()
                .accountType(AccountType.INDIVIDUAL)
                .email("seller." + s2 + "@test.com")
                .mobileNumber("8" + String.format("%09d", s2 % 1_000_000_000L))
                .accountStatus(AccountStatus.ACTIVE)
                .build());
        individualProfileRepository.save(IndividualProfile.builder().userAccount(seller).fullName("Seller " + s2).build());

        MarketCompany comp = companyRepository.findByStatusOrderByCompanyNameAsc("ACTIVE").stream().findFirst().orElseThrow();

        shareHoldingRepository.save(UserShareHolding.builder()
                .userAccount(seller)
                .company(comp)
                .totalShares(sellerShares)
                .lockedShares(0L)
                .averageBuyPrice(new BigDecimal("200.00"))
                .build());

        escrowAccountRepository.save(EscrowAccount.builder()
                .userAccount(buyer)
                .accountReference("ESC-ACC-B-" + suffix)
                .availableBalance(buyerCash)
                .blockedBalance(BigDecimal.ZERO)
                .currencyCode("INR")
                .accountStatus("ACTIVE")
                .build());

        escrowAccountRepository.save(EscrowAccount.builder()
                .userAccount(seller)
                .accountReference("ESC-ACC-S-" + suffix)
                .availableBalance(BigDecimal.ZERO)
                .blockedBalance(BigDecimal.ZERO)
                .currencyCode("INR")
                .accountStatus("ACTIVE")
                .build());

        return new TestUsers(
                buyer,
                seller,
                jwtTokenProvider.generateAccessToken(buyer),
                jwtTokenProvider.generateAccessToken(seller),
                comp
        );
    }

    @Test
    @DisplayName("Web Workflow: Offer (Open) -> Counteroffer (Top + Pending) -> Agreement (Trade ID) -> In Escrow -> Completed")
    void testWebEndToEndTradeLifecycle() throws Exception {
        long suffix = System.nanoTime() % 1_000_000_000L;
        TestUsers u = setupBuyerAndSeller(suffix, 500L, new BigDecimal("500000.00"));

        // 1. Buyer makes an offer -> status "Open" in Web Recent Transactions
        InitiateNegotiationRequestDto initReq = InitiateNegotiationRequestDto.builder()
                .companySymbol(u.company.getSymbol())
                .type("BUY")
                .counterpartyMemberId("ATG" + u.seller.getUserId())
                .shares(100L)
                .proposedPrice(new BigDecimal("250.00"))
                .deadlineDays(3)
                .build();

        MvcResult initRes = mockMvc.perform(post("/api/v1/negotiations/initiate")
                        .header("Authorization", "Bearer " + u.buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(initReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("Open"))
                .andReturn();

        String negNo = objectMapper.readTree(initRes.getResponse().getContentAsString()).path("data").path("negotiationNo").asText();

        mockMvc.perform(get("/api/v1/portfolio/member-transactions")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].negotiationNo").value(negNo))
                .andExpect(jsonPath("$.data.transactions[0].status").value("Open"));

        // Insert a newer order so the negotiation is NOT at index 0 before counteroffer
        orderRepository.save(MarketOrder.builder()
                .orderNo("ORD-MID-" + suffix)
                .userAccount(u.buyer)
                .company(u.company)
                .orderSide("BUY")
                .orderType("LIMIT")
                .quantity(10L)
                .pricePerShare(new BigDecimal("100.00"))
                .orderValue(new BigDecimal("1000.00"))
                .status("PENDING")
                .placedAt(OffsetDateTime.now().plusSeconds(5))
                .build());

        // 2. Seller takes action (counteroffer) -> moves back to top of Recent Transactions with status "Pending"
        Thread.sleep(20);
        CounterOfferRequestDto counterReq = CounterOfferRequestDto.builder()
                .pricePerShare(new BigDecimal("260.00"))
                .quantity(100L)
                .settlementTimeline("T+2 Days")
                .paymentMode("Bank Transfer (Escrow)")
                .otherTerms("Counter at 260")
                .build();

        mockMvc.perform(post("/api/v1/negotiations/" + negNo + "/counter-offer")
                        .header("Authorization", "Bearer " + u.sellerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(counterReq)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/portfolio/member-transactions")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].negotiationNo").value(negNo))
                .andExpect(jsonPath("$.data.transactions[0].status").value("Pending"));

        // 3. Buyer & Seller agree -> Agreement created + unique Trade ID generated & shown in Recent Transactions
        mockMvc.perform(post("/api/v1/negotiations/" + negNo + "/accept")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk());

        MvcResult agreeRes = mockMvc.perform(get("/api/v1/negotiations/" + negNo + "/trade-agreement")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tradeId").isNotEmpty())
                .andReturn();
        String tradeId = objectMapper.readTree(agreeRes.getResponse().getContentAsString()).path("data").path("tradeId").asText();
        assertTrue(tradeId.startsWith("TRD"));

        // 4. Confirm agreement -> Escrow created, status changes from Pending to "In Escrow" in Recent Transactions
        TradeAgreementConfirmRequestDto confirmReq = TradeAgreementConfirmRequestDto.builder()
                .readAndUnderstood(true).informationAccurate(true).agreeToEscrowAndSettlement(true).build();
        MvcResult confirmRes = mockMvc.perform(post("/api/v1/negotiations/" + negNo + "/trade-agreement/confirm")
                        .header("Authorization", "Bearer " + u.buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(confirmReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tradeId").value(tradeId))
                .andExpect(jsonPath("$.data.escrowId").isNotEmpty())
                .andReturn();
        String escrowId = objectMapper.readTree(confirmRes.getResponse().getContentAsString()).path("data").path("escrowId").asText();

        mockMvc.perform(get("/api/v1/portfolio/member-transactions")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].tradeId").value(tradeId))
                .andExpect(jsonPath("$.data.transactions[0].referenceId").value(tradeId))
                .andExpect(jsonPath("$.data.transactions[0].escrowId").value(escrowId))
                .andExpect(jsonPath("$.data.transactions[0].status").value("In Escrow"));

        // 5. Escrow completes trade -> shares transferred to buyer, agreed amount released to seller, status "Completed"
        mockMvc.perform(post("/api/v1/escrow/" + escrowId + "/verify-payment")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/escrow/" + escrowId + "/transfer-shares")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentStage").value("COMPLETED"));

        mockMvc.perform(get("/api/v1/portfolio/member-transactions")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].tradeId").value(tradeId))
                .andExpect(jsonPath("$.data.transactions[0].status").value("Completed"));

        UserShareHolding buyerHolding = shareHoldingRepository
                .findByUserAccount_UserIdAndCompany_CompanyId(u.buyer.getUserId(), u.company.getCompanyId())
                .orElseThrow();
        assertEquals(100L, buyerHolding.getTotalShares());

        UserShareHolding sellerHolding = shareHoldingRepository
                .findByUserAccount_UserIdAndCompany_CompanyId(u.seller.getUserId(), u.company.getCompanyId())
                .orElseThrow();
        assertEquals(400L, sellerHolding.getTotalShares());

        EscrowAccount sellerAcc = escrowAccountRepository.findByUserAccount_UserId(u.seller.getUserId()).orElseThrow();
        assertEquals(0, new BigDecimal("26000.00").compareTo(sellerAcc.getAvailableBalance()));
    }

    @Test
    @DisplayName("Mobile Workflow: Dedicated Mobile APIs follow Offer (Open) -> Counteroffer (Top + Pending) -> Agreement (Trade ID) -> In Escrow -> Completed")
    void testMobileEndToEndTradeLifecycle() throws Exception {
        long suffix = (System.nanoTime() + 501) % 1_000_000_000L;
        TestUsers u = setupBuyerAndSeller(suffix, 300L, new BigDecimal("300000.00"));

        // 1. Mobile Initiate Offer
        InitiateNegotiationRequestDto initReq = InitiateNegotiationRequestDto.builder()
                .companySymbol(u.company.getSymbol())
                .type("BUY")
                .counterpartyMemberId("ATG" + u.seller.getUserId())
                .shares(50L)
                .proposedPrice(new BigDecimal("240.00"))
                .deadlineHours(24)
                .build();

        MvcResult initRes = mockMvc.perform(post("/api/v1/negotiations/mobile/initiate")
                        .header("Authorization", "Bearer " + u.buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(initReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andReturn();

        String negNo = objectMapper.readTree(initRes.getResponse().getContentAsString()).path("data").path("negotiationNo").asText();

        mockMvc.perform(get("/api/v1/transactions/mobile")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].negotiationNo").value(negNo))
                .andExpect(jsonPath("$.data.transactions[0].status").value("Open"));

        // 2. Mobile Counteroffer by Seller -> moves to top + status "Pending"
        MobileCounterOfferRequestDto counterReq = MobileCounterOfferRequestDto.builder()
                .price(new BigDecimal("255.00"))
                .quantity(50L)
                .settlementTerm("T+2 Standard")
                .message("Seller counter")
                .build();

        mockMvc.perform(post("/api/v1/negotiations/mobile/" + negNo + "/counter-offer")
                        .header("Authorization", "Bearer " + u.sellerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(counterReq)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/transactions/mobile")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].negotiationNo").value(negNo))
                .andExpect(jsonPath("$.data.transactions[0].status").value("Pending"));

        // 3. Mobile Accept + Confirm -> Trade ID + In Escrow
        mockMvc.perform(post("/api/v1/negotiations/mobile/" + negNo + "/accept")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk());

        MvcResult confirmRes = mockMvc.perform(post("/api/v1/negotiations/mobile/" + negNo + "/trade-agreement/confirm")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tradeId").isNotEmpty())
                .andExpect(jsonPath("$.data.escrowId").isNotEmpty())
                .andReturn();

        JsonNode confirmData = objectMapper.readTree(confirmRes.getResponse().getContentAsString()).path("data");
        String tradeId = confirmData.path("tradeId").asText();
        String escrowId = confirmData.path("escrowId").asText();

        mockMvc.perform(get("/api/v1/transactions/mobile")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].id").value(tradeId))
                .andExpect(jsonPath("$.data.transactions[0].tradeId").value(tradeId))
                .andExpect(jsonPath("$.data.transactions[0].status").value("In Escrow"));

        // 4. Mobile Escrow Complete
        mockMvc.perform(post("/api/v1/escrow/mobile/" + escrowId + "/verify-payment")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/escrow/mobile/" + escrowId + "/complete")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        mockMvc.perform(get("/api/v1/transactions/mobile")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].status").value("Completed"));

        assertEquals(50L, shareHoldingRepository
                .findByUserAccount_UserIdAndCompany_CompanyId(u.buyer.getUserId(), u.company.getCompanyId())
                .orElseThrow().getTotalShares());
    }

    @Test
    @DisplayName("Expiration, Seller Rejection, and Escrow Rejection (unpaid buyer) work across Web & Mobile APIs")
    void testExpirationSellerRejectionAndEscrowRejection() throws Exception {
        long suffix = (System.nanoTime() + 999) % 1_000_000_000L;
        TestUsers u = setupBuyerAndSeller(suffix, 500L, BigDecimal.ZERO); // Buyer has 0 cash

        // 1. Expiration: Buyer sets deadline in the past -> auto-changes to "Expired"
        InitiateNegotiationRequestDto expiredReq = InitiateNegotiationRequestDto.builder()
                .companySymbol(u.company.getSymbol())
                .type("BUY")
                .counterpartyMemberId("ATG" + u.seller.getUserId())
                .shares(20L)
                .proposedPrice(new BigDecimal("210.00"))
                .expiresAt(OffsetDateTime.now().minusMinutes(5))
                .build();

        MvcResult expInit = mockMvc.perform(post("/api/v1/negotiations/initiate")
                        .header("Authorization", "Bearer " + u.buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(expiredReq)))
                .andExpect(status().isOk())
                .andReturn();
        String expNegNo = objectMapper.readTree(expInit.getResponse().getContentAsString()).path("data").path("negotiationNo").asText();

        mockMvc.perform(get("/api/v1/negotiations/" + expNegNo)
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("Expired"));

        mockMvc.perform(get("/api/v1/portfolio/member-transactions")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[?(@.negotiationNo == '" + expNegNo + "')].status", hasItem("Expired")));

        mockMvc.perform(get("/api/v1/transactions/mobile")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[?(@.negotiationNo == '" + expNegNo + "')].status", hasItem("Expired")));

        // 2. Seller Rejection via Mobile API
        InitiateNegotiationRequestDto rejectInit = InitiateNegotiationRequestDto.builder()
                .companySymbol(u.company.getSymbol())
                .type("BUY")
                .counterpartyMemberId("ATG" + u.seller.getUserId())
                .shares(30L)
                .proposedPrice(new BigDecimal("200.00"))
                .build();

        MvcResult rejRes = mockMvc.perform(post("/api/v1/negotiations/mobile/initiate")
                        .header("Authorization", "Bearer " + u.buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(rejectInit)))
                .andExpect(status().isOk())
                .andReturn();
        String rejNegNo = objectMapper.readTree(rejRes.getResponse().getContentAsString()).path("data").path("negotiationNo").asText();

        mockMvc.perform(post("/api/v1/negotiations/mobile/" + rejNegNo + "/reject")
                        .header("Authorization", "Bearer " + u.sellerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Price too low"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        mockMvc.perform(get("/api/v1/transactions/mobile")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].negotiationNo").value(rejNegNo))
                .andExpect(jsonPath("$.data.transactions[0].status").value("Rejected"));

        // 3. Escrow Rejection: Buyer received shares, but Escrow did NOT receive payment -> Escrow rejects & reverses shares
        InitiateNegotiationRequestDto escRejInit = InitiateNegotiationRequestDto.builder()
                .companySymbol(u.company.getSymbol())
                .type("BUY")
                .counterpartyMemberId("ATG" + u.seller.getUserId())
                .shares(40L)
                .proposedPrice(new BigDecimal("220.00"))
                .build();

        MvcResult escNegRes = mockMvc.perform(post("/api/v1/negotiations/initiate")
                        .header("Authorization", "Bearer " + u.buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(escRejInit)))
                .andExpect(status().isOk())
                .andReturn();
        String escNegNo = objectMapper.readTree(escNegRes.getResponse().getContentAsString()).path("data").path("negotiationNo").asText();

        mockMvc.perform(post("/api/v1/negotiations/" + escNegNo + "/accept")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk());

        TradeAgreementConfirmRequestDto confirmReq = TradeAgreementConfirmRequestDto.builder()
                .readAndUnderstood(true).informationAccurate(true).agreeToEscrowAndSettlement(true).build();
        MvcResult escConfirm = mockMvc.perform(post("/api/v1/negotiations/" + escNegNo + "/trade-agreement/confirm")
                        .header("Authorization", "Bearer " + u.buyerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(confirmReq)))
                .andExpect(status().isOk())
                .andReturn();
        String escrowId = objectMapper.readTree(escConfirm.getResponse().getContentAsString()).path("data").path("escrowId").asText();

        // Simulate buyer receiving shares while payment was not received
        mockMvc.perform(post("/api/v1/escrow/" + escrowId + "/transfer-shares")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk());

        assertEquals(40L, shareHoldingRepository
                .findByUserAccount_UserIdAndCompany_CompanyId(u.buyer.getUserId(), u.company.getCompanyId())
                .orElseThrow().getTotalShares());

        // Escrow rejects the trade via Mobile/Web API -> reverses shares back to seller & marks Rejected
        mockMvc.perform(post("/api/v1/escrow/mobile/" + escrowId + "/reject")
                        .header("Authorization", "Bearer " + u.sellerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Payment not received from buyer"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("rejected"));

        Escrow updatedEscrow = escrowRepository.findByEscrowReference(escrowId).orElseThrow();
        assertEquals("REJECTED", updatedEscrow.getEscrowStatus());

        assertEquals(0L, shareHoldingRepository
                .findByUserAccount_UserIdAndCompany_CompanyId(u.buyer.getUserId(), u.company.getCompanyId())
                .orElseThrow().getTotalShares());
        assertEquals(500L, shareHoldingRepository
                .findByUserAccount_UserIdAndCompany_CompanyId(u.seller.getUserId(), u.company.getCompanyId())
                .orElseThrow().getTotalShares());

        mockMvc.perform(get("/api/v1/portfolio/member-transactions")
                        .header("Authorization", "Bearer " + u.buyerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.transactions[0].escrowId").value(escrowId))
                .andExpect(jsonPath("$.data.transactions[0].status").value("Rejected"));
    }
}
