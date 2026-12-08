package fr.lacassinauteur.site.shared.web.upload;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * Source unique des limites d'envoi de fichiers ({@code spring.servlet.multipart.*}) :
 * relue par le filtre serveur ({@link LimiteTailleUploadFilter}), par le
 * gestionnaire d'erreurs, et exposée aux templates back-office
 * ({@link LimitesUploadModelAttributeAdvice}) pour le contrôle côté navigateur — une seule valeur à
 * changer, jamais un « 10 Mo » en dur ailleurs.
 */
@Component
public class LimitesUpload {

    private final DataSize tailleMaxFichier;
    private final DataSize tailleMaxRequete;

    public LimitesUpload(
            @Value("${spring.servlet.multipart.max-file-size}") DataSize tailleMaxFichier,
            @Value("${spring.servlet.multipart.max-request-size}") DataSize tailleMaxRequete) {
        this.tailleMaxFichier = tailleMaxFichier;
        this.tailleMaxRequete = tailleMaxRequete;
    }

    public long getOctetsMaxFichier() {
        return tailleMaxFichier.toBytes();
    }

    public long getOctetsMaxRequete() {
        return tailleMaxRequete.toBytes();
    }

    public String messageDepassement() {
        return "L'image est trop volumineuse : " + enMo(tailleMaxFichier) + " Mo maximum par image ("
                + enMo(tailleMaxRequete) + " Mo pour l'ensemble du formulaire). "
                + "Choisissez une image plus légère (sur iPhone : taille « Moyenne » à l'envoi).";
    }

    private static long enMo(DataSize taille) {
        return taille.toMegabytes();
    }
}
