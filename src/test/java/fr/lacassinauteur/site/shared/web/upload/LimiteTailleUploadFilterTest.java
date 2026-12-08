package fr.lacassinauteur.site.shared.web.upload;

import jakarta.servlet.http.Part;
import org.apache.tomcat.util.http.fileupload.impl.FileSizeLimitExceededException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.util.unit.DataSize;
import org.springframework.web.servlet.FlashMap;
import org.springframework.web.servlet.support.SessionFlashMapManager;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LimiteTailleUploadFilterTest {

    private final LimitesUpload limites = new LimitesUpload(DataSize.ofMegabytes(10), DataSize.ofMegabytes(20));
    private final LimiteTailleUploadFilter filtre = new LimiteTailleUploadFilter(limites);

    private static MockHttpServletRequest envoi(long taille) {
        MockHttpServletRequest requete = new MockHttpServletRequest("POST", "/backoffice/livres/42");
        requete.setContentType("multipart/form-data; boundary=xyz");
        requete.setContent(new byte[(int) taille]);
        requete.addHeader("Referer", "https://thierrylacassin-auteur.fr/backoffice/livres/42/modifier");
        requete.setSession(new MockHttpSession());
        return requete;
    }

    @Test
    void laisse_passer_un_envoi_sous_la_limite() throws Exception {
        MockHttpServletRequest requete = envoi(DataSize.ofMegabytes(7).toBytes());
        MockFilterChain chaine = new MockFilterChain();

        filtre.doFilter(requete, new MockHttpServletResponse(), chaine);

        assertThat(chaine.getRequest()).isSameAs(requete);
    }

    @Test
    void redirige_vers_la_page_dorigine_avec_le_message_si_la_requete_est_trop_grosse() throws Exception {
        MockHttpServletRequest requete = envoi(DataSize.ofMegabytes(25).toBytes());
        MockHttpServletResponse reponse = new MockHttpServletResponse();
        MockFilterChain chaine = new MockFilterChain();

        filtre.doFilter(requete, reponse, chaine);

        assertThat(chaine.getRequest()).isNull();
        assertThat(reponse.getStatus()).isEqualTo(303);
        assertThat(reponse.getHeader("Location")).isEqualTo("/backoffice/livres/42/modifier");
        assertThat(messageFlash(requete)).contains("10 Mo maximum par image");
    }

    @Test
    void redirige_aussi_si_une_image_depasse_la_limite_par_fichier() throws Exception {
        MockHttpServletRequest requete = new MockHttpServletRequest("POST", "/backoffice/livres/42") {
            @Override
            public Collection<Part> getParts() {
                throw new IllegalStateException(new FileSizeLimitExceededException("trop gros", 12_000_000, 10_485_760));
            }
        };
        requete.setContentType("multipart/form-data; boundary=xyz");
        requete.addHeader("Referer", "https://thierrylacassin-auteur.fr/backoffice/livres/42/modifier");
        requete.setSession(new MockHttpSession());
        MockHttpServletResponse reponse = new MockHttpServletResponse();

        filtre.doFilter(requete, reponse, new MockFilterChain());

        assertThat(reponse.getStatus()).isEqualTo(303);
        assertThat(messageFlash(requete)).isNotBlank();
    }

    @Test
    void ne_redirige_jamais_hors_du_backoffice() throws Exception {
        MockHttpServletRequest requete = envoi(DataSize.ofMegabytes(25).toBytes());
        requete.removeHeader("Referer");
        requete.addHeader("Referer", "https://site-malveillant.example/piege");
        MockHttpServletResponse reponse = new MockHttpServletResponse();

        filtre.doFilter(requete, reponse, new MockFilterChain());

        assertThat(reponse.getHeader("Location")).isEqualTo("/backoffice/univers");
    }

    @Test
    void repond_413_sans_creer_de_session_pour_un_visiteur_anonyme() throws Exception {
        MockHttpServletRequest requete = envoi(DataSize.ofMegabytes(25).toBytes());
        requete.setSession(null);
        MockHttpServletResponse reponse = new MockHttpServletResponse();

        filtre.doFilter(requete, reponse, new MockFilterChain());

        assertThat(reponse.getStatus()).isEqualTo(413);
        assertThat(requete.getSession(false)).isNull();
    }

    @Test
    void ignore_les_requetes_qui_ne_sont_pas_des_envois_de_fichiers() throws Exception {
        MockHttpServletRequest requete = new MockHttpServletRequest("POST", "/backoffice/livres/42/publier");
        requete.setContentType("application/x-www-form-urlencoded");
        requete.setContent(new byte[(int) DataSize.ofMegabytes(25).toBytes()]);
        MockFilterChain chaine = new MockFilterChain();

        filtre.doFilter(requete, new MockHttpServletResponse(), chaine);

        assertThat(chaine.getRequest()).isSameAs(requete);
    }

    private static String messageFlash(MockHttpServletRequest requete) {
        @SuppressWarnings("unchecked")
        List<FlashMap> flashMaps = (List<FlashMap>) requete.getSession()
                .getAttribute(SessionFlashMapManager.class.getName() + ".FLASH_MAPS");
        assertThat(flashMaps).hasSize(1);
        return (String) flashMaps.get(0).get(LimiteTailleUploadFilter.ATTRIBUT_ERREUR);
    }
}
