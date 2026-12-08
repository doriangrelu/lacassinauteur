# ADR-0010 — Upload d'images avec stockage local, chemin configurable

**Statut** : Acté
**Date** : 2026-08-12

## Contexte

Les photos d'univers et couvertures de livres étaient saisies comme un simple chemin
texte dans le formulaire back-office. Thierry doit pouvoir **téléverser** ses images
directement, sans manipuler de chemin de fichier.

Le site est un « petit monolithe » déployé sur un unique VPS OVHcloud via Docker
Compose (cf. [tech-stack.md](../tech-stack.md)) : pas de besoin, à ce stade, d'un
stockage objet externe (S3-compatible) — un disque local suffit, à condition qu'il
survive aux redéploiements de l'application.

## Décision

- **Port applicatif** `shared.domain.port.StockageFichierPort`
  (`enregistrer(contenu, nomOriginal, sousDossier)` / `supprimerSiGere(url)`),
  implémenté par `shared.infrastructure.stockage.StockageFichierLocal` qui écrit sur
  disque, à un **chemin configurable** (`app.stockage.images.chemin`, variable
  d'environnement `STOCKAGE_IMAGES_CHEMIN`) — par défaut `./data/images` en local,
  `/data/images` en conteneur.
- Les fichiers sont servis via un préfixe d'URL dédié et lui aussi configurable
  (`app.stockage.images.prefixe-url`, par défaut `/media`), mappé sur ce dossier via
  `WebMvcConfigurer.addResourceHandlers` (`config.WebConfig`) — **distinct** de
  `/images/**`, qui reste réservé aux visuels fournis avec l'application (contenu du
  seed initial, packagés dans le jar, cf.
  [`CatalogueInitialContentSeeder`](../../business/brief.md)).
- **Docker Compose** : volume nommé `images-data` monté sur `/data/images` dans le
  service `app`, pour que les images téléversées survivent aux redéploiements
  (`docker compose up` avec une nouvelle image ne perd pas le contenu).
- Le nom de fichier stocké est **toujours régénéré** (UUID + extension validée contre
  une liste blanche : jpg/jpeg/png/webp/gif) — jamais le nom fourni par
  l'utilisateur, pour éviter tout risque de traversée de chemin ou de collision.
- Taille max par fichier : 5 Mo (`spring.servlet.multipart.max-file-size`), avec un
  message d'erreur convivial (`shared.web.GestionnaireErreursGlobal`) plutôt qu'une
  page d'erreur brute. **Amendé le 2026-12-08** (voir ci-dessous).
- Remplacer une image (modifier univers/livre avec un nouveau fichier) supprime
  l'ancienne **si et seulement si** elle est gérée par ce stockage
  (`supprimerSiGere` ignore silencieusement les chemins `/images/**` du seed initial).

## Amendement du 2026-12-08 — limites relevées, dépassement intercepté avant Spring Security

**Incident** : Thierry n'a pas pu remplacer une couverture de livre depuis Safari
(photo de 7,3 Mo, limite de 5 Mo) : connexion coupée, aucun message. Le message
« convivial » prévu ci-dessus ne s'affichait **jamais** : le `CsrfFilter` de Spring
Security lit le jeton `_csrf` via `getParameter()`, ce qui déclenche l'analyse
multipart par Tomcat **avant** le `DispatcherServlet` ; l'exception de taille échappe
donc au `@ControllerAdvice`, la page `/error` échoue à son tour (même analyse), et
Tomcat coupe la connexion faute de pouvoir absorber le corps restant
(`max-swallow-size` par défaut : 2 Mo).

**Décision** :
- Limites : **10 Mo par fichier, 20 Mo par formulaire** (deux images possibles sur
  univers/actualité). Sans effet sur le stockage : toute image est réduite à 1600 px
  et convertie en WebP (ADR-0024).
- `shared.web.upload.LimiteTailleUploadFilter`, placé **avant** Spring Security,
  provoque l'analyse multipart lui-même et, en cas de dépassement, redirige (303)
  vers la page d'origine du back-office avec le message flash habituel
  (`erreurFichier`) ; 413 en texte brut pour un visiteur sans session.
- `server.tomcat.max-swallow-size: 25MB` (> limite par formulaire), pour que la
  redirection parvienne au navigateur au lieu d'une connexion coupée.
- `static/js/taille-fichier.js` bloque côté navigateur tout fichier ou formulaire
  trop lourd, dès la sélection ; les limites lui sont transmises par le serveur
  (`LimitesUpload`, attributs `data-taille-max-*` du layout) — une seule source.
- **Compression dans le navigateur** (même script, ajoutée le même jour) : toute
  image JPEG/PNG/WebP/HEIC de plus de 1600 px ou 1 Mo est redessinée en 1600 px
  max (JPEG qualité 0,85, PNG conservé en PNG) et remplace l'original dans le
  champ. Le serveur réduisant de toute façon à 1600 px (ADR-0024), le résultat
  publié est identique, l'envoi 10 à 20 fois plus léger. GIF et formats non
  décodables par le navigateur partent tels quels (soumis aux limites). Nécessite
  `blob:` dans la directive CSP `img-src` (`SecurityConfig`). Vérifié sous
  Chromium et WebKit (Playwright) : 12,5 Mo → < 1 Mo, orientation EXIF respectée ;
  Safari iOS réel à confirmer par l'usage.
- `GestionnaireErreursGlobal` garde son gestionnaire `MaxUploadSizeExceededException`
  comme filet de sécurité, avec le même message.

## Alternatives envisagées

- **Stockage objet S3-compatible** (ex. OVHcloud Object Storage) : écarté pour l'instant
  — complexité et coût superflus pour le volume d'images d'un site auteur ; le port
  `StockageFichierPort` permet d'introduire cette implémentation plus tard sans
  toucher aux use cases ni à la présentation, si le besoin apparaît (montée en charge,
  multi-instance).
- **Stocker les images en base (BYTEA/BLOB)** : écarté — alourdit la base et ses
  sauvegardes pour un gain nul ; le filesystem (ou un stockage objet plus tard) est
  l'outil adapté à des fichiers binaires servis tels quels.

## Conséquences

- `CreerUniversCommand`/`ModifierUniversCommand` et `CreerLivreCommand`/
  `ModifierLivreCommand` transportent désormais des `byte[]` (contenu du fichier) au
  lieu d'une URL texte ; c'est l'use case qui orchestre l'appel au port et la
  résolution de l'URL finale (cf.
  [architecture.md §7](../architecture.md#7-principes-solid-appliqués), DIP).
- Les formulaires back-office (`UniversForm`, `LivreForm`) exposent des champs
  `MultipartFile` — seule la couche présentation connaît ce type Spring, jamais
  l'application ni le domaine.
- Le dossier de stockage local (`./data/`) est gitignoré ; en production, ce dossier
  devra être inclus dans la même stratégie de sauvegarde que la base de données
  (export/réimport, en cours de réflexion — cf. [roadmap.md](../../roadmap.md)).
