# Règles d'architecture

> Ce document est **normatif** : tout code ajouté au projet doit s'y conformer. Toute
> dérogation doit être discutée et actée par un ADR dans `docs/architecture/decisions/`
> avant d'être appliquée. À maintenir à jour à chaque évolution des règles.

## 1. Principe général : Clean Architecture par domaine métier

Le projet est un **monolithe modulaire** : un seul déployable Spring Boot, mais
organisé en **domaines métiers** (bounded contexts) indépendants les uns des autres à
l'exception d'un socle partagé (`shared`) volontairement minimal.

Domaines identifiés (détail dans [domain-model.md](domain-model.md)) :

- `catalogue` (univers, collections, livres, avis lecteurs)
- `actualite` (événements et actus)
- `newsletter` (abonnés, campagnes)
- `contact` (messages entrants)
- `identity` (comptes back-office, rôles)
- `shared` (kernel technique commun : types de base, exceptions transverses, config
  générique — **le moins de contenu possible**)

Chaque domaine est un package racine indépendant, et à l'intérieur de chaque domaine,
on retrouve systématiquement les 4 couches suivantes, **dans cet ordre de dépendance**
(une couche ne dépend que des couches à sa droite) :

```
presentation  →  application  →  domain  ←  infrastructure
```

- `domain` ne dépend de **rien** d'autre (ni Spring, ni JPA, ni aucune autre couche).
  C'est le cœur métier pur.
- `application` dépend uniquement de `domain`.
- `presentation` dépend de `application` (et de `domain` pour les types partagés),
  jamais de `infrastructure` directement.
- `infrastructure` dépend de `domain` (elle implémente les ports définis par le
  domaine) et éventuellement de `application` si elle doit déclencher des cas d'usage
  (ex. job planifié qui appelle un use case).
- **`presentation` n'est jamais dans `infrastructure`** : c'est une couche à part
  entière, au même niveau. Un contrôleur Spring MVC est un détail de présentation, pas
  un détail d'infrastructure technique (base de données, mail, etc.).

## 2. Couche `domain`

Contient le cœur métier, indépendant de tout framework :

- **`model`** : entités et value objects métier (classes Java simples ou `record`).
  Pas d'annotations JPA/Jackson ici.
- **`port`** : interfaces définissant les besoins du domaine/de l'application vis-à-vis
  de l'extérieur (ex. `LivreRepository`, `EnvoiEmailPort`). Implémentées dans
  `infrastructure`.
- **`exception`** : exceptions métier du domaine (ex. `LivreIntrouvableException`).
- **`event`** (si besoin) : événements de domaine.

Règle : aucune classe de `domain` n'importe `org.springframework.*`,
`jakarta.persistence.*`, etc.

## 3. Couche `application`

Traduit les intentions utilisateur en orchestration du domaine :

- **`usecase`** : **un cas d'usage métier = une classe = une responsabilité.**
  Convention de nommage : verbe à l'infinitif + `UseCase`
  (`PublierLivreUseCase`, `InscrireAbonneNewsletterUseCase`,
  `ListerLivresParCollectionUseCase`). Chaque use case expose une méthode d'entrée
  unique (`execute(...)` ou `handle(...)`), reçoit une commande/query en entrée
  (`record`), retourne un résultat métier ou lève une exception de domaine.
  Un use case peut orchestrer plusieurs ports et/ou services applicatifs, mais ne
  contient pas de logique dupliquée entre plusieurs use cases : cette logique commune
  va dans un service applicatif.
- **`service`** : **services applicatifs**, pour la logique **partagée entre
  plusieurs use cases** d'un même domaine (ex. `DisponibiliteLivreService` utilisé à
  la fois par `PublierLivreUseCase` et par la présentation de la fiche livre). Un
  service applicatif n'est pas un fourre-tout : s'il n'est utilisé que par un seul use
  case, sa logique reste dans le use case.
- **`command`** / **`query`** : objets d'entrée des use cases (records immuables).
- **`result`** ou **`dto`** : objets de sortie des use cases, à la frontière de la
  couche application (ne pas faire fuiter les entités `domain` telles quelles vers la
  présentation quand une projection suffit).
