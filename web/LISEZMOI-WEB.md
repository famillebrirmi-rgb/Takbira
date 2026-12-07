# Takbira en ligne — un lien pour tout le monde (Chrome, ordinateur et téléphone)

Adresse prévue : **https://zstudi.github.io/takbira/**

La version en ligne est la même appli que l'APK : minifiée, obfusquée par la CI, et **verrouillée
sur son adresse** (une copie mise ailleurs affiche « copie non officielle »). Elle s'installe comme
une appli depuis Chrome (⋮ › « Installer Takbira » ou « Ajouter à l'écran d'accueil ») et s'ouvre
même hors connexion après la première visite.

## Mise en ligne (une seule fois, 3 minutes)

Le site va dans le dépôt public spécial **`zstudi.github.io`**, dans un dossier **`takbira`**.
Le dépôt du code (`IQRA`) reste privé : seul le site (la page protégée) est public.

1. Sur GitHub : **+ › New repository**, nom **`zstudi.github.io`** (exactement), **Public**,
   coche **Add a README file**, puis **Create repository**.
   (Si ce dépôt existe déjà, passe directement à l'étape 2.)
2. Dézippe `Takbira-Site-GitHubPages-….zip` : tu obtiens un dossier **`takbira`**.
3. Dans le dépôt `zstudi.github.io` : **Add file › Upload files**, glisse **le dossier `takbira` entier**,
   puis **Commit changes**.
4. Après 1 à 2 minutes, **https://zstudi.github.io/takbira/** fonctionne pour tout le monde.
   Si c'est encore « 404 » après 5 minutes : **Settings › Pages**, *Source* = **Deploy from a branch**,
   *Branch* = **main** / **(root)**, **Save**.

Un ancien dossier `iqra` éventuellement publié peut être supprimé du dépôt `zstudi.github.io`.

## Mise à jour automatique à chaque version (facultatif)

1. GitHub › photo de profil › **Settings › Developer settings › Personal access tokens ›
   Fine-grained tokens › Generate new token** : accès au seul dépôt **zstudi/zstudi.github.io**,
   permission **Contents : Read and write**. Copie le jeton.
2. Dépôt privé **IQRA › Settings › Secrets and variables › Actions › New repository secret** :
   nom **`IQRA_WEB_TOKEN`**, valeur = le jeton (le nom du secret ne change pas avec le nouveau nom de l'appli).
3. Désormais, chaque envoi du projet remplace le dossier `takbira/` du site par la nouvelle version
   (workflow « Construire Takbira en ligne »). Par sécurité, le workflow refuse de publier dans le dépôt du code.

## Autre adresse ?

Le verrou n'accepte que `zstudi.github.io`. Pour un nom de domaine à toi, ajoute dans
**Settings › Secrets and variables › Actions › Variables** : `IQRA_WEB_HOSTS` (ex. `takbira.fr`) et
`IQRA_WEB_URL` (ex. `https://takbira.fr/`), puis relance le workflow.

## Page relais des vidéos YouTube (`yt.html`)

Depuis 2025, YouTube refuse les lecteurs intégrés dans une page qui n'envoie pas d'adresse d'origine (« Erreur 153 »).
C'est le cas de Takbira ouvert comme fichier local et de l'appli iPhone : leurs vidéos YouTube passent alors par
`https://zstudi.github.io/takbira/yt.html`, publiée avec le reste du site. Garde ce fichier à côté de `index.html`.
Les applis Android et Windows et le site lui-même n'en ont pas besoin.
