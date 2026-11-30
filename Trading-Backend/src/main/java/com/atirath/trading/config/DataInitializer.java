package com.atirath.trading.config;

import com.atirath.trading.common.AccountStatus;
import com.atirath.trading.common.AccountType;
import com.atirath.trading.modules.auth.model.AdminAccount;
import com.atirath.trading.modules.auth.model.CorporateProfile;
import com.atirath.trading.modules.auth.model.IndividualProfile;
import com.atirath.trading.modules.auth.model.UserAccount;
import com.atirath.trading.modules.auth.model.UserCredential;
import com.atirath.trading.modules.auth.repository.AdminAccountRepository;
import com.atirath.trading.modules.auth.repository.CorporateProfileRepository;
import com.atirath.trading.modules.auth.repository.IndividualProfileRepository;
import com.atirath.trading.modules.auth.repository.UserAccountRepository;
import com.atirath.trading.modules.auth.repository.UserCredentialRepository;
import com.atirath.trading.modules.market.model.*;
import com.atirath.trading.modules.market.repository.*;
import com.atirath.trading.modules.market.service.MarketBroadcastService;
import com.atirath.trading.modules.negotiation.model.Negotiation;
import com.atirath.trading.modules.negotiation.model.NegotiationOffer;
import com.atirath.trading.modules.negotiation.model.NegotiationMessage;
import com.atirath.trading.modules.negotiation.model.TradeAgreement;
import com.atirath.trading.modules.negotiation.repository.NegotiationRepository;
import com.atirath.trading.modules.negotiation.repository.NegotiationOfferRepository;
import com.atirath.trading.modules.negotiation.repository.NegotiationMessageRepository;
import com.atirath.trading.modules.negotiation.repository.TradeAgreementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserAccountRepository userAccountRepository;
    private final IndividualProfileRepository individualProfileRepository;
    private final CorporateProfileRepository corporateProfileRepository;
    private final UserCredentialRepository userCredentialRepository;
    private final AdminAccountRepository adminAccountRepository;
    private final PasswordEncoder passwordEncoder;

    // Market Repositories
    private final MarketCompanyRepository marketCompanyRepository;
    private final MarketPriceHistoryRepository priceHistoryRepository;
    private final MarketTradeRepository tradeRepository;
    private final CompanyLeadershipRepository leadershipRepository;
    private final CompanyHighlightRepository highlightRepository;
    private final CompanyShareholdingRepository shareholdingRepository;
    private final CompanyFinancialRatioRepository financialRatioRepository;
    private final CompanyQuarterlyFinancialRepository quarterlyFinancialRepository;
    private final CompanyAnnualFinancialRepository annualFinancialRepository;
    private final CompanyAnnouncementRepository announcementRepository;
    private final CompanyDocumentRepository documentRepository;
    private final MarketOrderRepository orderRepository;
    private final MarketBroadcastService broadcastService;
    private final EscrowAccountRepository escrowAccountRepository;
    private final EscrowRepository escrowRepository;
    private final UserShareHoldingRepository userShareHoldingRepository;
    private final NegotiationRepository negotiationRepository;
    private final NegotiationOfferRepository negotiationOfferRepository;
    private final NegotiationMessageRepository negotiationMessageRepository;
    private final TradeAgreementRepository tradeAgreementRepository;

    @Override
    public void run(String... args) {
        log.info("Checking and seeding initial demo accounts & market data if not present...");
        try {
            broadcastService.cleanupSimulatedData();
        } catch (Exception e) {
            log.warn("Cleanup of simulated data skipped: {}", e.getMessage());
        }

        // 0. Seed or sync Default Admin Account
        Optional<AdminAccount> adminOpt = adminAccountRepository.findByEmailIgnoreCase("admin@atirathgroup.com");
        if (adminOpt.isPresent()) {
            AdminAccount existingAdmin = adminOpt.get();
            if (!passwordEncoder.matches("Admin@123", existingAdmin.getPasswordHash())) {
                existingAdmin.setPasswordHash(passwordEncoder.encode("Admin@123"));
                existingAdmin.setAdminStatus("ACTIVE");
                adminAccountRepository.save(existingAdmin);
                log.info("Synchronized admin password hash for admin@atirathgroup.com / Admin@123");
            }
        } else {
            AdminAccount defaultAdmin = AdminAccount.builder()
                    .email("admin@atirathgroup.com")
                    .passwordHash(passwordEncoder.encode("Admin@123"))
                    .adminName("System Administrator")
                    .adminStatus("ACTIVE")
                    .createdAt(OffsetDateTime.now())
                    .updatedAt(OffsetDateTime.now())
                    .build();
            adminAccountRepository.save(defaultAdmin);
            log.info("Default admin account seeded into admin_accounts: admin@atirathgroup.com / Admin@123");
        }

        // 1. Seed Individual Account
        UserAccount indivAccount = null;
        if (!userAccountRepository.existsByEmailIgnoreCase("sairam.v@atirathgroup.com")) {
            indivAccount = userAccountRepository.save(UserAccount.builder()
                    .accountType(AccountType.INDIVIDUAL)
                    .email("sairam.v@atirathgroup.com")
                    .mobileNumber("9876543210")
                    .referralCode("REF_INDIV_01")
                    .accountStatus(AccountStatus.ACTIVE)
                    .build());

            individualProfileRepository.save(IndividualProfile.builder()
                    .userAccount(indivAccount)
                    .fullName("Sairam V")
                    .build());

            userCredentialRepository.save(UserCredential.builder()
                    .userAccount(indivAccount)
                    .passwordHash(passwordEncoder.encode("Password@123"))
                    .passwordChangedAt(OffsetDateTime.now())
                    .build());

            log.info("-> Seeded Individual: sairam.v@atirathgroup.com");
        } else {
            indivAccount = userAccountRepository.findByEmailIgnoreCase("sairam.v@atirathgroup.com").orElse(null);
        }

        // 2. Seed Corporate Account
        UserAccount corpAccount = null;
        if (!userAccountRepository.existsByEmailIgnoreCase("corporate@atirathgroup.com")) {
            corpAccount = userAccountRepository.save(UserAccount.builder()
                    .accountType(AccountType.CORPORATE)
                    .email("corporate@atirathgroup.com")
                    .mobileNumber("9811122233")
                    .referralCode("REF_CORP_01")
                    .accountStatus(AccountStatus.ACTIVE)
                    .build());

            corporateProfileRepository.save(CorporateProfile.builder()
                    .userAccount(corpAccount)
                    .companyName("Atirath Capital Private Limited")
                    .registrationId("U67120MH2021PTC355123")
                    .contactPersonName("Rajesh Sharma")
                    .build());

            userCredentialRepository.save(UserCredential.builder()
                    .userAccount(corpAccount)
                    .passwordHash(passwordEncoder.encode("Corporate@123"))
                    .passwordChangedAt(OffsetDateTime.now())
                    .build());

            log.info("-> Seeded Corporate: corporate@atirathgroup.com");
        } else {
            corpAccount = userAccountRepository.findByEmailIgnoreCase("corporate@atirathgroup.com").orElse(null);
        }

        // 3. Seed Tradable Market Companies
        seedMarketCompanies(indivAccount, corpAccount);

        // 4. Seed Demo Escrow Wallet & Stock Holdings for Sairam Vempati
        if (indivAccount != null) {
            final UserAccount demoUser = indivAccount;
            try {
                if (escrowAccountRepository.findByUserAccount_UserId(demoUser.getUserId()).isEmpty()) {
                    escrowAccountRepository.save(EscrowAccount.builder()
                            .userAccount(demoUser)
                            .accountReference("ESCROW-ATG-10027")
                            .availableBalance(new BigDecimal("1248500.00")) // ₹ 12,48,500.00 from screenshot
                            .blockedBalance(BigDecimal.ZERO)
                            .currencyCode("INR")
                            .accountStatus("ACTIVE")
                            .build());
                    log.info("-> Seeded Escrow Wallet for Sairam Vempati: ₹ 12,48,500.00");
                }
            } catch (Exception e) {
                log.warn("Escrow account seeding skipped or table not ready: {}", e.getMessage());
            }

            try {
                marketCompanyRepository.findBySymbolIgnoreCase("ATG-H").ifPresent(atgComp -> {
                    if (userShareHoldingRepository.findByUserAccount_UserIdAndCompany_CompanyId(demoUser.getUserId(), atgComp.getCompanyId()).isEmpty()) {
                        userShareHoldingRepository.save(UserShareHolding.builder()
                                .userAccount(demoUser)
                                .company(atgComp)
                                .totalShares(3500L) // 3,500 shares from screenshot
                                .lockedShares(0L)
                                .averageBuyPrice(new BigDecimal("215.00"))
                                .build());
                        log.info("-> Seeded Holdings for Sairam Vempati: 3,500 shares of ATG-H");
                    }

                    if (orderRepository.findByOrderNo("BUY25091814322").isEmpty()) {
                        orderRepository.save(MarketOrder.builder()
                                .orderNo("BUY25091814322")
                                .userAccount(demoUser)
                                .company(atgComp)
                                .orderSide("BUY")
                                .orderType("LIMIT")
                                .quantity(1000L)
                                .pricePerShare(new BigDecimal("242.00"))
                                .orderValue(new BigDecimal("242000.00"))
                                .status("IN_ESCROW")
                                .validity("DAY_ORDER")
                                .placedAt(OffsetDateTime.now().minusHours(2))
                                .build());
                        log.info("-> Seeded MarketOrder BUY25091814322 in PostgreSQL database");
                    }
                });
            } catch (Exception e) {
                log.warn("Holdings/Order seeding skipped or table not ready: {}", e.getMessage());
            }

            // Seed real Negotiations in PostgreSQL DB
            seedNegotiations(indivAccount, corpAccount);

            // Seed real Escrows in PostgreSQL DB
            seedEscrows(indivAccount, corpAccount);
        }
    }

    private void seedNegotiations(UserAccount indivAccount, UserAccount corpAccount) {
        if (indivAccount == null) return;
        try {
            if (negotiationRepository.count() >= 12) {
                log.info("Negotiations already seeded in DB (count={}).", negotiationRepository.count());
                return;
            }

            log.info("Seeding / checking 12 negotiations into PostgreSQL database (current={})...", negotiationRepository.count());

            MarketCompany atgH = marketCompanyRepository.findBySymbolIgnoreCase("ATG-H").orElse(null);
            MarketCompany atgT = marketCompanyRepository.findBySymbolIgnoreCase("ATG-T").orElse(atgH);
            MarketCompany atgE = marketCompanyRepository.findBySymbolIgnoreCase("ATG-E").orElse(atgH);
            MarketCompany atgF = marketCompanyRepository.findBySymbolIgnoreCase("ATG-F").orElse(atgH);
            MarketCompany atgL = marketCompanyRepository.findBySymbolIgnoreCase("ATG-L").orElse(atgH);
            MarketCompany atgM = marketCompanyRepository.findBySymbolIgnoreCase("ATG-M").orElse(atgH);
            MarketCompany atgR = marketCompanyRepository.findBySymbolIgnoreCase("ATG-R").orElse(atgH);

            MarketCompany fvt = findOrCreateCompany("FVT", "Farm Vantara Technologies", "FVT", "Agri-Tech", new BigDecimal("186.50"));
            MarketCompany gem = findOrCreateCompany("GEM", "Goeazymart", "GEM", "Retail & E-commerce", new BigDecimal("85.00"));
            MarketCompany csi = findOrCreateCompany("CSI", "CS Interio", "CSI", "Home & Living", new BigDecimal("210.00"));
            MarketCompany teb = findOrCreateCompany("TEB", "Tri Energy Battery", "TEB", "Clean Energy", new BigDecimal("310.00"));
            MarketCompany rohe = findOrCreateCompany("ROHE", "Royal One Heating Equipments", "ROHE", "Industrial & Heating", new BigDecimal("150.00"));

            UserAccount rakesh = findOrCreateUser("rakesh@farmvantara.com", "Rakesh Mehta", "9123456789", "ATG10056");
            UserAccount priya = findOrCreateUser("priya@farmvantara.com", "Priya Sharma", "9123456788", "ATG10072");
            UserAccount vikram = findOrCreateUser("vikram@goeazymart.com", "Vikram Reddy", "9123456787", "ATG10081");
            UserAccount anita = findOrCreateUser("anita@csinterio.com", "Anita Desai", "9123456786", "ATG10063");
            UserAccount suresh = findOrCreateUser("suresh.nair@trienergy.com", "Suresh Nair", "9123456783", "ATG10078");
            UserAccount karan = findOrCreateUser("karan.malhotra@royalone.com", "Karan Malhotra", "9123456782", "ATG10069");
            UserAccount rahul = findOrCreateUser("rahul.verma@atirathgroup.com", "Rahul Verma", "9123456781", "ATG10044");
            UserAccount sneha = findOrCreateUser("sneha.patel@atirathgroup.com", "Sneha Patel", "9123456780", "ATG10052");
            UserAccount manoj = findOrCreateUser("manoj.tiwari@atirathgroup.com", "Manoj Tiwari", "9123456779", "ATG10039");
            UserAccount divya = findOrCreateUser("divya.kapoor@atirathgroup.com", "Divya Kapoor", "9123456778", "ATG10061");
            UserAccount amit = findOrCreateUser("amit.joshi@atirathmining.com", "Amit Joshi", "9123456777", "ATG10048");
            UserAccount pooja = findOrCreateUser("pooja.hegde@atirathrealty.com", "Pooja Hegde", "9123456776", "ATG10085");

            UserAccount corp = indivAccount;
            OffsetDateTime now = OffsetDateTime.now();

            // Ensure all 12 seed negotiations belong to indivAccount (Sairam)
            negotiationRepository.findAll().forEach(n -> {
                if (n.getNegotiationNo().startsWith("NEG2509") && !n.getInitiatorUser().getUserId().equals(indivAccount.getUserId())) {
                    n.setInitiatorUser(indivAccount);
                    negotiationRepository.save(n);
                }
            });

            record NegSeedItem(String negNo, MarketCompany comp, UserAccount init, UserAccount cp,
                               Long qty, BigDecimal price, String status, OffsetDateTime updated, OffsetDateTime created) {}

            List<NegSeedItem> seeds = List.of(
                    new NegSeedItem("NEG250918001", atgH, indivAccount, rakesh, 1000L, new BigDecimal("242.00"), "AWAITING_RESPONSE", now.minusMinutes(15), now.minusDays(2)),
                    new NegSeedItem("NEG250917003", fvt, corp, priya, 500L, new BigDecimal("190.00"), "ACTIVE", now.minusHours(3), now.minusDays(3)),
                    new NegSeedItem("NEG250916007", gem, indivAccount, vikram, 1500L, new BigDecimal("82.00"), "UNDER_NEGOTIATION", now.minusHours(6), now.minusDays(4)),
                    new NegSeedItem("NEG250915004", csi, corp, anita, 400L, new BigDecimal("205.00"), "ACCEPTED", now.minusHours(12), now.minusDays(5)),
                    new NegSeedItem("NEG250914002", teb, indivAccount, suresh, 1200L, new BigDecimal("300.00"), "REJECTED", now.minusDays(1), now.minusDays(6)),
                    new NegSeedItem("NEG250912006", rohe, corp, karan, 600L, new BigDecimal("148.00"), "EXPIRED", now.minusDays(2), now.minusDays(8)),
                    new NegSeedItem("NEG250911001", atgT, indivAccount, rahul, 800L, new BigDecimal("1220.00"), "ACTIVE", now.minusDays(3), now.minusDays(9)),
                    new NegSeedItem("NEG250910008", atgE, corp, sneha, 2000L, new BigDecimal("315.00"), "AWAITING_RESPONSE", now.minusDays(4), now.minusDays(10)),
                    new NegSeedItem("NEG250909005", atgF, indivAccount, manoj, 750L, new BigDecimal("575.00"), "ACTIVE", now.minusDays(5), now.minusDays(11)),
                    new NegSeedItem("NEG250908003", atgL, corp, divya, 1000L, new BigDecimal("420.00"), "ACCEPTED", now.minusDays(6), now.minusDays(12)),
                    new NegSeedItem("NEG250906002", atgM, indivAccount, amit, 1500L, new BigDecimal("185.00"), "AWAITING_RESPONSE", now.minusDays(7), now.minusDays(14)),
                    new NegSeedItem("NEG250905001", atgR, corp, pooja, 500L, new BigDecimal("750.00"), "EXPIRED", now.minusDays(8), now.minusDays(15))
            );

            MarketOrder defaultOrder = orderRepository.findByOrderNo("BUY25091814322").orElse(null);

            for (NegSeedItem s : seeds) {
                if (s.comp == null) continue;
                if (negotiationRepository.findByNegotiationNo(s.negNo).isPresent()) {
                    continue;
                }
                Negotiation neg = negotiationRepository.save(Negotiation.builder()
                        .negotiationNo(s.negNo)
                        .company(s.comp)
                        .order("NEG250918001".equals(s.negNo) ? defaultOrder : null)
                        .initiatorUser(s.init)
                        .counterpartyUser(s.cp)
                        .quantity(s.qty)
                        .proposedPrice(s.price)
                        .status(s.status)
                        .expiresAt(s.created.plusDays(7))
                        .createdAt(s.created)
                        .updatedAt(s.updated)
                        .build());

                if ("NEG250918001".equals(s.negNo)) {
                    seedNegotiationOffersAndAgreement(neg, indivAccount, rakesh, atgH);
                }
            }
            log.info("-> Successfully seeded 12 negotiations in PostgreSQL database");
        } catch (Exception e) {
            log.warn("Negotiation seeding error: {}", e.getMessage(), e);
        }
    }

    private MarketCompany findOrCreateCompany(String code, String name, String symbol, String sector, BigDecimal price) {
        return marketCompanyRepository.findBySymbolIgnoreCase(symbol).orElseGet(() ->
                marketCompanyRepository.save(MarketCompany.builder()
                        .companyCode(code)
                        .companyName(name)
                        .symbol(symbol)
                        .sector(sector)
                        .description(name + " - Verified equity.")
                        .status("ACTIVE")
                        .foundedDate(LocalDate.of(2018, 1, 1))
                        .headquarters("Hyderabad, India")
                        .websiteUrl("https://atirathgroup.com/" + symbol.toLowerCase())
                        .issuedShares(5000000L)
                        .availableShares(1000000L)
                        .build())
        );
    }

    private UserAccount findOrCreateUser(String email, String fullName, String mobile, String refCode) {
        return userAccountRepository.findByEmailIgnoreCase(email).orElseGet(() -> {
            UserAccount acc = userAccountRepository.save(UserAccount.builder()
                    .accountType(AccountType.INDIVIDUAL)
                    .email(email)
                    .mobileNumber(mobile)
                    .referralCode(refCode)
                    .accountStatus(AccountStatus.ACTIVE)
                    .build());
            individualProfileRepository.save(IndividualProfile.builder()
                    .userAccount(acc)
                    .fullName(fullName)
                    .build());
            userCredentialRepository.save(UserCredential.builder()
                    .userAccount(acc)
                    .passwordHash(passwordEncoder.encode("Password@123"))
                    .passwordChangedAt(OffsetDateTime.now())
                    .build());
            return acc;
        });
    }

    private void seedNegotiationOffersAndAgreement(Negotiation neg, UserAccount sairam, UserAccount rakesh, MarketCompany comp) {
        OffsetDateTime t = neg.getCreatedAt();
        negotiationOfferRepository.save(NegotiationOffer.builder().negotiation(neg).offeredByUser(rakesh).quantity(1000L).offeredPrice(new BigDecimal("250.00")).offerMessage("Initial offer from seller: ₹ 250.00").offerStatus("REJECTED").createdAt(t).build());
        negotiationOfferRepository.save(NegotiationOffer.builder().negotiation(neg).offeredByUser(sairam).quantity(1000L).offeredPrice(new BigDecimal("235.00")).offerMessage("Counter offer from buyer: ₹ 235.00").offerStatus("REJECTED").createdAt(t.plusHours(2)).build());
        negotiationOfferRepository.save(NegotiationOffer.builder().negotiation(neg).offeredByUser(rakesh).quantity(1000L).offeredPrice(new BigDecimal("245.00")).offerMessage("Counter offer from seller: ₹ 245.00").offerStatus("REJECTED").createdAt(t.plusHours(5)).build());
        negotiationOfferRepository.save(NegotiationOffer.builder().negotiation(neg).offeredByUser(sairam).quantity(1000L).offeredPrice(new BigDecimal("240.00")).offerMessage("Counter offer from buyer: ₹ 240.00").offerStatus("REJECTED").createdAt(t.plusHours(7)).build());
        negotiationOfferRepository.save(NegotiationOffer.builder().negotiation(neg).offeredByUser(rakesh).quantity(1000L).offeredPrice(new BigDecimal("248.00")).offerMessage("Best price offer from seller: ₹ 248.00").offerStatus("REJECTED").createdAt(t.plusDays(1)).build());
        negotiationOfferRepository.save(NegotiationOffer.builder().negotiation(neg).offeredByUser(sairam).quantity(1000L).offeredPrice(new BigDecimal("242.00")).offerMessage("Latest proposal: ₹ 242.00").offerStatus("PENDING").createdAt(t.plusDays(1).plusHours(2)).build());

        negotiationMessageRepository.save(NegotiationMessage.builder().negotiation(neg).senderUser(rakesh).messageText("Initial offer: ₹ 250.00 per share for 1,000 shares.").sentAt(t).build());
        negotiationMessageRepository.save(NegotiationMessage.builder().negotiation(neg).senderUser(sairam).messageText("Counter offer: ₹ 235.00 per share for 1,000 shares.").sentAt(t.plusHours(2)).build());
        negotiationMessageRepository.save(NegotiationMessage.builder().negotiation(neg).senderUser(rakesh).messageText("I can offer ₹ 245.00 per share for 1,000 shares.").sentAt(t.plusHours(5)).build());
        negotiationMessageRepository.save(NegotiationMessage.builder().negotiation(neg).senderUser(sairam).messageText("I can increase to ₹ 240.00 per share for 1,000 shares.").sentAt(t.plusHours(7)).build());
        negotiationMessageRepository.save(NegotiationMessage.builder().negotiation(neg).senderUser(rakesh).messageText("My best price is ₹ 248.00 per share for 1,000 shares.").sentAt(t.plusDays(1)).build());
        negotiationMessageRepository.save(NegotiationMessage.builder().negotiation(neg).senderUser(sairam).messageText("I can do ₹ 242.00 per share for 1,000 shares. Please confirm.").sentAt(t.plusDays(1).plusHours(2)).build());

        if (tradeAgreementRepository.findByAgreementNo("NEG250918001").isEmpty()) {
            tradeAgreementRepository.save(TradeAgreement.builder()
                    .agreementNo("NEG250918001")
                    .negotiation(neg)
                    .buyerUser(sairam)
                    .sellerUser(rakesh)
                    .company(comp)
                    .agreedQuantity(1000L)
                    .agreedPrice(new BigDecimal("242.00"))
                    .agreementStatus("AGREEMENT_READY")
                    .createdAt(OffsetDateTime.now())
                    .build());
        }
    }

    private void seedEscrows(UserAccount indivAccount, UserAccount corpAccount) {
        if (indivAccount == null) return;
        try {
            if (escrowRepository.count() >= 24) {
                log.info("Escrows already seeded in DB (count={}).", escrowRepository.count());
                return;
            }

            log.info("Seeding / checking 24 demo escrows into PostgreSQL database for Sairam (indivAccount)...");

            UserAccount rakesh = findOrCreateUser("rakesh@farmvantara.com", "Rakesh Mehta", "9123456789", "ATG10056");
            UserAccount priya = findOrCreateUser("priya@farmvantara.com", "Priya Sharma", "9123456788", "ATG10072");
            UserAccount vikram = findOrCreateUser("vikram@goeazymart.com", "Vikram Reddy", "9123456787", "ATG10081");
            UserAccount anita = findOrCreateUser("anita@csinterio.com", "Anita Desai", "9123456786", "ATG10063");
            UserAccount suresh = findOrCreateUser("suresh.nair@trienergy.com", "Suresh Nair", "9123456783", "ATG10078");
            UserAccount karan = findOrCreateUser("karan.malhotra@royalone.com", "Karan Malhotra", "9123456782", "ATG10069");
            UserAccount rahul = findOrCreateUser("rahul.verma@atirathgroup.com", "Rahul Verma", "9123456781", "ATG10044");
            UserAccount sneha = findOrCreateUser("sneha.patel@atirathgroup.com", "Sneha Patel", "9123456780", "ATG10052");
            UserAccount manoj = findOrCreateUser("manoj.tiwari@atirathgroup.com", "Manoj Tiwari", "9123456779", "ATG10039");
            UserAccount divya = findOrCreateUser("divya.kapoor@atirathgroup.com", "Divya Kapoor", "9123456778", "ATG10061");
            UserAccount amit = findOrCreateUser("amit.joshi@atirathmining.com", "Amit Joshi", "9123456777", "ATG10048");
            UserAccount pooja = findOrCreateUser("pooja.hegde@atirathrealty.com", "Pooja Hegde", "9123456776", "ATG10085");
            UserAccount neha = findOrCreateUser("neha.kapoor@atirathgroup.com", "Neha Kapoor", "9123456775", "ATG10090");

            record EscrowSeed(String ref, UserAccount buyer, UserAccount seller, BigDecimal amount, String status, OffsetDateTime created) {}
            OffsetDateTime now = OffsetDateTime.now();

            List<EscrowSeed> seeds = List.of(
                    new EscrowSeed("ESC250918001", indivAccount, rakesh, new BigDecimal("242000.00"), "Pending Funding", now.minusHours(4)),
                    new EscrowSeed("ESC250917003", priya, indivAccount, new BigDecimal("95000.00"), "Funds in Escrow", now.minusDays(1)),
                    new EscrowSeed("ESC250916001", vikram, indivAccount, new BigDecimal("470000.00"), "Shares Locked", now.minusDays(2)),
                    new EscrowSeed("ESC250914008", anita, karan, new BigDecimal("248000.00"), "Transfer in Progress", now.minusDays(4)),
                    new EscrowSeed("ESC250912005", indivAccount, neha, new BigDecimal("360000.00"), "Completed", now.minusDays(6)),
                    new EscrowSeed("ESC250910004", rakesh, priya, new BigDecimal("220000.00"), "Completed", now.minusDays(8)),
                    new EscrowSeed("ESC250908002", indivAccount, vikram, new BigDecimal("108000.00"), "Cancelled", now.minusDays(10)),
                    new EscrowSeed("ESC250905001", indivAccount, pooja, new BigDecimal("150000.00"), "Completed", now.minusDays(13)),
                    new EscrowSeed("ESC250904001", indivAccount, rahul, new BigDecimal("190400.00"), "Pending Funding", now.minusDays(14)),
                    new EscrowSeed("ESC250903002", sneha, indivAccount, new BigDecimal("206800.00"), "Pending Funding", now.minusDays(15)),
                    new EscrowSeed("ESC250902003", indivAccount, manoj, new BigDecimal("213500.00"), "Pending Funding", now.minusDays(16)),
                    new EscrowSeed("ESC250901004", pooja, amit, new BigDecimal("172900.00"), "Pending Funding", now.minusDays(17)),
                    new EscrowSeed("ESC250830005", indivAccount, divya, new BigDecimal("313300.00"), "Pending Funding", now.minusDays(18)),
                    new EscrowSeed("ESC250828006", rahul, indivAccount, new BigDecimal("285600.00"), "Funds in Escrow", now.minusDays(20)),
                    new EscrowSeed("ESC250826007", anita, neha, new BigDecimal("121550.00"), "Funds in Escrow", now.minusDays(22)),
                    new EscrowSeed("ESC250824008", indivAccount, karan, new BigDecimal("138750.00"), "Funds in Escrow", now.minusDays(24)),
                    new EscrowSeed("ESC250822009", vikram, priya, new BigDecimal("277200.00"), "Shares Locked", now.minusDays(26)),
                    new EscrowSeed("ESC250820010", neha, indivAccount, new BigDecimal("382400.00"), "Shares Locked", now.minusDays(28)),
                    new EscrowSeed("ESC250818011", indivAccount, amit, new BigDecimal("236900.00"), "Shares Locked", now.minusDays(30)),
                    new EscrowSeed("ESC250816012", karan, indivAccount, new BigDecimal("160650.00"), "Transfer in Progress", now.minusDays(32)),
                    new EscrowSeed("ESC250814013", indivAccount, sneha, new BigDecimal("92000.00"), "Transfer in Progress", now.minusDays(34)),
                    new EscrowSeed("ESC250812014", pooja, vikram, new BigDecimal("295000.00"), "Completed", now.minusDays(36)),
                    new EscrowSeed("ESC250810015", indivAccount, rahul, new BigDecimal("302000.00"), "Completed", now.minusDays(38)),
                    new EscrowSeed("ESC250808016", amit, priya, new BigDecimal("140000.00"), "Cancelled", now.minusDays(40))
            );

            for (EscrowSeed s : seeds) {
                if (escrowRepository.findByEscrowReference(s.ref).isPresent()) {
                    continue;
                }
                escrowRepository.save(Escrow.builder()
                        .escrowReference(s.ref)
                        .buyerUser(s.buyer)
                        .sellerUser(s.seller)
                        .amount(s.amount)
                        .escrowStatus(s.status)
                        .createdAt(s.created)
                        .releasedAt("Completed".equalsIgnoreCase(s.status) ? s.created.plusDays(2) : null)
                        .build());
            }
            log.info("-> Successfully seeded 24 escrows in PostgreSQL database");
        } catch (Exception e) {
            log.warn("Escrow seeding error: {}", e.getMessage(), e);
        }
    }

    private void seedMarketCompanies(UserAccount buyer, UserAccount seller) {
        if (marketCompanyRepository.count() > 0) {
            log.info("Market companies already seeded (count={}). Checking missing sub-data...", marketCompanyRepository.count());
            seedMissingCompanySubData();
            broadcastService.refreshCompanies();
            return;
        }

        log.info("Seeding Atirath Group 7 tradable companies, fundamentals & initial price histories...");

        record CompanySeed(String code, String name, String symbol, String sector, BigDecimal price,
                           String desc, String ceo, String hq, int year, BigDecimal pe, BigDecimal eps,
                           BigDecimal roe, BigDecimal divYield, Long issuedShares, Long availShares) {}

        List<CompanySeed> seeds = List.of(
                new CompanySeed("AHIL", "Atirath Holdings India Limited", "ATG-H", "Diversified", new BigDecimal("245.00"),
                        "Flagship apex investment holding enterprise of Atirath Group.", "Rajesh Atirath", "Hyderabad, Telangana", 2012,
                        new BigDecimal("18.5"), new BigDecimal("45.95"), new BigDecimal("19.2"), new BigDecimal("1.80"), 10000000L, 2500000L),
                new CompanySeed("ATG-TEC", "Atirath Technologies Ltd", "ATG-T", "Information Technology", new BigDecimal("1240.80"),
                        "Enterprise AI solutions, cloud infra, and mission-critical systems.", "Ananya Sharma", "Bengaluru, Karnataka", 2016,
                        new BigDecimal("28.6"), new BigDecimal("43.38"), new BigDecimal("24.8"), new BigDecimal("0.85"), 8000000L, 1800000L),
                new CompanySeed("ATG-ENE", "Atirath Green Energy Ltd", "ATG-E", "Renewable Energy", new BigDecimal("312.40"),
                        "Solar, hybrid wind parks, and next-gen green hydrogen generation.", "Vikramaditya Roy", "Ahmedabad, Gujarat", 2018,
                        new BigDecimal("22.1"), new BigDecimal("14.13"), new BigDecimal("15.6"), new BigDecimal("1.10"), 15000000L, 4200000L),
                new CompanySeed("ATG-FIN", "Atirath Financial Services Ltd", "ATG-F", "Financial Services", new BigDecimal("580.00"),
                        "Institutional escrow, wealth management, asset custody, and NBFC.", "Sunita Menon", "Mumbai, Maharashtra", 2015,
                        new BigDecimal("14.8"), new BigDecimal("39.18"), new BigDecimal("21.5"), new BigDecimal("2.25"), 6500000L, 1200000L),
                new CompanySeed("ATG-LOG", "Atirath Logistics & Ports Ltd", "ATG-L", "Logistics & Infra", new BigDecimal("425.60"),
                        "Multimodal freight, cold-chain warehouses, and inland container depots.", "Karthik Verma", "Chennai, Tamil Nadu", 2017,
                        new BigDecimal("19.7"), new BigDecimal("21.60"), new BigDecimal("17.4"), new BigDecimal("1.60"), 9000000L, 2100000L),
                new CompanySeed("ATG-MIN", "Atirath Mining & Minerals", "ATG-M", "Metals & Mining", new BigDecimal("189.20"),
                        "Rare earth extraction, high-grade graphite, and battery-grade minerals.", "Ramesh Kulkarni", "Nagpur, Maharashtra", 2014,
                        new BigDecimal("11.3"), new BigDecimal("16.74"), new BigDecimal("18.9"), new BigDecimal("3.10"), 12000000L, 3500000L),
                new CompanySeed("ATG-REA", "Atirath Realty & Infra Ltd", "ATG-R", "Real Estate & Infra", new BigDecimal("765.10"),
                        "Commercial SEZ IT parks, smart townships, and luxury commercial estates.", "Deepika Rao", "Hyderabad, Telangana", 2013,
                        new BigDecimal("16.2"), new BigDecimal("47.22"), new BigDecimal("14.8"), new BigDecimal("1.80"), 7500000L, 1600000L)
        );

        int tradeIndex = 1;
        for (CompanySeed cs : seeds) {
            MarketCompany comp = marketCompanyRepository.save(MarketCompany.builder()
                    .companyCode(cs.code)
                    .companyName(cs.name)
                    .symbol(cs.symbol)
                    .sector(cs.sector)
                    .description(cs.desc)
                    .status("ACTIVE")
                    .foundedDate(LocalDate.of(cs.year, 1, 15))
                    .headquarters(cs.hq)
                    .websiteUrl("https://atirathgroup.com/" + cs.symbol.toLowerCase())
                    .issuedShares(cs.issuedShares)
                    .availableShares(cs.availShares)
                    .build());

            // 1. Seed Intraday & Daily Price History
            BigDecimal prevClose = cs.price.multiply(new BigDecimal("0.991")).setScale(2, RoundingMode.HALF_UP);
            BigDecimal open = prevClose.add(new BigDecimal("0.50"));
            BigDecimal high = cs.price.multiply(new BigDecimal("1.018")).setScale(2, RoundingMode.HALF_UP);
            BigDecimal low = cs.price.multiply(new BigDecimal("0.985")).setScale(2, RoundingMode.HALF_UP);

            // Previous Day Close
            priceHistoryRepository.save(MarketPriceHistory.builder()
                    .company(comp)
                    .intervalType("INTRADAY")
                    .priceTime(OffsetDateTime.now().minusHours(24))
                    .openPrice(open.subtract(new BigDecimal("2.00")))
                    .highPrice(high.subtract(new BigDecimal("1.00")))
                    .lowPrice(low.subtract(new BigDecimal("2.00")))
                    .closePrice(prevClose)
                    .volumeShares(42000L)
                    .turnoverValue(prevClose.multiply(new BigDecimal("42000")).setScale(2, RoundingMode.HALF_UP))
                    .build());

            // Today's Intraday Latest
            priceHistoryRepository.save(MarketPriceHistory.builder()
                    .company(comp)
                    .intervalType("INTRADAY")
                    .priceTime(OffsetDateTime.now())
                    .openPrice(open)
                    .highPrice(high)
                    .lowPrice(low)
                    .closePrice(cs.price)
                    .volumeShares(35800L)
                    .turnoverValue(cs.price.multiply(new BigDecimal("35800")).setScale(2, RoundingMode.HALF_UP))
                    .build());

            // Daily Candle
            priceHistoryRepository.save(MarketPriceHistory.builder()
                    .company(comp)
                    .intervalType("DAY")
                    .priceTime(OffsetDateTime.now())
                    .openPrice(open)
                    .highPrice(high)
                    .lowPrice(low)
                    .closePrice(cs.price)
                    .volumeShares(35800L)
                    .turnoverValue(cs.price.multiply(new BigDecimal("35800")).setScale(2, RoundingMode.HALF_UP))
                    .build());

            // 2. Leadership
            leadershipRepository.save(CompanyLeadership.builder()
                    .company(comp)
                    .personName(cs.ceo)
                    .designation("Managing Director & CEO")
                    .displayOrder(1)
                    .isActive(true)
                    .build());

            leadershipRepository.save(CompanyLeadership.builder()
                    .company(comp)
                    .personName("P. Sundaram")
                    .designation("Chief Financial Officer")
                    .displayOrder(2)
                    .isActive(true)
                    .build());

            // 3. Highlights
            highlightRepository.save(CompanyHighlight.builder()
                    .company(comp)
                    .highlightText("Consistent double-digit CAGR profit growth over 5 financial years.")
                    .displayOrder(1)
                    .isActive(true)
                    .build());

            highlightRepository.save(CompanyHighlight.builder()
                    .company(comp)
                    .highlightText("AA+ rated balance sheet with conservative leverage ratio.")
                    .displayOrder(2)
                    .isActive(true)
                    .build());

            // 4. Shareholding
            shareholdingRepository.save(CompanyShareholding.builder()
                    .company(comp)
                    .holderCategory("PROMOTERS")
                    .sharesHeld((long) (cs.issuedShares * 0.68))
                    .percentage(new BigDecimal("68.00"))
                    .asOfDate(LocalDate.now())
                    .build());

            shareholdingRepository.save(CompanyShareholding.builder()
                    .company(comp)
                    .holderCategory("EMPLOYEES")
                    .sharesHeld((long) (cs.issuedShares * 0.22))
                    .percentage(new BigDecimal("22.00"))
                    .asOfDate(LocalDate.now())
                    .build());

            shareholdingRepository.save(CompanyShareholding.builder()
                    .company(comp)
                    .holderCategory("GROUP_COMPANIES")
                    .sharesHeld((long) (cs.issuedShares * 0.10))
                    .percentage(new BigDecimal("10.00"))
                    .asOfDate(LocalDate.now())
                    .build());

            // 5. Financial Ratios
            financialRatioRepository.save(CompanyFinancialRatio.builder()
                    .company(comp)
                    .financialYear("FY2025-26")
                    .peRatio(cs.pe)
                    .eps(cs.eps)
                    .bookValue(cs.price.divide(new BigDecimal("2.5"), 2, RoundingMode.HALF_UP))
                    .priceToBook(new BigDecimal("2.50"))
                    .debtToEquity(new BigDecimal("0.42"))
                    .currentRatio(new BigDecimal("1.85"))
                    .roe(cs.roe)
                    .roce(cs.roe.multiply(new BigDecimal("1.1")).setScale(2, RoundingMode.HALF_UP))
                    .dividendYield(cs.divYield)
                    .netProfitMargin(new BigDecimal("18.40"))
                    .ebitdaMargin(new BigDecimal("26.80"))
                    .build());

            // 6. Quarterly Financials
            quarterlyFinancialRepository.save(CompanyQuarterlyFinancial.builder()
                    .company(comp)
                    .financialYear("FY25")
                    .periodLabel("Q3 FY25")
                    .revenue(new BigDecimal("480.50"))
                    .ebitda(new BigDecimal("128.80"))
                    .netProfit(new BigDecimal("88.40"))
                    .ebitdaMargin(new BigDecimal("26.80"))
                    .build());

            quarterlyFinancialRepository.save(CompanyQuarterlyFinancial.builder()
                    .company(comp)
                    .financialYear("FY25")
                    .periodLabel("Q2 FY25")
                    .revenue(new BigDecimal("445.10"))
                    .ebitda(new BigDecimal("115.60"))
                    .netProfit(new BigDecimal("79.20"))
                    .ebitdaMargin(new BigDecimal("25.90"))
                    .build());

            // 7. Seed Initial Trade with matching Buy and Sell Orders
            MarketOrder buyOrder = orderRepository.save(MarketOrder.builder()
                    .orderNo(String.format("ORD-BUY-%s-%03d", cs.symbol, tradeIndex))
                    .userAccount(buyer)
                    .company(comp)
                    .orderSide("BUY")
                    .orderType("LIMIT")
                    .quantity(100L)
                    .pricePerShare(cs.price)
                    .orderValue(cs.price.multiply(new BigDecimal("100")))
                    .status("EXECUTED")
                    .build());

            MarketOrder sellOrder = orderRepository.save(MarketOrder.builder()
                    .orderNo(String.format("ORD-SEL-%s-%03d", cs.symbol, tradeIndex))
                    .userAccount(seller)
                    .company(comp)
                    .orderSide("SELL")
                    .orderType("LIMIT")
                    .quantity(100L)
                    .pricePerShare(cs.price)
                    .orderValue(cs.price.multiply(new BigDecimal("100")))
                    .status("EXECUTED")
                    .build());

            tradeRepository.save(MarketTrade.builder()
                    .tradeNo(String.format("TRD-%s-INIT%02d", cs.symbol, tradeIndex++))
                    .company(comp)
                    .buyOrderId(buyOrder.getOrderId())
                    .sellOrderId(sellOrder.getOrderId())
                    .buyerUser(buyer)
                    .sellerUser(seller)
                    .quantity(100L)
                    .tradePrice(cs.price)
                    .tradeValue(cs.price.multiply(new BigDecimal("100")).setScale(2, RoundingMode.HALF_UP))
                    .executedAt(OffsetDateTime.now().minusMinutes(tradeIndex * 15L))
                    .status("EXECUTED")
                    .build());
        }

        log.info("Finished seeding 7 market companies with full fundamentals, price history, and trades.");
        seedMissingCompanySubData();
        broadcastService.refreshCompanies();
    }

    private void seedMissingCompanySubData() {
        List<MarketCompany> companies = marketCompanyRepository.findAll();
        for (MarketCompany comp : companies) {
            Long cid = comp.getCompanyId();
            String sym = comp.getSymbol();

            BigDecimal anchorPrice = switch (sym != null ? sym.toUpperCase() : "") {
                case "ATG-H" -> new BigDecimal("245.00");
                case "ATG-T" -> new BigDecimal("1240.80");
                case "ATG-E" -> new BigDecimal("312.40");
                case "ATG-F" -> new BigDecimal("580.00");
                case "ATG-L" -> new BigDecimal("425.60");
                case "ATG-M" -> new BigDecimal("189.20");
                case "ATG-R" -> new BigDecimal("765.10");
                default -> new BigDecimal("245.00");
            };

            // 1. Backfill Annual Financials (5 financial years) if empty
            if (annualFinancialRepository.findByCompany_CompanyIdOrderByFinancialYearDesc(cid).isEmpty()) {
                BigDecimal scaleFactor = anchorPrice.divide(new BigDecimal("245.00"), 2, RoundingMode.HALF_UP)
                        .max(new BigDecimal("0.65"));
                CompanyFinancialRatio latestRatio = financialRatioRepository
                        .findTopByCompany_CompanyIdOrderByFinancialYearDesc(cid).orElse(null);

                List<String> years = List.of("FY 2021", "FY 2022", "FY 2023", "FY 2024", "FY 2025");
                double[] baseRev = {320, 410, 520, 620, 720};
                double[] baseEbitda = {90, 120, 160, 190, 230};
                double[] basePat = {40, 55, 68, 75, 95};
                double[] baseAssets = {980, 1120, 1290, 1450, 1680};
                double[] baseEquity = {540, 620, 710, 820, 940};

                for (int i = 0; i < years.size(); i++) {
                    BigDecimal rev = BigDecimal.valueOf(baseRev[i]).multiply(scaleFactor).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal ebitda = BigDecimal.valueOf(baseEbitda[i]).multiply(scaleFactor).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal pat = BigDecimal.valueOf(basePat[i]).multiply(scaleFactor).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal ebitdaMargin = ebitda.divide(rev, 4, RoundingMode.HALF_UP).multiply(new BigDecimal("100")).setScale(1, RoundingMode.HALF_UP);
                    BigDecimal patMargin = pat.divide(rev, 4, RoundingMode.HALF_UP).multiply(new BigDecimal("100")).setScale(1, RoundingMode.HALF_UP);
                    BigDecimal assets = BigDecimal.valueOf(baseAssets[i] * 10000000.0).multiply(scaleFactor).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal equity = BigDecimal.valueOf(baseEquity[i] * 10000000.0).multiply(scaleFactor).setScale(2, RoundingMode.HALF_UP);

                    annualFinancialRepository.save(CompanyAnnualFinancial.builder()
                            .company(comp)
                            .financialYear(years.get(i))
                            .periodEndDate(LocalDate.of(2021 + i, 3, 31))
                            .revenue(rev)
                            .ebitda(ebitda)
                            .ebitdaMargin(ebitdaMargin)
                            .netProfit(pat)
                            .netProfitMargin(patMargin)
                            .totalAssets(assets)
                            .totalEquity(equity)
                            .debtToEquity(latestRatio != null && latestRatio.getDebtToEquity() != null ? latestRatio.getDebtToEquity() : new BigDecimal("0.42"))
                            .currentRatio(latestRatio != null && latestRatio.getCurrentRatio() != null ? latestRatio.getCurrentRatio() : new BigDecimal("1.86"))
                            .roe(latestRatio != null && latestRatio.getRoe() != null ? latestRatio.getRoe() : new BigDecimal("12.80"))
                            .roce(latestRatio != null && latestRatio.getRoce() != null ? latestRatio.getRoce() : new BigDecimal("15.40"))
                            .eps(latestRatio != null && latestRatio.getEps() != null ? latestRatio.getEps() : new BigDecimal("7.50"))
                            .peRatio(latestRatio != null && latestRatio.getPeRatio() != null ? latestRatio.getPeRatio() : new BigDecimal("18.50"))
                            .bookValue(latestRatio != null && latestRatio.getBookValue() != null ? latestRatio.getBookValue() : new BigDecimal("82.40"))
                            .priceToBook(latestRatio != null && latestRatio.getPriceToBook() != null ? latestRatio.getPriceToBook() : new BigDecimal("2.50"))
                            .dividendYield(latestRatio != null && latestRatio.getDividendYield() != null ? latestRatio.getDividendYield() : new BigDecimal("1.80"))
                            .build());
                }
            }

            // 2. Backfill Company Documents if empty
            if (documentRepository.findByCompany_CompanyIdOrderByPeriodDateDesc(cid).isEmpty()) {
                record DocSeed(String name, String category, LocalDate date, long sizeBytes, String mime, boolean verified) {}
                List<DocSeed> docSeeds = List.of(
                        new DocSeed("Annual Report FY 2024", "Annual Reports", LocalDate.of(2025, 3, 31), 4404019L, "application/pdf", true),
                        new DocSeed("Q1 FY2025 Financial Results", "Financial Statements", LocalDate.of(2025, 6, 30), 1887436L, "application/pdf", true),
                        new DocSeed("Investor Presentation FY25", "Investor Presentations", LocalDate.of(2025, 5, 15), 6815744L, "application/vnd.ms-powerpoint", true),
                        new DocSeed("Notice of Annual General Meeting", "Board Announcements", LocalDate.of(2025, 4, 12), 1153433L, "application/pdf", true),
                        new DocSeed("Corporate Governance Report", "Policies & Governance", LocalDate.of(2025, 3, 31), 2411724L, "application/pdf", true),
                        new DocSeed("Shareholding Pattern Report", "Shareholder Information", LocalDate.of(2025, 6, 30), 943718L, "application/pdf", true),
                        new DocSeed("Financial Highlights (Excel)", "Financial Statements", LocalDate.of(2025, 6, 30), 1258291L, "application/vnd.ms-excel", true),
                        new DocSeed("ESG & Sustainability Report", "Others", LocalDate.of(2025, 3, 31), 3774873L, "application/pdf", true),
                        new DocSeed("Related Party Transactions Disclosure", "Regulatory Filings", LocalDate.of(2025, 3, 31), 1468006L, "application/pdf", true),
                        new DocSeed("Dividend Distribution Announcement", "Board Announcements", LocalDate.of(2025, 8, 20), 734003L, "application/pdf", true)
                );
                for (DocSeed ds : docSeeds) {
                    CompanyDocument saved = documentRepository.save(CompanyDocument.builder()
                            .company(comp)
                            .documentName(ds.name)
                            .category(ds.category)
                            .periodDate(ds.date)
                            .fileUrl("PENDING")
                            .fileSizeBytes(ds.sizeBytes)
                            .mimeType(ds.mime)
                            .isVerified(ds.verified)
                            .build());
                    saved.setFileUrl("/api/v1/market/companies/" + cid + "/documents/" + saved.getDocumentId() + "/download");
                    documentRepository.save(saved);
                }
            }

            // 3. Backfill Company Announcements if empty
            if (announcementRepository.findByCompany_CompanyIdOrderByAnnouncementDateDesc(cid).isEmpty()) {
                List<CompanyDocument> docs = documentRepository.findByCompany_CompanyIdOrderByPeriodDateDesc(cid);
                CompanyDocument linkedDoc = docs.isEmpty() ? null : docs.get(0);

                announcementRepository.saveAll(List.of(
                        CompanyAnnouncement.builder()
                                .company(comp)
                                .title("Board Approves Strategic Capacity Expansion for " + comp.getCompanyName())
                                .description("Board of directors approved internal capital allocation for growth projects.")
                                .announcementType("BOARD")
                                .announcementDate(LocalDate.now().minusDays(6))
                                .document(linkedDoc)
                                .status("PUBLISHED")
                                .build(),
                        CompanyAnnouncement.builder()
                                .company(comp)
                                .title("Quarterly Financial Results Declared")
                                .description("Reviewed unaudited financial statements for the latest quarter.")
                                .announcementType("RESULT")
                                .announcementDate(LocalDate.now().minusDays(14))
                                .document(linkedDoc)
                                .status("PUBLISHED")
                                .build(),
                        CompanyAnnouncement.builder()
                                .company(comp)
                                .title("Dividend & Shareholder Update Announced")
                                .description("Declared interim dividend and updated shareholder disclosure records.")
                                .announcementType("DIVIDEND")
                                .announcementDate(LocalDate.now().minusDays(28))
                                .document(linkedDoc)
                                .status("PUBLISHED")
                                .build(),
                        CompanyAnnouncement.builder()
                                .company(comp)
                                .title("Operational Excellence & Sustainability Milestone")
                                .description("Achieved quarterly operating targets across group divisions.")
                                .announcementType("STRATEGIC")
                                .announcementDate(LocalDate.now().minusDays(45))
                                .document(linkedDoc)
                                .status("PUBLISHED")
                                .build()
                ));
            }

            // 4. Backfill OHLC Price History candles across INTRADAY, DAY, WEEK, MONTH if sparse (< 10 points)
            seedIntervalCandlesIfSparse(comp, "INTRADAY", anchorPrice, 36, 15L);
            seedIntervalCandlesIfSparse(comp, "DAY", anchorPrice, 30, 1440L);
            seedIntervalCandlesIfSparse(comp, "WEEK", anchorPrice, 26, 10080L);
            seedIntervalCandlesIfSparse(comp, "MONTH", anchorPrice, 24, 43200L);
        }
        log.info("Verified & backfilled sub-data (annual financials, documents, announcements, OHLC charts) for {} companies.", companies.size());
    }

    private void seedIntervalCandlesIfSparse(MarketCompany comp, String intervalType, BigDecimal targetClose, int count, long stepMinutes) {
        List<MarketPriceHistory> existing = priceHistoryRepository
                .findByCompany_CompanyIdAndIntervalTypeOrderByPriceTimeAsc(comp.getCompanyId(), intervalType);

        // Clean legacy Oct-12/Oct-13 outliers so charts remain contiguous and scaled to live prices
        if (!existing.isEmpty()) {
            OffsetDateTime latestTime = existing.get(existing.size() - 1).getPriceTime();
            double target = targetClose.doubleValue();
            List<MarketPriceHistory> staleOutliers = existing.stream()
                    .filter(p -> {
                        boolean disconnectedIntraday = "INTRADAY".equalsIgnoreCase(intervalType)
                                && latestTime != null
                                && p.getPriceTime() != null
                                && p.getPriceTime().isBefore(latestTime.minusHours(36));
                        double close = p.getClosePrice() != null ? p.getClosePrice().doubleValue() : target;
                        boolean priceOutlier = target > 0 && (close > target * 1.65 || close < target * 0.35);
                        return disconnectedIntraday || priceOutlier;
                    })
                    .toList();
            if (!staleOutliers.isEmpty()) {
                priceHistoryRepository.deleteAll(staleOutliers);
                existing = priceHistoryRepository
                        .findByCompany_CompanyIdAndIntervalTypeOrderByPriceTimeAsc(comp.getCompanyId(), intervalType);
            }
        }

        if (existing.size() >= 10) {
            return;
        }

        double endPrice = targetClose.doubleValue();
        double startPrice = "ATG-H".equalsIgnoreCase(comp.getSymbol()) && "INTRADAY".equals(intervalType)
                ? 210.00
                : endPrice * 0.90;
        long seed = comp.getCompanyId() * 31L + intervalType.hashCode();
        OffsetDateTime now = OffsetDateTime.now();

        double curOpen = startPrice;
        List<MarketPriceHistory> batch = new java.util.ArrayList<>();
        for (int i = 0; i < count; i++) {
            double progress = (double) i / Math.max(1, count - 1);
            double wave = Math.sin(progress * Math.PI * 3.2 + (seed % 7)) * (endPrice * 0.025);
            double close = (i == count - 1)
                    ? endPrice
                    : Math.max(5.0, startPrice + (endPrice - startPrice) * progress + wave);
            double wick = Math.max(Math.abs(close - curOpen) * 0.55, endPrice * 0.004);
            double high = Math.max(curOpen, close) + wick;
            double low = Math.max(1.0, Math.min(curOpen, close) - wick * 0.85);
            long vol = 3500L + ((i * 733L + Math.abs(seed)) % 18500L);

            BigDecimal o = BigDecimal.valueOf(curOpen).setScale(2, RoundingMode.HALF_UP);
            BigDecimal c = BigDecimal.valueOf(close).setScale(2, RoundingMode.HALF_UP);
            BigDecimal h = BigDecimal.valueOf(high).max(o).max(c).setScale(2, RoundingMode.HALF_UP);
            BigDecimal l = BigDecimal.valueOf(low).min(o).min(c).setScale(2, RoundingMode.HALF_UP);

            batch.add(MarketPriceHistory.builder()
                    .company(comp)
                    .intervalType(intervalType)
                    .priceTime(now.minusMinutes((long) (count - 1 - i) * stepMinutes))
                    .openPrice(o)
                    .highPrice(h)
                    .lowPrice(l)
                    .closePrice(c)
                    .volumeShares(vol)
                    .turnoverValue(c.multiply(BigDecimal.valueOf(vol)).setScale(2, RoundingMode.HALF_UP))
                    .build());

            curOpen = close;
        }
        priceHistoryRepository.saveAll(batch);
    }
}
