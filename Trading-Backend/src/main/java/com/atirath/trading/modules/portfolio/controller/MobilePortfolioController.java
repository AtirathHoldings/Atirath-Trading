package com.atirath.trading.modules.portfolio.controller;

import com.atirath.trading.common.ApiResponse;
import com.atirath.trading.config.JwtTokenProvider;
import com.atirath.trading.modules.portfolio.dto.PortfolioPnlResponseDto;
import com.atirath.trading.modules.portfolio.dto.mobile.MobilePortfolioDto;
import com.atirath.trading.modules.portfolio.service.MobilePortfolioService;
import com.atirath.trading.modules.portfolio.service.PortfolioService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/api/v1/portfolio/mobile")
@RequiredArgsConstructor
@Tag(name = "Mobile Portfolio API", description = "Dedicated mobile endpoint delivering complete real portfolio data for Flutter portfolio_screen, portfolio_overview_screen, and my_holdings_screen")
public class MobilePortfolioController {

    private final MobilePortfolioService mobilePortfolioService;
    private final PortfolioService portfolioService;
    private final JwtTokenProvider jwtTokenProvider;

    @GetMapping
    @Operation(summary = "Get Mobile Portfolio Data",
            description = "Returns real per-user portfolio summary metrics, company allocations, holdings details with sparklines, and user orders.")
    public ResponseEntity<ApiResponse<MobilePortfolioDto>> getMobilePortfolio(
            @RequestHeader(value = "Authorization", required = false) String authHeader) {

        Long userId = extractUserId(authHeader);
        MobilePortfolioDto dto = mobilePortfolioService.getMobilePortfolio(userId);
        return ResponseEntity.ok(ApiResponse.success(dto, "Mobile portfolio data retrieved successfully"));
    }

    @GetMapping("/pnl-report")
    @Operation(summary = "Get Mobile P&L Report",
            description = "Returns real per-user P&L metrics, trend chart data, P&L summary breakdown, and company-wise P&L rows for mobile pl_report_screen.")
    public ResponseEntity<ApiResponse<PortfolioPnlResponseDto>> getMobilePnlReport(
            @Parameter(description = "P&L Tab: Company-wise P&L, Realized P&L, Unrealized P&L, Sector-wise, Monthly Summary")
            @RequestParam(required = false, defaultValue = "Company-wise P&L") String tab,
            @Parameter(description = "Company filter")
            @RequestParam(required = false, defaultValue = "ALL") String company,
            @Parameter(description = "Sector filter")
            @RequestParam(required = false, defaultValue = "ALL") String sector,
            @Parameter(description = "Date range")
            @RequestParam(required = false) String dateRange,
            @RequestHeader(value = "Authorization", required = false) String authHeader) {

        Long userId = extractUserId(authHeader);
        PortfolioPnlResponseDto dto = portfolioService.getPnlReport(userId, tab, company, sector, dateRange);
        return ResponseEntity.ok(ApiResponse.success(dto, "Mobile P&L report retrieved successfully"));
    }

    private Long extractUserId(String authHeader) {
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            try {
                String token = authHeader.substring(7).trim();
                return jwtTokenProvider.getUserIdFromToken(token);
            } catch (Exception e) {
                log.debug("[MobilePortfolioController] Could not parse JWT: {}", e.getMessage());
            }
        }
        return null;
    }
}
