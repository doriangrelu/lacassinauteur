// Images du back-office : compression dans le navigateur, puis contrôle de taille,
// AVANT l'envoi.
//
// 1. Compression : le serveur réduit de toute façon chaque image à 1600 px et la
//    convertit en WebP (CwebpConversionAdapter). Envoyer une photo de téléphone de
//    4000 px / 12 Mo ne sert donc à rien : on la redessine ici en 1600 px max
//    (JPEG qualité 0,85 ; PNG conservé en PNG pour la transparence), et le fichier
//    réduit remplace l'original dans le champ. Résultat publié identique, envoi
//    10 à 20 fois plus léger. Au moindre échec (format non décodable par le
//    navigateur, API absente…), l'original est gardé tel quel.
// 2. Contrôle de taille : limites fournies par le serveur (attributs data-* de
//    <body>, depuis spring.servlet.multipart.*) — le serveur vérifie de toute façon
//    (LimiteTailleUploadFilter) ; ici on évite seulement un envoi voué à l'échec.
(() => {
    const octetsMaxFichier = Number(document.body.dataset.tailleMaxFichier);
    const octetsMaxRequete = Number(document.body.dataset.tailleMaxRequete);
    if (!octetsMaxFichier || !octetsMaxRequete) {
        return;
    }

    const DIMENSION_MAX = 1600;
    const SEUIL_COMPRESSION = 1024 * 1024;
    const QUALITE_JPEG = 0.85;
    const CLASSE_MESSAGE = 'message-erreur-fichier';
    const CONSEIL = 'Choisissez une image plus légère (sur iPhone : taille « Moyenne » à l\'envoi).';

    const enMo = (octets) => (octets / (1024 * 1024)).toLocaleString('fr-FR', {maximumFractionDigits: 1});

    const effacerMessage = (champ) => {
        const suivant = champ.nextElementSibling;
        if (suivant?.classList.contains(CLASSE_MESSAGE)) {
            suivant.remove();
        }
    };

    const afficherMessage = (champ, texte) => {
        effacerMessage(champ);
        const message = document.createElement('p');
        message.className = CLASSE_MESSAGE;
        message.setAttribute('role', 'alert');
        message.textContent = texte;
        champ.insertAdjacentElement('afterend', message);
    };

    const chargerImage = (fichier) => new Promise((resoudre, rejeter) => {
        const url = URL.createObjectURL(fichier);
        const image = new Image();
        image.onload = () => {
            URL.revokeObjectURL(url);
            resoudre(image);
        };
        image.onerror = () => {
            URL.revokeObjectURL(url);
            rejeter(new Error('image illisible'));
        };
        // Une <img> applique l'orientation EXIF des photos de téléphone (comportement
        // par défaut des navigateurs récents), y compris quand on la dessine ensuite
        // dans un canvas.
        image.src = url;
    });

    const compresser = async (fichier) => {
        const estPng = fichier.type === 'image/png';
        const compressible = /^image\/(jpeg|png|webp|heic|heif)$/i.test(fichier.type)
            || /\.(heic|heif)$/i.test(fichier.name);
        if (!compressible) {
            return fichier; // GIF (animation), types inconnus : tels quels.
        }
        try {
            const image = await chargerImage(fichier);
            const largeur = image.naturalWidth;
            const hauteur = image.naturalHeight;
            const echelle = Math.min(1, DIMENSION_MAX / Math.max(largeur, hauteur));
            if (echelle === 1 && fichier.size <= SEUIL_COMPRESSION) {
                return fichier;
            }
            const canvas = document.createElement('canvas');
            canvas.width = Math.round(largeur * echelle);
            canvas.height = Math.round(hauteur * echelle);
            const contexte = canvas.getContext('2d');
            if (!estPng) {
                contexte.fillStyle = '#ffffff'; // JPEG sans transparence : fond blanc.
                contexte.fillRect(0, 0, canvas.width, canvas.height);
            }
            contexte.drawImage(image, 0, 0, canvas.width, canvas.height);
            const type = estPng ? 'image/png' : 'image/jpeg';
            const blob = await new Promise((resoudre) => canvas.toBlob(resoudre, type, QUALITE_JPEG));
            if (!blob || blob.size >= fichier.size) {
                return fichier;
            }
            const nomSansExtension = fichier.name.replace(/\.[^.]+$/, '') || 'image';
            return new File([blob], `${nomSansExtension}.${estPng ? 'png' : 'jpg'}`,
                {type, lastModified: Date.now()});
        } catch (erreur) {
            return fichier;
        }
    };

    const remplacerFichiers = (champ, fichiers) => {
        try {
            const transfert = new DataTransfer();
            fichiers.forEach((fichier) => transfert.items.add(fichier));
            champ.files = transfert.files;
            return true;
        } catch (erreur) {
            return false; // Navigateur trop ancien : on garde l'original.
        }
    };

    // Compression en cours : boutons d'envoi désactivés, pour ne pas envoyer
    // l'original (ou rien) pendant le traitement.
    const compressionsEnCours = new WeakMap();
    const basculerEnvoi = (formulaire, actif) => {
        formulaire?.querySelectorAll('button[type="submit"], button:not([type]), input[type="submit"]')
            .forEach((bouton) => {
                bouton.disabled = !actif;
            });
    };

    const verifierTaille = (champ) => {
        const tropGros = [...champ.files].find((fichier) => fichier.size > octetsMaxFichier);
        if (tropGros) {
            afficherMessage(champ, `Image trop lourde (${enMo(tropGros.size)} Mo) : `
                + `${enMo(octetsMaxFichier)} Mo maximum. ${CONSEIL}`);
            champ.value = '';
        }
    };

    document.addEventListener('change', async (evenement) => {
        const champ = evenement.target;
        if (!(champ instanceof HTMLInputElement) || champ.type !== 'file' || champ.files.length === 0) {
            return;
        }
        effacerMessage(champ);
        const formulaire = champ.form;
        const originaux = [...champ.files];

        if (formulaire) {
            compressionsEnCours.set(formulaire, (compressionsEnCours.get(formulaire) ?? 0) + 1);
            basculerEnvoi(formulaire, false);
        }
        try {
            const compresses = await Promise.all(originaux.map(compresser));
            const modifie = compresses.some((fichier, index) => fichier !== originaux[index]);
            // Si l'utilisateur a changé de fichier entre-temps, ne pas écraser son choix.
            const toujoursLeMeme = champ.files.length === originaux.length
                && [...champ.files].every((fichier, index) => fichier === originaux[index]);
            if (modifie && toujoursLeMeme) {
                remplacerFichiers(champ, compresses);
            }
        } finally {
            if (formulaire) {
                const restant = compressionsEnCours.get(formulaire) - 1;
                compressionsEnCours.set(formulaire, restant);
                if (restant === 0) {
                    basculerEnvoi(formulaire, true);
                }
            }
        }
        verifierTaille(champ);
    });

    document.addEventListener('submit', (evenement) => {
        const formulaire = evenement.target;
        if (!(formulaire instanceof HTMLFormElement)) {
            return;
        }
        if ((compressionsEnCours.get(formulaire) ?? 0) > 0) {
            evenement.preventDefault();
            evenement.stopImmediatePropagation();
            return;
        }
        const champs = [...formulaire.querySelectorAll('input[type="file"]')];
        const fichiers = champs.flatMap((champ) => [...champ.files]);
        if (fichiers.length === 0) {
            return;
        }
        const total = fichiers.reduce((somme, fichier) => somme + fichier.size, 0);
        const tropGros = fichiers.find((fichier) => fichier.size > octetsMaxFichier);
        if (!tropGros && total <= octetsMaxRequete) {
            return;
        }
        evenement.preventDefault();
        evenement.stopImmediatePropagation();
        afficherMessage(champs[0], tropGros
            ? `Image trop lourde (${enMo(tropGros.size)} Mo) : ${enMo(octetsMaxFichier)} Mo maximum par image. ${CONSEIL}`
            : `Images trop lourdes au total (${enMo(total)} Mo) : ${enMo(octetsMaxRequete)} Mo maximum pour le formulaire.`);
        champs[0].scrollIntoView({block: 'center', behavior: 'smooth'});
    }, true);
})();
