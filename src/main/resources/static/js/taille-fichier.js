// Contrôle de la taille des images AVANT l'envoi (back-office).
//
// Les limites viennent du serveur (attributs data-* posés sur <body> par le
// layout, depuis spring.servlet.multipart.*) : une seule source de vérité. Le
// serveur vérifie de toute façon (LimiteTailleUploadFilter) ; ce script évite
// seulement d'attendre la fin d'un envoi voué à l'échec, et bloque l'envoi.
(() => {
    const octetsMaxFichier = Number(document.body.dataset.tailleMaxFichier);
    const octetsMaxRequete = Number(document.body.dataset.tailleMaxRequete);
    if (!octetsMaxFichier || !octetsMaxRequete) {
        return;
    }

    const enMo = (octets) => (octets / (1024 * 1024)).toLocaleString('fr-FR', {maximumFractionDigits: 1});
    const CLASSE_MESSAGE = 'message-erreur-fichier';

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

    const fichiersDe = (formulaire) => [...formulaire.querySelectorAll('input[type="file"]')]
        .flatMap((champ) => [...champ.files]);

    document.addEventListener('change', (evenement) => {
        const champ = evenement.target;
        if (!(champ instanceof HTMLInputElement) || champ.type !== 'file') {
            return;
        }
        effacerMessage(champ);
        const tropGros = [...champ.files].find((fichier) => fichier.size > octetsMaxFichier);
        if (tropGros) {
            afficherMessage(champ, `Image trop lourde (${enMo(tropGros.size)} Mo) : ${enMo(octetsMaxFichier)} Mo maximum. `
                + 'Choisissez une image plus légère (sur iPhone : taille « Moyenne » à l\'envoi).');
            champ.value = '';
        }
    });

    document.addEventListener('submit', (evenement) => {
        const formulaire = evenement.target;
        if (!(formulaire instanceof HTMLFormElement)) {
            return;
        }
        const fichiers = fichiersDe(formulaire);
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
        const premierChamp = formulaire.querySelector('input[type="file"]');
        afficherMessage(premierChamp, tropGros
            ? `Image trop lourde (${enMo(tropGros.size)} Mo) : ${enMo(octetsMaxFichier)} Mo maximum par image.`
            : `Images trop lourdes au total (${enMo(total)} Mo) : ${enMo(octetsMaxRequete)} Mo maximum pour le formulaire.`);
        premierChamp.scrollIntoView({block: 'center', behavior: 'smooth'});
    }, true);
})();
