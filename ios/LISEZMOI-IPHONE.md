# Takbira pour iPhone et iPad — V2 26.02.00

L'appli iPhone est construite à partir de **la même page** que l'APK et l'appli Windows
(`source/iqra.html`) : toutes les nouveautés arrivent en même temps sur les trois plateformes.

## Obtenir le fichier .ipa

### Automatiquement, avec GitHub (rien à installer)
1. Envoie le projet sur ton dépôt GitHub, comme d'habitude (y compris le dossier caché `.github`
   et le dossier `ios`).
2. Onglet **Actions** › « Construire Takbira pour iPhone (IPA non signée) » se lance tout seul
   (environ 6 à 10 minutes, sur un Mac fourni par GitHub). Pour le relancer à la main :
   **Run workflow**.
3. Quand c'est vert ✅ : onglet **Releases** › `v2.26.02.00` › **`Takbira-iPhone-v2.26.02.00.ipa`**,
   à côté de l'APK et de l'installateur Windows (aussi dans l'exécution › *Artifacts*).

> Dépôt **privé** : GitHub décompte les minutes Mac ×10 (une IPA ≈ 60 à 100 minutes du quota
> gratuit de 2 000 min/mois). Dépôt public : gratuit. La compilation iPhone ne se relance que si
> la page, le dossier `ios` ou les outils de construction changent.

### Sur ton MacBook (Xcode installé)
```bash
bash ios/construire.sh
```
Résultat : `ios/build/Takbira-iPhone-v2.26.02.00.ipa`.

## Installer l'IPA (signature au moment de l'installation)

L'IPA **n'est pas signée** : Apple impose qu'elle soit signée avec ton identifiant Apple au moment
de l'installation. Trois outils gratuits le font pour toi.

### Sideloadly (le plus simple, Mac ou Windows)
1. Installe **Sideloadly** (sideloadly.io). Sous Windows : **iTunes** et **iCloud** version site Apple.
2. Branche l'iPhone en USB, déverrouille-le, accepte « Faire confiance à cet ordinateur ».
3. Glisse le fichier `.ipa` dans Sideloadly, saisis ton identifiant Apple, clique **Start**.
4. Sur l'iPhone :
   - **Réglages › Confidentialité et sécurité › Mode développeur** › activer (redémarrage) ;
   - **Réglages › Général › VPN et gestion de l'appareil** › ton identifiant › **Faire confiance**.

### AltStore / SideStore
AltStore (altstore.io) avec AltServer sur ton Mac ou PC, puis **My Apps › +** › choisis l'IPA.
SideStore renouvelle ensuite l'appli directement depuis l'iPhone.

### Xcode (ton MacBook)
Ouvre `ios/Iqra.xcodeproj` (après `bash ios/construire.sh`, qui prépare la page), choisis ton
identifiant dans **Signing & Capabilities › Team**, branche l'iPhone, ▶ **Run**.

## Durée de validité
- Identifiant Apple **gratuit** : 7 jours, puis renouvellement en 1 clic (tes données sont conservées).
  3 applis maximum installées ainsi.
- **Programme développeur Apple (99 €/an)** : 1 an, TestFlight pour tes proches, puis App Store.
  Il suffira alors d'ajouter la signature à la compilation : le reste ne change pas.

## Ce qui est propre à l'iPhone
- Récitation audible en mode silencieux et qui continue écran verrouillé.
- **Pause automatique** pendant un appel, Siri, une alarme ou quand une autre appli joue du son,
  reprise à la fin de l'appel ; pause quand le casque ou les écouteurs sont débranchés.
- Micro de la **Récitation** : iOS demande l'autorisation une seule fois.
- **Hors ligne natif** (Réglages › 📥 Hors ligne) dans le stockage de l'appli.
- Glisser depuis le bord gauche pour revenir, vibrations, partage iOS pour les exports.
- « Vérifier les mises à jour » propose la nouvelle IPA publiée sur ton dépôt.

## À vérifier sur un vrai iPhone (non testable sans appareil)
- La pause/reprise pendant un appel et au débranchement du casque.
- L'enchaînement des pistes d'une liste de lecture écran verrouillé.
- Les commandes de l'écran verrouillé (WebKit les relie à la page : titre, lecture/pause,
  piste suivante/précédente dans une liste).