- **`port`** : ports supplémentaires purement applicatifs si nécessaire (rare — la
  majorité des ports vivent dans `domain`).

## 4. Couche `presentation`

Réservée aux préoccupations de présentation, jamais mêlée à l'infrastructure :

- **`web`** : contrôleurs Spring MVC + Thymeleaf pour le site public
  (`LivreController`, `UniversController`...).
- **`backoffice`** : contrôleurs Spring MVC + Thymeleaf/htmx pour l'espace de gestion
  réservé aux rôles `ADMIN`/`AUTEUR`.
- **`api`** (si besoin d'endpoints JSON, ex. pour htmx partiel ou future app mobile) :
  `@RestController`.
- **`viewmodel`** : objets de présentation construits à partir des résultats
  d'application (ne pas transmettre directement les entités `domain` aux templates).
- **`form`** : objets de formulaire (binding Thymeleaf), avec leur validation Jakarta
  Bean Validation.
- **`mapper`** : conversion résultat d'application ↔ viewmodel/form.

## 5. Couche `infrastructure`

Détails techniques, remplaçables sans toucher au métier :

- **`persistence`** : entités JPA (`@Entity`, distinctes des entités `domain`),
  `Spring Data` repositories, implémentations des ports `*Repository` du domaine
  (`JpaLivreRepository implements LivreRepository`), mappers entité JPA ↔ entité
  domaine.
- **`email`** : adaptateur du fournisseur d'emailing (Brevo) implémentant les ports
  d'envoi définis dans `domain`/`application`.
- **`security`** : configuration Spring Security, `UserDetailsService`, filtres.
- **`config`** : configuration Spring (beans, propriétés) propre au domaine.

## 6. Règle de sous-packaging

**Aucun package ne mélange plusieurs types d'objets.** Un package contenant à la fois
un contrôleur et un DTO, ou une entité et un repository, est une violation de cette
règle. Chaque type d'objet (use case, service, command, entité, port, mapper,
contrôleur, viewmodel, entité JPA, etc.) a son propre sous-package, y compris quand
cela signifie des packages ne contenant qu'une seule classe.

Voir [package-structure.md](package-structure.md) pour l'arborescence complète.

## 7. Principes SOLID appliqués

- **SRP** : un use case = une responsabilité métier ; un service applicatif = une
  responsabilité partagée précise ; pas de classe « fourre-tout » de type `LivreUtils`.
