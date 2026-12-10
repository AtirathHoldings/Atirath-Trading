package com.atirath.trading.modules.externalrequest.service;

import com.atirath.trading.modules.externalrequest.dto.*;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ExternalRequestService {

    private final Map<String, ExternalAccessRequestDto> requestStore = new ConcurrentHashMap<>();
    private final Map<String, List<KycDocumentDto>> kycDocStore = new ConcurrentHashMap<>();
    private final Map<String, List<ChecklistItemDto>> checklistStore = new ConcurrentHashMap<>();
    private final Map<String, List<VerificationHistoryItemDto>> historyStore = new ConcurrentHashMap<>();
    private final Map<String, List<ActivityDto>> activityStore = new ConcurrentHashMap<>();
    private final AtomicLong requestIdCounter = new AtomicLong(47);
    private final AtomicLong noteIdCounter = new AtomicLong(10);
    private final AtomicLong docIdCounter = new AtomicLong(200);

    private static final DateTimeFormatter DISPLAY_DT_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");

    @PostConstruct
    public void init() {
        log.info("ExternalRequestService initialized.");
    }

    // --- List & Search Requests ---
    public List<ExternalRequestListItemDto> getAllRequests(String search, String status) {
        return requestStore.values().stream()
                .filter(r -> {
                    if (status != null && !status.trim().isEmpty() && !status.equalsIgnoreCase("ALL")) {
                        if (!r.getStatus().equalsIgnoreCase(status.trim()) &&
                            !r.getStatusBadge().equalsIgnoreCase(status.trim())) {
                            return false;
                        }
                    }
                    if (search != null && !search.trim().isEmpty()) {
                        String query = search.toLowerCase().trim();
                        boolean matchesName = r.getFullName() != null && r.getFullName().toLowerCase().contains(query);
                        boolean matchesCompany = r.getCompanyName() != null && r.getCompanyName().toLowerCase().contains(query);
                        boolean matchesEmail = r.getEmail() != null && r.getEmail().toLowerCase().contains(query);
                        boolean matchesReqId = r.getRequestId() != null && r.getRequestId().toLowerCase().contains(query);
                        return matchesName || matchesCompany || matchesEmail || matchesReqId;
                    }
                    return true;
                })
                .sorted((a, b) -> b.getRequestId().compareTo(a.getRequestId()))
                .map(this::mapToListItem)
                .collect(Collectors.toList());
    }

    private ExternalRequestListItemDto mapToListItem(ExternalAccessRequestDto r) {
        return ExternalRequestListItemDto.builder()
                .requestId(r.getRequestId())
                .fullName(r.getFullName())
                .email(r.getEmail())
                .mobileNumber(r.getMobileNumber())
                .companyName(r.getCompanyName())
                .designation(r.getDesignation())
                .industry(r.getIndustry())
                .status(r.getStatus())
                .statusBadge(r.getStatusBadge())
                .submittedOn(r.getSubmittedOn())
                .lastUpdated(r.getLastUpdated())
                .avatarInitials(r.getAvatarInitials())
                .requestedAccess(r.getRequestedAccess())
                .build();
    }

    // --- Get Single Request Detail ---
    public ExternalAccessRequestDto getRequestById(String requestId) {
        ExternalAccessRequestDto dto = requestStore.get(requestId);
        if (dto == null) {
            throw new NoSuchElementException("External Member Request not found: " + requestId);
        }
        return dto;
    }

    // --- Create / Submit New Request ---
    public ExternalAccessRequestDto submitRequest(SubmitExternalAccessRequestDto input, boolean isDraft) {
        String newId = "REQ-2026-" + String.format("%05d", requestIdCounter.incrementAndGet());
        String nowFormatted = LocalDateTime.now().format(DISPLAY_DT_FMT);

        String initials = "EM";
        if (input.getFullName() != null && !input.getFullName().trim().isEmpty()) {
            String[] parts = input.getFullName().trim().split("\\s+");
            if (parts.length >= 2) {
                initials = ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase();
            } else if (parts[0].length() >= 2) {
                initials = parts[0].substring(0, 2).toUpperCase();
            }
        }

        String status = isDraft ? "DRAFT" : "SUBMITTED";
        String statusBadge = isDraft ? "Draft" : "Submitted";

        List<TimelineStepDto> timeline = new ArrayList<>();
        timeline.add(TimelineStepDto.builder()
                .stepNumber(1)
                .title("Request Submitted")
                .description(isDraft ? "Request saved as draft" : "Applicant submitted the access request.")
                .timestamp(nowFormatted)
                .actor(input.getFullName())
                .state(isDraft ? "IN_PROGRESS" : "COMPLETED")
                .build());
        timeline.add(TimelineStepDto.builder()
                .stepNumber(2)
                .title("Under Review")
                .description("Application awaiting review.")
                .timestamp("-")
                .actor("-")
                .state("PENDING")
                .build());
        timeline.add(TimelineStepDto.builder()
                .stepNumber(3)
                .title("KYC Pending")
                .description("Document verification pending.")
                .timestamp("-")
                .actor("-")
                .state("PENDING")
                .build());
        timeline.add(TimelineStepDto.builder()
                .stepNumber(4)
                .title("Verification")
                .description("Final compliance verification.")
                .timestamp("-")
                .actor("-")
                .state("PENDING")
                .build());
        timeline.add(TimelineStepDto.builder()
                .stepNumber(5)
                .title("Approved / Rejected")
                .description("Decision decision pending.")
                .timestamp("-")
                .actor("-")
                .state("PENDING")
                .build());

        ExternalAccessRequestDto request = ExternalAccessRequestDto.builder()
                .requestId(newId)
                .status(status)
                .statusBadge(statusBadge)
                .source("Web Application")
                .submittedOn(nowFormatted)
                .lastUpdated(nowFormatted)
                .fullName(input.getFullName())
                .dateOfBirth(input.getDateOfBirth())
                .email(input.getEmail())
                .mobileNumber(input.getMobileNumber())
                .panNumber(input.getPanNumber())
                .aadhaarNumber(input.getAadhaarNumber())
                .address(input.getAddress())
                .nationality(input.getNationality() != null ? input.getNationality() : "Indian")
                .occupation(input.getOccupation() != null ? input.getOccupation() : "Professional")
                .experience(input.getExperience() != null ? input.getExperience() : "5+ Years")
                .linkedInProfile(input.getLinkedInProfile())
                .avatarInitials(initials)
                .companyName(input.getCompanyName())
                .industry(input.getIndustry())
                .companyType(input.getCompanyType() != null ? input.getCompanyType() : "Private Limited")
                .designation(input.getDesignation())
                .companyPan(input.getCompanyPan())
                .registrationNumber(input.getRegistrationNumber())
                .companyAddress(input.getCompanyAddress())
                .companyWebsite(input.getCompanyWebsite())
                .purposeOfRequest(input.getPurposeOfRequest())
                .requestedAccess(input.getRequestedAccess() != null ? input.getRequestedAccess() : new ArrayList<>())
                .expectedInvestmentRange(input.getExpectedInvestmentRange())
                .investmentPurpose(input.getInvestmentPurpose())
                .sourceOfFunds(input.getSourceOfFunds())
                .annualIncomeRange(input.getAnnualIncomeRange())
                .timeline(timeline)
                .notes(new ArrayList<>())
                .build();

        requestStore.put(newId, request);

        // Auto-seed default KYC docs for verification
        List<KycDocumentDto> docs = new ArrayList<>();
        if (input.getPanNumber() != null) {
            docs.add(KycDocumentDto.builder()
                    .id(docIdCounter.incrementAndGet())
                    .category("IDENTITY_DOCUMENT")
                    .documentType("PAN Card")
                    .documentNumber(input.getPanNumber())
                    .holderName(input.getFullName())
                    .status("Under Review")
                    .submittedOn(nowFormatted)
                    .build());
        }
        if (input.getAadhaarNumber() != null) {
            docs.add(KycDocumentDto.builder()
                    .id(docIdCounter.incrementAndGet())
                    .category("IDENTITY_DOCUMENT")
                    .documentType("Aadhaar Card")
                    .documentNumber(input.getAadhaarNumber())
                    .holderName(input.getFullName())
                    .status("Under Review")
                    .submittedOn(nowFormatted)
                    .build());
        }
        if (input.getCompanyName() != null) {
            docs.add(KycDocumentDto.builder()
                    .id(docIdCounter.incrementAndGet())
                    .category("ORGANIZATION_DOCUMENT")
                    .documentType("Certificate of Incorporation")
                    .companyName(input.getCompanyName())
                    .registrationNumber(input.getRegistrationNumber())
                    .status("Under Review")
                    .submittedOn(nowFormatted)
                    .build());
        }
        kycDocStore.put(newId, docs);

        // Checklist
        List<ChecklistItemDto> checklist = new ArrayList<>();
        checklist.add(ChecklistItemDto.builder().name("Identity Proof (PAN)").status("Under Review").isSatisfied(false).build());
        checklist.add(ChecklistItemDto.builder().name("Identity Proof (Aadhaar)").status("Under Review").isSatisfied(false).build());
        checklist.add(ChecklistItemDto.builder().name("Address Proof").status("Not Uploaded").isSatisfied(false).build());
        checklist.add(ChecklistItemDto.builder().name("Organization Documents").status("Under Review").isSatisfied(false).build());
        checklist.add(ChecklistItemDto.builder().name("Additional Documents").status("Optional").isSatisfied(true).build());
        checklistStore.put(newId, checklist);

        // History
        List<VerificationHistoryItemDto> history = new ArrayList<>();
        history.add(VerificationHistoryItemDto.builder()
                .title("Request Submitted")
                .timestamp(nowFormatted)
                .actor(input.getFullName())
                .status("Submitted")
                .build());
        historyStore.put(newId, history);

        // Activities
        List<ActivityDto> activities = new ArrayList<>();
        activities.add(ActivityDto.builder()
                .actorName("System")
                .actorRole("System")
                .initials("SYS")
                .timestamp(nowFormatted)
                .message("Request " + newId + " submitted successfully.")
                .build());
        activities.add(ActivityDto.builder()
                .actorName(input.getFullName())
                .actorRole("Applicant")
                .initials(initials)
                .timestamp(nowFormatted)
                .message("External access request submitted.")
                .build());
        activityStore.put(newId, activities);

        return request;
    }

    // --- KYC Review Screen Details (Image 3) ---
    public KycReviewDto getKycReview(String requestId) {
        ExternalAccessRequestDto req = getRequestById(requestId);
        List<KycDocumentDto> docs = kycDocStore.getOrDefault(requestId, new ArrayList<>());

        List<KycDocumentDto> identityDocs = docs.stream()
                .filter(d -> "IDENTITY_DOCUMENT".equalsIgnoreCase(d.getCategory()) || "IDENTITY_DOCUMENTS".equalsIgnoreCase(d.getCategory()))
                .collect(Collectors.toList());

        List<KycDocumentDto> addressProofs = docs.stream()
                .filter(d -> "ADDRESS_PROOF".equalsIgnoreCase(d.getCategory()))
                .collect(Collectors.toList());

        List<KycDocumentDto> orgDocs = docs.stream()
                .filter(d -> "ORGANIZATION_DOCUMENT".equalsIgnoreCase(d.getCategory()) || "ORGANIZATION_DOCUMENTS".equalsIgnoreCase(d.getCategory()))
                .collect(Collectors.toList());

        int verifiedCount = (int) docs.stream().filter(d -> "Verified".equalsIgnoreCase(d.getStatus())).count();
        int underReviewCount = (int) docs.stream().filter(d -> "Under Review".equalsIgnoreCase(d.getStatus())).count();
        int notVerifiedCount = (int) docs.stream().filter(d -> "Not Verified".equalsIgnoreCase(d.getStatus())).count();
        int total = docs.size();
        int completion = total > 0 ? (verifiedCount * 100 / total) : 0;

        return KycReviewDto.builder()
                .requestId(req.getRequestId())
                .fullName(req.getFullName())
                .avatarInitials(req.getAvatarInitials())
                .email(req.getEmail())
                .mobileNumber(req.getMobileNumber())
                .companyName(req.getCompanyName())
                .designation(req.getDesignation())
                .industry(req.getIndustry())
                .statusBadge("KYC Under Review")
                .submittedOn(req.getSubmittedOn())
                .lastUpdated(req.getLastUpdated())
                .completionPercentage(completion)
                .verifiedCount(verifiedCount)
                .underReviewCount(underReviewCount)
                .notVerifiedCount(notVerifiedCount)
                .optionalCount(0)
                .identityDocuments(identityDocs)
                .addressProof(addressProofs)
                .organizationDocuments(orgDocs)
                .complianceChecklist(checklistStore.getOrDefault(requestId, new ArrayList<>()))
                .verificationNotes(req.getNotes())
                .verificationHistory(historyStore.getOrDefault(requestId, new ArrayList<>()))
                .build();
    }

    // --- Update KYC Document Status ---
    public KycDocumentDto updateKycDocumentStatus(String requestId, Long docId, UpdateDocumentStatusDto update) {
        List<KycDocumentDto> docs = kycDocStore.get(requestId);
        if (docs == null) {
            throw new NoSuchElementException("No documents found for request " + requestId);
        }

        KycDocumentDto doc = docs.stream()
                .filter(d -> d.getId().equals(docId))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Document not found with ID " + docId));

        doc.setStatus(update.getStatus());
        if (update.getRemarks() != null) {
            doc.setRemarks(update.getRemarks());
        }
        if (update.getVerifiedBy() != null) {
            doc.setVerifiedBy(update.getVerifiedBy());
        }
        String now = LocalDateTime.now().format(DISPLAY_DT_FMT);
        doc.setVerifiedOn(now);

        // Update history
        List<VerificationHistoryItemDto> history = historyStore.computeIfAbsent(requestId, k -> new ArrayList<>());
        history.add(0, VerificationHistoryItemDto.builder()
                .title(doc.getDocumentType() + " " + update.getStatus())
                .timestamp(now)
                .actor(update.getVerifiedBy() != null ? update.getVerifiedBy() : "Compliance Officer")
                .status(update.getStatus())
                .build());

        return doc;
    }

    // --- Request Status Tracking Details (Image 4) ---
    public RequestStatusDto getRequestStatus(String requestId) {
        ExternalAccessRequestDto req = getRequestById(requestId);
        List<KycDocumentDto> docs = kycDocStore.getOrDefault(requestId, new ArrayList<>());

        List<RequiredDocumentDto> reqDocs = new ArrayList<>();
        reqDocs.add(createReqDoc("PAN Card", docs, false));
        reqDocs.add(createReqDoc("Aadhaar Card", docs, false));
        reqDocs.add(createReqDoc("Address Proof", docs, false));
        reqDocs.add(createReqDoc("Organization Documents", docs, false));
        reqDocs.add(RequiredDocumentDto.builder()
                .name("Additional Documents")
                .status("Not Uploaded")
                .canUpload(true)
                .build());

        List<VerificationProgressItemDto> progress = new ArrayList<>();
        progress.add(VerificationProgressItemDto.builder().name("Applicant Information").description("Basic details submitted").status("Completed").build());
        progress.add(VerificationProgressItemDto.builder().name("KYC Verification").description("Identity documents pending verification").status("In Progress").build());
        progress.add(VerificationProgressItemDto.builder().name("Organization Verification").description("Company details under review").status("Pending").build());
        progress.add(VerificationProgressItemDto.builder().name("Compliance Review").description("Final compliance checks").status("Pending").build());
        progress.add(VerificationProgressItemDto.builder().name("Approval").description("Access decision pending").status("Pending").build());

        return RequestStatusDto.builder()
                .requestId(req.getRequestId())
                .fullName(req.getFullName())
                .avatarInitials(req.getAvatarInitials())
                .email(req.getEmail())
                .mobileNumber(req.getMobileNumber())
                .companyName(req.getCompanyName())
                .designation(req.getDesignation())
                .industry(req.getIndustry())
                .currentStatus(req.getStatusBadge() != null ? req.getStatusBadge() : "Under Review")
                .nextStep("KYC Verification")
                .nextStepDescription("Please upload and verify all required KYC documents.")
                .submittedOn(req.getSubmittedOn())
                .lastUpdated(req.getLastUpdated())
                .expectedReviewTimeline("2 - 5 Working Days")
                .requestedAccess(req.getRequestedAccess())
                .statusTimeline(req.getTimeline())
                .verificationProgress(progress)
                .requiredDocuments(reqDocs)
                .recentActivities(activityStore.getOrDefault(requestId, new ArrayList<>()))
                .build();
    }

    private RequiredDocumentDto createReqDoc(String name, List<KycDocumentDto> docs, boolean canUpload) {
        Optional<KycDocumentDto> found = docs.stream()
                .filter(d -> d.getDocumentType() != null && d.getDocumentType().equalsIgnoreCase(name) ||
                             d.getCategory() != null && d.getCategory().contains(name.toUpperCase().replace(" ", "_")))
                .findFirst();

        String status = found.map(KycDocumentDto::getStatus).orElse("Under Review");
        String url = found.map(KycDocumentDto::getFileUrl).orElse(null);

        return RequiredDocumentDto.builder()
                .name(name)
                .status(status)
                .viewUrl(url)
                .canUpload(canUpload)
                .build();
    }

    // --- Decision: Approve Request (Image 5 Left) ---
    public ExternalAccessRequestDto approveRequest(String requestId, DecisionRequestDto decision) {
        ExternalAccessRequestDto req = getRequestById(requestId);
        String now = LocalDateTime.now().format(DISPLAY_DT_FMT);
        String startDate = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy"));
        String endDate = LocalDateTime.now().plusYears(1).minusDays(1).format(DateTimeFormatter.ofPattern("dd MMM yyyy")) + " (1 Year)";

        req.setStatus("APPROVED");
        req.setStatusBadge("Approved");
        req.setApprovedOn(now);
        req.setApprovedBy(decision.getOfficerName() != null ? decision.getOfficerName() + " (" + decision.getDepartment() + ")" : "Compliance Team");
        req.setApprovedAccess(decision.getApprovedAccess() != null && !decision.getApprovedAccess().isEmpty()
                ? decision.getApprovedAccess()
                : req.getRequestedAccess());
        req.setAccessValidFrom(startDate);
        req.setAccessValidTill(endDate);
        req.setWelcomeMessage("Welcome to ATIRATH. You can now access the internal market and trade in ATIRATH Group companies as per the approved access level.");
        req.setLastUpdated(now);

        // Record Activity
        List<ActivityDto> activities = activityStore.computeIfAbsent(requestId, k -> new ArrayList<>());
        activities.add(0, ActivityDto.builder()
                .actorName(decision.getOfficerName() != null ? decision.getOfficerName() : "Compliance Team")
                .actorRole(decision.getDepartment() != null ? decision.getDepartment() : "Compliance")
                .initials("CP")
                .timestamp(now)
                .message("Request approved with valid access until " + endDate)
                .build());

        return req;
    }

    // --- Decision: Reject Request (Image 5 Right) ---
    public ExternalAccessRequestDto rejectRequest(String requestId, DecisionRequestDto decision) {
        ExternalAccessRequestDto req = getRequestById(requestId);
        String now = LocalDateTime.now().format(DISPLAY_DT_FMT);

        req.setStatus("REJECTED");
        req.setStatusBadge("Rejected");
        req.setRejectedOn(now);
        req.setRejectedBy(decision.getOfficerName() != null ? decision.getOfficerName() + " (" + decision.getDepartment() + ")" : "Anitha Verma (Compliance)");
        req.setReasonForRejection(decision.getRejectionReason() != null ? decision.getRejectionReason() :
                "The submitted KYC documents are incomplete. Please provide a valid address proof and updated organization registration certificate.");
        req.setWhatYouCanDo(decision.getWhatYouCanDo() != null && !decision.getWhatYouCanDo().isEmpty() ? decision.getWhatYouCanDo() : Arrays.asList(
                "Review the reason for rejection.",
                "Update the required documents and submit a new request.",
                "For further assistance, contact our support team."
        ));
        req.setLastUpdated(now);

        // Record Activity
        List<ActivityDto> activities = activityStore.computeIfAbsent(requestId, k -> new ArrayList<>());
        activities.add(0, ActivityDto.builder()
                .actorName(decision.getOfficerName() != null ? decision.getOfficerName() : "Anitha Verma")
                .actorRole(decision.getDepartment() != null ? decision.getDepartment() : "Compliance")
                .initials("AV")
                .timestamp(now)
                .message("Request rejected. Reason: " + req.getReasonForRejection())
                .build());

        return req;
    }

    // --- Add Note / Remark ---
    public NoteDto addNote(String requestId, AddNoteRequestDto input) {
        ExternalAccessRequestDto req = getRequestById(requestId);
        String now = LocalDateTime.now().format(DISPLAY_DT_FMT);
        String initials = "ST";
        if (input.getAuthorName() != null && !input.getAuthorName().trim().isEmpty()) {
            String[] parts = input.getAuthorName().trim().split("\\s+");
            if (parts.length >= 2) {
                initials = ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase();
            } else if (parts[0].length() >= 2) {
                initials = parts[0].substring(0, 2).toUpperCase();
            }
        }

        NoteDto note = NoteDto.builder()
                .id(noteIdCounter.incrementAndGet())
                .authorName(input.getAuthorName() != null ? input.getAuthorName() : "Compliance Officer")
                .authorRole(input.getAuthorRole() != null ? input.getAuthorRole() : "Compliance")
                .initials(initials)
                .timestamp(now)
                .noteText(input.getNoteText())
                .build();

        if (req.getNotes() == null) {
            req.setNotes(new ArrayList<>());
        }
        req.getNotes().add(0, note);
        req.setLastUpdated(now);

        return note;
    }

    // --- Request More Info ---
    public ActivityDto requestMoreInfo(String requestId, RequestMoreInfoDto input) {
        ExternalAccessRequestDto req = getRequestById(requestId);
        String now = LocalDateTime.now().format(DISPLAY_DT_FMT);

        ActivityDto act = ActivityDto.builder()
                .actorName(input.getRequestedBy() != null ? input.getRequestedBy() : "Compliance Team")
                .actorRole("Compliance")
                .initials("RQ")
                .timestamp(now)
                .message("Additional information requested: " + input.getMessage())
                .build();

        List<ActivityDto> activities = activityStore.computeIfAbsent(requestId, k -> new ArrayList<>());
        activities.add(0, act);
        req.setLastUpdated(now);

        return act;
    }
}
