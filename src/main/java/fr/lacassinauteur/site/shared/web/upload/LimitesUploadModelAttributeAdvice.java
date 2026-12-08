package fr.lacassinauteur.site.shared.web.upload;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Expose {@link LimitesUpload} aux templates (attributs {@code data-taille-max-*}
 * du layout back-office, lus par {@code /js/taille-fichier.js}).
 *
 * <p>Attribut de modèle plutôt qu'une référence de bean {@code ${@limitesUpload…}}
 * dans le template : Thymeleaf 3.1 refuse ce type d'expression dans certains
 * contextes (rendu des pages d'erreur notamment). Pas de filtrage sur le chemin
 * comme {@code CompteKeycloakModelAttributeAdvice} : lors du rendu d'une page
 * d'erreur, l'URI est {@code /error}, et l'attribut ne coûte rien.
 */
@ControllerAdvice
public class LimitesUploadModelAttributeAdvice {

    private final LimitesUpload limitesUpload;

    public LimitesUploadModelAttributeAdvice(LimitesUpload limitesUpload) {
        this.limitesUpload = limitesUpload;
    }

    @ModelAttribute("limitesUpload")
    public LimitesUpload limitesUpload() {
        return limitesUpload;
    }
}
