package fr.lacassinauteur.site.shared.web.upload;

import jakarta.servlet.Filter;
import jakarta.servlet.MultipartConfigElement;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.Context;
import org.apache.catalina.Wrapper;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.util.unit.DataSize;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproduit l'incident du 2026-12-08 sur un vrai Tomcat : un filtre qui lit un
 * paramètre (comme le CsrfFilter de Spring Security) placé APRÈS notre filtre, un
 * servlet configuré comme en production (10 Mo / 20 Mo), et le même
 * {@code maxSwallowSize}. Le navigateur doit recevoir une redirection 303, pas une
 * connexion coupée.
 */
class LimiteTailleUploadFilterTomcatTest {

    private static final long MO = 1024 * 1024;

    @TempDir
    Path dossierTemporaire;

    private Tomcat tomcat;
    private HttpClient client;
    private String base;

    @BeforeEach
    void demarrer() throws Exception {
        tomcat = new Tomcat();
        tomcat.setBaseDir(dossierTemporaire.toString());
        tomcat.setPort(0);
        tomcat.getConnector().setProperty("maxSwallowSize", String.valueOf(25 * MO));

        Context contexte = tomcat.addContext("", dossierTemporaire.toString());
        Wrapper servlet = Tomcat.addServlet(contexte, "application", new ServletApplication());
        servlet.setMultipartConfigElement(new MultipartConfigElement(null, 10 * MO, 20 * MO, 0));
        contexte.addServletMappingDecoded("/*", "application");

        LimitesUpload limites = new LimitesUpload(DataSize.ofMegabytes(10), DataSize.ofMegabytes(20));
        ajouterFiltre(contexte, "limiteTaille", new LimiteTailleUploadFilter(limites));
        ajouterFiltre(contexte, "commeCsrf", (requete, reponse, chaine) -> {
            requete.getParameter("_csrf");
            chaine.doFilter(requete, reponse);
        });

        tomcat.start();
        base = "http://localhost:" + tomcat.getConnector().getLocalPort();
        client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        // Ouvre une session, comme un utilisateur connecté au back-office.
        client.send(HttpRequest.newBuilder(URI.create(base + "/backoffice/livres/42/modifier")).build(),
                HttpResponse.BodyHandlers.discarding());
    }

    @AfterEach
    void arreter() throws Exception {
        tomcat.stop();
        tomcat.destroy();
    }

    @Test
    void une_image_de_12_mo_renvoie_une_redirection_et_pas_une_connexion_coupee() throws Exception {
        HttpResponse<String> reponse = envoyerImage(12 * MO);

        assertThat(reponse.statusCode()).isEqualTo(303);
        assertThat(reponse.headers().firstValue("Location")).hasValue("/backoffice/livres/42/modifier");
    }

    @Test
    void un_formulaire_de_24_mo_renvoie_une_redirection_et_pas_une_connexion_coupee() throws Exception {
        HttpResponse<String> reponse = envoyerImage(24 * MO);

        assertThat(reponse.statusCode()).isEqualTo(303);
    }

    @Test
    void une_image_de_7_mo_comme_celle_de_lincident_passe() throws Exception {
        HttpResponse<String> reponse = envoyerImage(7_656_000);

        assertThat(reponse.statusCode()).isEqualTo(200);
        assertThat(reponse.body()).isEqualTo("recu");
    }

    private HttpResponse<String> envoyerImage(long taille) throws IOException, InterruptedException {
        String frontiere = "frontiere";
        ByteArrayOutputStream corps = new ByteArrayOutputStream();
        corps.writeBytes(("--" + frontiere + "\r\n"
                + "Content-Disposition: form-data; name=\"_csrf\"\r\n\r\njeton\r\n"
                + "--" + frontiere + "\r\n"
                + "Content-Disposition: form-data; name=\"couverture\"; filename=\"photo.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        corps.writeBytes(new byte[(int) taille]);
        corps.writeBytes(("\r\n--" + frontiere + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpRequest requete = HttpRequest.newBuilder(URI.create(base + "/backoffice/livres/42"))
                .header("Content-Type", "multipart/form-data; boundary=" + frontiere)
                .header("Referer", base + "/backoffice/livres/42/modifier")
                .POST(HttpRequest.BodyPublishers.ofByteArray(corps.toByteArray()))
                .build();
        return client.send(requete, HttpResponse.BodyHandlers.ofString());
    }

    private static void ajouterFiltre(Context contexte, String nom, Filter filtre) {
        FilterDef definition = new FilterDef();
        definition.setFilterName(nom);
        definition.setFilter(filtre);
        contexte.addFilterDef(definition);
        FilterMap correspondance = new FilterMap();
        correspondance.setFilterName(nom);
        correspondance.addURLPattern("/*");
        contexte.addFilterMap(correspondance);
    }

    private static final class ServletApplication extends HttpServlet {
        @Override
        protected void doGet(HttpServletRequest requete, HttpServletResponse reponse) throws IOException {
            requete.getSession(true);
            reponse.getWriter().write("page");
        }

        @Override
        protected void doPost(HttpServletRequest requete, HttpServletResponse reponse) throws IOException {
            reponse.getWriter().write("recu");
        }
    }
}