- **OCP** : les ports (`interface`) permettent d'ajouter un nouvel adaptateur
  (ex. changer de fournisseur d'emailing) sans modifier le domaine/l'application.
- **LSP** : toute implémentation d'un port respecte intégralement son contrat
  (exceptions, invariants).
- **ISP** : des ports fins et spécifiques plutôt qu'un unique gros port par domaine
  (ex. `LivreRepository` pour la persistance des livres, `EnvoiEmailPort` pour l'envoi
  d'email, pas un `CataloguePort` monolithique).
- **DIP** : `application` et `presentation` dépendent d'abstractions (`port`) définies
  dans `domain`, jamais d'implémentations concrètes d'`infrastructure`. Le câblage
  concret (quelle implémentation pour quel port) se fait via l'injection de dépendances
  Spring, configurée dans `infrastructure/config` ou via les annotations
  `@Repository`/`@Service` sur les adaptateurs.

## 8. Java moderne

- Java 25 (cf. [tech-stack.md](tech-stack.md)). Utiliser `record` pour les value
  objects, commandes, queries, résultats, DTOs immuables.
- Lambdas et Stream API pour les transformations de collections, pas de boucles
  impératives quand un stream est plus lisible.
- `switch` expressions et pattern matching (`instanceof` pattern, `switch` sur
  `sealed interface`) plutôt que des chaînes de `if/else instanceof`.
- Pas de Lombok : les records et le Java moderne couvrent l'essentiel du besoin
  (immutabilité, `equals`/`hashCode`/`toString` générés). Pour les entités JPA
  mutables (nécessaires pour Hibernate), écrire les accesseurs explicitement.
- Injection de dépendances par constructeur uniquement (pas de `@Autowired` sur champ).

## 9. Sécurité (Spring Security)

- Le site public (`/`, `/livres/**`, `/newsletter`, `/contact`, `/actualites`, page
  pro) est accessible sans authentification.
- Le back-office (`/backoffice/**`) exige une authentification, avec deux rôles :
  `ADMIN` et `AUTEUR` (détail des permissions dans
  [ADR-0003](decisions/0003-roles-multiples.md)).
- Les formulaires publics avec écriture (newsletter, contact, avis lecteur) sont
  protégés contre le spam (honeypot et/ou limitation de fréquence par IP a minima ;
  CAPTCHA si le spam s'avère un problème réel après mise en ligne).
- **CSRF** : toujours activé (comportement par défaut de Spring Security), sur le site
  public comme sur le back-office. Ne **jamais** le désactiver, y compris pour des
  endpoints appelés en htmx : transmettre le jeton CSRF via un header/hidden input sur
  ces requêtes plutôt que de contourner la protection.
- **CORS** : ne jamais ajouter de configuration CORS permissive (pas de
  `Access-Control-Allow-Origin: *`, pas de `@CrossOrigin` générique). Le site est un
  monolithe SSR sans frontend séparé sur un autre domaine : il n'y a par conception
  aucun besoin de requêtes cross-origin. Si un besoin cross-origin apparaît un jour
  (ex. widget embarquable ailleurs), il doit rester restreint à des origines
  explicitement whitelistées et faire l'objet d'un ADR dédié.
- **Envois de fichiers et CSRF** : le `CsrfFilter` analyse le corps multipart (pour
  lire `_csrf`) avant le `DispatcherServlet` — toute erreur levée par cette analyse
  (taille dépassée…) échappe aux `@ControllerAdvice`. Les dépassements de taille sont
  donc traités par un filtre placé avant Spring Security
  (`shared.web.upload.LimiteTailleUploadFilter`, cf. amendement d'ADR-0010) ; ne pas
  compter sur un `@ExceptionHandler` pour ce cas.
- **Anti brute-force** sur l'authentification back-office : voir
  [ADR-0008](decisions/0008-anti-bruteforce-bucket4j.md) (Bucket4j, limitation par IP
  et par couple IP/identifiant).

## 10. Tests

- **`domain`** et **`application`** : tests unitaires purs (JUnit 5 + AssertJ), sans
  contexte Spring, avec des implémentations de test des ports (pas de mock-heavy si
  un fake suffit).
- **`infrastructure.persistence`** : tests d'intégration avec **Testcontainers**
  (PostgreSQL réel, pas H2, pour éviter les écarts de comportement SQL).
- **`presentation`** : tests `@WebMvcTest` ciblés sur les contrôleurs, use cases
  mockés.
- Un test de chaque use case couvre au minimum le chemin nominal et le principal
  chemin d'erreur métier.

## 12. Conventions front-end

Le front-end (Thymeleaf) suit les mêmes exigences de rigueur que le code Java :
séparation stricte des responsabilités, pas de fourre-tout, documentation à jour.

### 12.1 Séparation stricte public / back-office

Le site public et le back-office sont **deux espaces visuellement et techniquement
distincts**, qui ne partagent ni layout, ni feuille de style, ni librairie JS :

```
src/main/resources/templates/
├── public/          ← site vitrine, charte définie dans docs/business/brief.md §8
│   ├── layout/
│   ├── fragments/
│   └── ...
└── backoffice/       ← espace de gestion, design system Tailwind (ADR-0009)
    ├── layout/
    ├── fragments/     ← dont icons.html (icônes SVG inline)
    └── ...

src/main/resources/static/css/
├── public.css         ← Tailwind, scope templates/public uniquement
└── backoffice.css      ← Tailwind, scope templates/backoffice uniquement
```

Un template de `templates/public/**` n'étend jamais `templates/backoffice/layout/**`
et inversement. Chaque espace charge sa propre feuille Tailwind compilée et ses
propres icônes SVG inline (cf. §12.5) — aucune dépendance JS externe partagée entre
les deux, ni au sein d'un même espace (cf. [ADR-0009](decisions/0009-abandon-material-web.md)
sur l'abandon de Material Web).

### 12.2 Découpage des vues et layouts

Chaque page est composée de **fragments Thymeleaf** aussi petits que possible
(en-tête, pied de page, carte livre, formulaire, ligne de tableau back-office...),
assemblés dans un layout commun à l'espace (`layout-public.html` /
`layout-backoffice.html`) via le **Thymeleaf Layout Dialect**. Objectif : qu'un
template de page ne contienne que ce qui est spécifique à cette page, tout le reste
(structure HTML, header, footer, navigation) vient du layout et des fragments
partagés. Un fragment réutilisé à plus d'un endroit (ex. carte livre affichée sur
l'accueil, la collection et l'univers) vit dans `presentation.<domaine>` du domaine
propriétaire du contenu, sous `fragments/`, jamais dupliqué.

> **Piège du Layout Dialect** : l'élément `layout:fragment="contenu"` du layout est
> **entièrement remplacé** (balise et attributs compris, pas seulement son contenu)
> par l'élément correspondant de la page décorée. Les classes de marge/largeur posées
> sur le `<main>` du layout n'ont donc **aucun effet** — chaque page doit poser le
> conteneur (gouttières + largeur max) sur son propre élément racine, via la classe
> partagée `.page-conteneur` (back-office) / équivalent public, jamais en classes
> ad hoc répétées à chaque page.

### 12.3 Tailwind CSS

Tailwind CSS (v4, CLI standalone, cf. [ADR-0006](decisions/0006-tailwind-cli-standalone.md))
pour les deux espaces, avec deux points d'entrée séparés (voir §12.1). Pas de classes
Tailwind arbitraires dispersées sans cohérence : les tokens de thème sont définis une
fois, dans le `@theme` du CSS d'entrée de chaque espace, pas répétés en dur dans
chaque template :
- **Site public** : typographies Cormorant Garamond (titres) / Aptos (texte courant),
  palette de la charte (cf. [brief §8](../business/brief.md#8-identité-graphique-contraintes-pour-lintégration)).
- **Back-office** : un seul empilement de polices système harmonisé (`--font-sans`),
  pas de police « display » séparée — la hiérarchie visuelle vient du poids et de la
  taille, pas d'un changement de police (cf. [ADR-0009](decisions/0009-abandon-material-web.md)).
  Un jeu de composants Tailwind (`@layer components` : `.btn`, `.card`, `.badge`,
  `.champ-texte`...) factorise l'apparence des éléments récurrents plutôt que de
  répéter de longues listes de classes utilitaires dans chaque template.

### 12.4 Responsive

Les deux espaces sont **mobile-first** : on stylise d'abord pour smartphone, puis on
ajoute les adaptations desktop via les breakpoints Tailwind (`sm:`, `md:`, `lg:`). Le
site public est prioritaire sur ce point (majorité de trafic lecteur attendu sur
mobile), mais le back-office doit rester utilisable sur smartphone/tablette (Thierry
pouvant vouloir publier une actualité ou modérer un avis depuis son téléphone).

### 12.5 Icônes

Icônes en **SVG inline**, jamais en police d'icônes ni en librairie JS chargée à
l'exécution (cf. [ADR-0009](decisions/0009-abandon-material-web.md)). Sourcées depuis
[Heroicons](https://heroicons.com/) (MIT), intégrées comme fragments Thymeleaf
paramétrés dans `templates/<espace>/fragments/icons.html` :

```html
<span th:replace="~{backoffice/fragments/icons :: users('h-5 w-5')}"></span>
```

Un fragment par icône, nommé d'après le nom Heroicons (camelCase). Le paramètre
`clazz` fixe la taille/couleur via des classes Tailwind (`h-5 w-5 text-slate-400`) ;
la couleur suit `currentColor` par défaut, donc hérite naturellement de la couleur du
texte environnant sauf classe `text-*` explicite.

## 13. Documentation vivante

`/docs` fait partie de la definition of done : toute création de domaine, tout
changement de règle d'architecture, toute décision structurante se traduit par une
mise à jour de ce dossier **dans le même travail**, pas après coup.
