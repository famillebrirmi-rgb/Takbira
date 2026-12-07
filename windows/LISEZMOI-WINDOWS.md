# Takbira pour Windows

Takbira sous Windows 10 et 11, dans sa propre fenêtre, avec un menu Démarrer, un raccourci et la désinstallation habituelle.
C'est la même appli que sur Android : même page, même progression, mêmes modules.

## Comment c'est fait

| Élément | Choix |
|---|---|
| Fenêtre | .NET Framework 4.8, inclus dans Windows 10 et 11 : rien à installer en plus |
| Affichage | Microsoft Edge WebView2, préinstallé sur Windows 10 et 11 |
| Adresse de la page | `https://appassets.iqra.example/` (adresse virtuelle servie par l'exe). C'est un contexte sécurisé : la position GPS, le micro de la Récitation et le stockage hors ligne fonctionnent, contrairement au fichier HTML ouvert à la main. |
| Installation | Pour l'utilisateur, sans droits administrateur, dans `%LOCALAPPDATA%\Programs\Takbira` |
| Données | `%LOCALAPPDATA%\Takbira` (progression, réglages, sourates téléchargées). Elles sont gardées lors d'une mise à jour ou d'une désinstallation. |

## Obtenir l'installateur (GitHub Actions)

1. Pousse le projet sur GitHub (le dossier `windows/`, `tools/seal_windows.mjs` et `.github/workflows/build-windows.yml` compris).
2. L'onglet **Actions** lance « Construire Takbira pour Windows » à chaque envoi. Tu peux aussi le lancer à la main : Run workflow.
3. À la fin, l'artefact **Takbira-Windows-v…** contient :
   - `Takbira-Setup-v….exe` : l'installateur à distribuer ;
   - `Takbira-Windows-portable-v….zip` : la version sans installation (dézipper, lancer `Takbira.exe`) ;
   - `EMPREINTE-WINDOWS.txt` : l'empreinte du contenu à publier.
4. À chaque envoi sur `main`, l'installateur est aussi joint à la version publiée (même étiquette que l'APK). « Vérifier les mises à jour » le propose alors aux utilisateurs Windows.

Secret facultatif : `IQRA_WIN_KEY` (64 caractères hexadécimaux, par exemple `openssl rand -hex 32`) fixe la clé du scellé. Sans lui, une clé neuve est tirée à chaque compilation, ce qui suffit.

## Construire sur un PC Windows

Prérequis : Node.js 20, le SDK .NET 8, Python 3, et Inno Setup 6 (facultatif, pour l'installateur).

```
powershell -ExecutionPolicy Bypass -File windows\construire.ps1
```

## Premier lancement : l'avertissement de Windows

L'appli n'a pas encore de **signature numérique Microsoft** (certificat payant). Au premier lancement, Windows peut afficher « Windows a protégé votre ordinateur » :
cliquer sur **Informations complémentaires**, puis **Exécuter quand même**. L'avertissement disparaît quand un certificat de signature de code est ajouté (voir plus bas).

## Bon à savoir pour les utilisateurs

- **Position GPS** (horaires de prière) : Windows doit autoriser la localisation (Paramètres › Confidentialité et sécurité › Localisation). Sinon, il suffit de taper sa ville.
- **Voix arabe** (noms des lettres du jeu, mots du vocabulaire) : Paramètres › Heure et langue › Voix › Ajouter des voix › Arabe. Sans elle, le jeu affiche le nom de chaque lettre en écrit.
- **Micro** (Récitation bêta) : Paramètres › Confidentialité et sécurité › Microphone › « Autoriser les applications de bureau ».
- **Raccourcis** : F11 plein écran, Ctrl + molette pour zoomer, Alt + ← ou le bouton « précédent » de la souris pour revenir en arrière, Échap pour fermer un panneau.
- Une seule fenêtre à la fois : relancer Takbira ramène la fenêtre déjà ouverte.
- Les liens externes (Mawaqit, Sunnah.com…) s'ouvrent dans le navigateur par défaut.

## Protection (comme la « Forteresse » Android)

| Couche | Ce qu'elle fait |
|---|---|
| Obfuscation | Le JavaScript est minifié puis brouillé par la CI. |
| Scellé | La page n'existe pas en clair : elle est compressée, chiffrée (AES-256) et signée (HMAC-SHA256) dans `Takbira.exe`, puis déchiffrée en mémoire au démarrage. Un contenu modifié refuse de s'ouvrir. |
| Verrou d'hôte | Hors de l'exe officiel (fichier local, autre site), la page affiche « copie non officielle ». |
| Contrôle automatique | La compilation échoue si du code lisible se retrouve dans l'exe. |
| Empreinte | Affichée dans Réglages › À propos › Authenticité, et publiée par l'auteur. |

**Limites, sans détour** : une personne experte peut extraire la clé d'un exe .NET puis la page déchiffrée. Ces couches rendent la copie longue, pas impossible. Le point faible principal reste la diffusion du code source : garder le dépôt privé.

## Pour aller plus loin

- **Signature de code** : avec un certificat (Certum Open Source, SSL.com, Azure Trusted Signing…), signer `Takbira.exe` puis l'installateur avec `signtool` dans la CI. Cela supprime l'avertissement SmartScreen.
- **Microsoft Store** : un paquet MSIX est possible ensuite. Le Store signe l'appli lui-même.
