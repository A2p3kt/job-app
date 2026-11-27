package dev.toluwalase.jobapp.web;

import java.security.Principal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import dev.toluwalase.jobapp.domain.ApplicationKit;
import dev.toluwalase.jobapp.domain.MasterProfile;
import dev.toluwalase.jobapp.service.KitQuotaExceededException;
import dev.toluwalase.jobapp.service.PdfExportService;
import dev.toluwalase.jobapp.service.ProfileService;
import dev.toluwalase.jobapp.service.TailoringService;

/**
 * Controller handling user interactions for the AI Application Kit workspace.
 * Supports on-demand kit generation, split-screen draft editing, and instant PDF downloads.
 */
@Controller
@RequestMapping("/kits")
public class KitWebController {

    private static final Logger log = LoggerFactory.getLogger(KitWebController.class);

    private final TailoringService tailoringService;
    private final PdfExportService pdfExportService;
    private final ProfileService profileService;

    /**
     * Explicit constructor injection without Lombok.
     */
    public KitWebController(TailoringService tailoringService,
                            PdfExportService pdfExportService,
                            ProfileService profileService) {
        this.tailoringService = tailoringService;
        this.pdfExportService = pdfExportService;
        this.profileService = profileService;
    }

    private Long currentUserId(Principal principal) {
        return profileService.getOrCreateProfile(principal.getName()).getUser().getId();
    }

    private ApplicationKit ownedKitOr404(Long kitId, Principal principal) {
        // A kit owned by someone else is reported as "not found" so IDs can't be probed.
        return tailoringService.getKitForUser(kitId, currentUserId(principal))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Application kit not found: " + kitId));
    }

    /**
     * Generates or resumes an ApplicationKit for the signed-in user and the given job.
     * POST-only: generation spends AI quota, so it must be CSRF-protected.
     *
     * @param jobId Target JobPosting ID
     * @param principal Current user principal
     * @param redirectAttributes Flash attributes for error notices
     * @return Redirect to the split-screen kit editor
     */
    @PostMapping("/generate/{jobId}")
    public String generateKit(@PathVariable Long jobId,
                              Principal principal,
                              RedirectAttributes redirectAttributes) {
        String username = principal.getName();
        try {
            MasterProfile profile = profileService.getOrCreateProfile(username);
            ApplicationKit kit = tailoringService.generateOrGetKit(profile.getUser().getId(), jobId);
            log.info("Redirecting user '{}' to kit editor for kit ID: {}", username, kit.getId());
            return "redirect:/kits/" + kit.getId() + "/edit";
        } catch (KitQuotaExceededException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
            return "redirect:/jobs";
        } catch (Exception ex) {
            log.error("Failed to generate application kit for job ID {}: {}", jobId, ex.getMessage(), ex);
            redirectAttributes.addFlashAttribute("errorMessage",
                    "Could not generate application kit: " + ex.getMessage());
            return "redirect:/jobs";
        }
    }

    /**
     * Renders the split-screen workspace displaying job requirements alongside
     * editable CV and Cover Letter drafts.
     *
     * @param kitId Primary key of the ApplicationKit
     * @param model Spring MVC model
     * @param principal Current user principal
     * @return View template name "kit-editor"
     */
    @GetMapping("/{kitId}/edit")
    public String editKit(@PathVariable Long kitId, Model model, Principal principal) {
        ApplicationKit kit = ownedKitOr404(kitId, principal);

        model.addAttribute("kit", kit);
        model.addAttribute("job", kit.getJobPosting());
        model.addAttribute("user", kit.getUser());

        log.debug("Loaded kit editor for Kit ID: {} (Job: '{}' at '{}')",
                kitId, kit.getJobPosting().getTitle(), kit.getJobPosting().getCompany());
        return "kit-editor";
    }

    /**
     * Persists user edits made to the CV and Cover Letter draft textareas.
     *
     * @param kitId Primary key of the ApplicationKit
     * @param tailoredCvContent Edited CV text/markdown
     * @param tailoredCoverLetterContent Edited Cover Letter text
     * @param principal Current user principal
     * @param redirectAttributes Flash feedback message
     * @return Redirect back to editor
     */
    @PostMapping("/{kitId}/save")
    public String saveKit(@PathVariable Long kitId,
                          @RequestParam("tailoredCvContent") String tailoredCvContent,
                          @RequestParam("tailoredCoverLetterContent") String tailoredCoverLetterContent,
                          Principal principal,
                          RedirectAttributes redirectAttributes) {
        if (tailoringService.updateKit(kitId, currentUserId(principal), tailoredCvContent, tailoredCoverLetterContent)
                .isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Application kit not found: " + kitId);
        }
        redirectAttributes.addFlashAttribute("successMessage",
                "Application kit saved successfully! Your tailored documents are updated.");
        return "redirect:/kits/" + kitId + "/edit";
    }

    /**
     * Generates and downloads the customized CV as a formatted PDF.
     *
     * @param kitId Primary key of the ApplicationKit
     * @param principal Current user principal
     * @return Streaming PDF response
     */
    @GetMapping("/{kitId}/pdf/cv")
    public ResponseEntity<byte[]> downloadCvPdf(@PathVariable Long kitId, Principal principal) {
        ApplicationKit kit = ownedKitOr404(kitId, principal);
        return pdfResponse(pdfExportService.generateCvPdf(kit), "CV-" + sanitizeFilename(kit.getJobPosting().getTitle()));
    }

    /**
     * Generates and downloads the customized Cover Letter as a formatted PDF.
     *
     * @param kitId Primary key of the ApplicationKit
     * @param principal Current user principal
     * @return Streaming PDF response
     */
    @GetMapping("/{kitId}/pdf/cover-letter")
    public ResponseEntity<byte[]> downloadCoverLetterPdf(@PathVariable Long kitId, Principal principal) {
        ApplicationKit kit = ownedKitOr404(kitId, principal);
        return pdfResponse(pdfExportService.generateCoverLetterPdf(kit),
                "CoverLetter-" + sanitizeFilename(kit.getJobPosting().getTitle()));
    }

    private ResponseEntity<byte[]> pdfResponse(byte[] pdfBytes, String baseName) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + baseName + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdfBytes.length)
                .body(pdfBytes);
    }

    private String sanitizeFilename(String input) {
        if (input == null || input.isBlank()) {
            return "Application";
        }
        return input.replaceAll("[^a-zA-Z0-9.-]", "_").replaceAll("_{2,}", "_");
    }
}

