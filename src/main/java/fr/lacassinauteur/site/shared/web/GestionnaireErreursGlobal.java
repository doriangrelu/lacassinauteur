package fr.lacassinauteur.site.shared.web;

import fr.lacassinauteur.site.shared.domain.exception.FichierInvalideException;
import fr.lacassinauteur.site.shared.web.upload.LimiteTailleUploadFilter;
import fr.lacassinauteur.site.shared.web.upload.LimitesUpload;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@ControllerAdvice
public class GestionnaireErreursGlobal {

    private final LimitesUpload limitesUpload;

    public GestionnaireErreursGlobal(LimitesUpload limitesUpload) {
        this.limitesUpload = limitesUpload;
    }

    /**
     * Filet de sécurité : en pratique, un dépassement est intercepté plus tôt par
     * {@link fr.lacassinauteur.site.shared.web.upload.LimiteTailleUploadFilter},
     * avant Spring Security (cf. sa Javadoc).
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public String fichierTropVolumineux(HttpServletRequest request, RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute(LimiteTailleUploadFilter.ATTRIBUT_ERREUR, limitesUpload.messageDepassement());
        return redirectionVersOrigine(request);
    }

    @ExceptionHandler(FichierInvalideException.class)
    public String fichierInvalide(FichierInvalideException exception, HttpServletRequest request,
                                   RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute(LimiteTailleUploadFilter.ATTRIBUT_ERREUR, exception.getMessage());
        return redirectionVersOrigine(request);
    }

    private String redirectionVersOrigine(HttpServletRequest request) {
        String referer = request.getHeader("Referer");
        return "redirect:" + (referer != null ? referer : "/backoffice/univers");
    }
}
