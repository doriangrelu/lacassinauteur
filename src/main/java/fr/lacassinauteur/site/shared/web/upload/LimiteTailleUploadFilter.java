package fr.lacassinauteur.site.shared.web.upload;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.tomcat.util.http.fileupload.impl.SizeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.FlashMap;
import org.springframework.web.servlet.support.SessionFlashMapManager;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;

/**
 * Intercepte les envois de fichiers trop volumineux AVANT Spring Security.
 *
 * <p>Pourquoi un filtre et pas seulement un {@code @ControllerAdvice} : le
 * {@code CsrfFilter} lit le jeton {@code _csrf} via {@code getParameter()}, ce qui
 * déclenche l'analyse multipart par Tomcat bien avant le {@code DispatcherServlet}.
 * Un dépassement de taille y lève une exception qu'aucun {@code @ControllerAdvice}
 * ne voit ; la page {@code /error} échoue à son tour (même analyse), et Tomcat finit
 * par couper la connexion : Safari affichait « connexion perdue » (incident du
 * 2026-12-08, couverture de livre de 7,3 Mo avec une limite de 5 Mo).
 *
 * <p>Ici, l'analyse est provoquée volontairement en tête de chaîne : en cas de
 * dépassement, on redirige vers la page d'origine avec le message d'erreur habituel
 * (attribut flash {@value #ATTRIBUT_ERREUR}, affiché par le layout back-office).
 * Le corps non lu est ensuite absorbé par Tomcat ({@code server.tomcat.max-swallow-size})
 * pour que la redirection parvienne bien au navigateur.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
public class LimiteTailleUploadFilter extends OncePerRequestFilter {

    public static final String ATTRIBUT_ERREUR = "erreurFichier";
    private static final String PAGE_PAR_DEFAUT = "/backoffice/univers";
    private static final Logger LOG = LoggerFactory.getLogger(LimiteTailleUploadFilter.class);

    private final LimitesUpload limites;
    private final SessionFlashMapManager flashMapManager = new SessionFlashMapManager();

    public LimiteTailleUploadFilter(LimitesUpload limites) {
        this.limites = limites;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String typeContenu = request.getContentType();
        return !"POST".equalsIgnoreCase(request.getMethod())
                || typeContenu == null
                || !typeContenu.toLowerCase(Locale.ROOT).startsWith("multipart/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (depasseLaLimite(request)) {
            LOG.warn("Envoi refusé sur {} : {} octets (limites {} / {} octets)", request.getRequestURI(),
                    request.getContentLengthLong(), limites.getOctetsMaxFichier(), limites.getOctetsMaxRequete());
            refuser(request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean depasseLaLimite(HttpServletRequest request) throws ServletException, IOException {
        if (request.getContentLengthLong() > limites.getOctetsMaxRequete()) {
            return true;
        }
        try {
            // Analyse anticipée : Tomcat met les parties en cache, la suite de la
            // chaîne (CsrfFilter, MultipartResolver) les réutilise sans relire le corps.
            request.getParts();
            return false;
        } catch (RuntimeException | IOException | ServletException exception) {
            if (estUnDepassementDeTaille(exception)) {
                return true;
            }
            throw exception;
        }
    }

    private static boolean estUnDepassementDeTaille(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SizeException || cause instanceof MaxUploadSizeExceededException) {
                return true;
            }
        }
        return false;
    }

    private void refuser(HttpServletRequest request, HttpServletResponse response) throws IOException {
        // Sans session (visiteur non connecté), pas de message flash possible ni
        // utile : simple 413, sans créer de session pour un inconnu. Surtout pas
        // sendError() : la page /error repasserait par le CsrfFilter, qui
        // relancerait l'analyse multipart… et le même échec.
        if (request.getSession(false) == null) {
            response.setStatus(HttpStatus.CONTENT_TOO_LARGE.value());
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write(limites.messageDepassement());
            return;
        }
        String cible = pageOrigine(request);
        FlashMap flashMap = new FlashMap();
        flashMap.put(ATTRIBUT_ERREUR, limites.messageDepassement());
        int debutParametres = cible.indexOf('?');
        flashMap.setTargetRequestPath(debutParametres < 0 ? cible : cible.substring(0, debutParametres));
        flashMapManager.saveOutputFlashMap(flashMap, request, response);

        response.setStatus(HttpStatus.SEE_OTHER.value());
        response.setHeader("Location", request.getContextPath() + cible);
    }

    /**
     * Chemin (et paramètres) de la page d'où vient le formulaire, d'après le
     * {@code Referer} — limité au back-office, pour ne jamais rediriger ailleurs.
     */
    private static String pageOrigine(HttpServletRequest request) {
        String referer = request.getHeader("Referer");
        if (referer == null) {
            return PAGE_PAR_DEFAUT;
        }
        try {
            URI uri = URI.create(referer);
            String chemin = uri.getRawPath();
            if (chemin == null || !chemin.startsWith("/backoffice")) {
                return PAGE_PAR_DEFAUT;
            }
            return uri.getRawQuery() == null ? chemin : chemin + "?" + uri.getRawQuery();
        } catch (IllegalArgumentException exception) {
            return PAGE_PAR_DEFAUT;
        }
    }
}
