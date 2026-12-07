# Takbira — Préparer la publication sur le Google Play Store (V2 09.00.00)

## 1. Ce qui a été renforcé dans cette version

| Point | Ce qui est en place | Ce qu'il te reste à faire |
|---|---|---|
| **Qualité audio** | Fichiers téléchargés lus en local (zéro coupure) ; 1 nouvel essai automatique ; bascule vers EveryAyah si Quran.com échoue ou si la mise en mémoire tampon dépasse 12 s ; préchargement du verset suivant ; message clair hors connexion | Écouter 3–4 sourates complètes avec chaque récitant, en Wi-Fi, en 4G et en mode avion après téléchargement |
| **Exactitude religieuse** | Sources affichées (Réglages › À propos) ; contrôle des sourates téléchargées (nombre de versets) ; références des 14 adhkar vérifiées (voir `AUDIT_CONTENU.md`) ; bouton ⚑ Signaler partout | Faire relire `AUDIT_CONTENU.md` et un échantillon de phonétique par une personne qualifiée ; renseigner `SUPPORT_EMAIL` |
| **Performance / hors ligne** | Liste des sourates mémorisée (démarrage instantané) ; sourates ouvertes gardées en texte ; packs à télécharger ; polices intégrées à l'APK | — |
| **Gestion des téléchargements** | Réglages › 📥 Hors ligne : packs, sourate par sourate, progression, pause, annulation, Wi-Fi uniquement, espace utilisé, vérification + réparation, suppression | — |
| **Mises à jour** | Réglages › 🔄 Mises à jour : nouvelle version (GitHub Releases) ou renvoi au Play Store si installée depuis le Store ; vérification automatique quotidienne ; contrôle des contenus | Saisir ton dépôt GitHub dans l'appli (version hors Play Store) |
| **Accessibilité** | Mode grand confort, thème contraste élevé, boutons ≥ 48 px, taille du texte Android respectée, messages lus par TalkBack, focus visible | Tester avec TalkBack activé et police système au maximum |
| **Confidentialité** | Aucune collecte, aucun traceur ; page détaillée dans l'appli ; `docs/confidentialite.html` pour le Store | Publier la page (GitHub Pages) et remplir la fiche « Sécurité des données » (§4) |
| **Stabilité** | Code converti pour les WebView anciennes (Android 7+) ; reprise automatique si la page plante ; journal d'erreurs local ; mises en page testées en 320 px, 360 px, tablette portrait et paysage ; tests émulateurs Android 7/10/14 (workflow) | Lancer le workflow « Tests sur émulateurs » et lire le rapport de pré-lancement du Play Store |

## 2. Créer ta clé de publication (une seule fois, sur le Mac)

```bash
keytool -genkeypair -v -keystore iqra-upload.jks -alias iqra -keyalg RSA -keysize 2048 -validity 10000
base64 -i iqra-upload.jks | pbcopy     # copie la clé encodée dans le presse-papiers
```
⚠️ Garde `iqra-upload.jks` et ses mots de passe en lieu sûr (gestionnaire de mots de passe + sauvegarde).

Dans GitHub › ton dépôt › **Settings › Secrets and variables › Actions** › *New repository secret* :

| Nom | Valeur |
|---|---|
| `IQRA_KEYSTORE_BASE64` | le contenu copié par `base64` |
| `IQRA_KEYSTORE_PASSWORD` | mot de passe du fichier |
| `IQRA_KEY_ALIAS` | `iqra` |
| `IQRA_KEY_PASSWORD` | mot de passe de la clé |

Chaque compilation produit alors `Takbira-v….aab` (à envoyer au Play Store) et `Takbira-v….apk`, et publie une *Release* GitHub utilisée par « Vérifier les mises à jour ».
Le `versionCode` augmente automatiquement à chaque compilation.

## 3. Console Play (compte développeur : 25 $ une fois)

1. **Créer l'appli** : nom « Takbira — Coran en phonétique », langue français, gratuite.
   Identifiant du paquet : **`com.zak.takbira`** (définitif dès la première publication ; l'ancien `com.zak.iqra` n'a jamais été publié).
2. **Signature** : accepter « Signature d'application par Google Play » et envoyer le premier `.aab`.
3. **Tests** : commence par un **test fermé** (12 testeurs minimum pendant 14 jours pour les nouveaux comptes personnels), puis production.
4. **Rapport de pré-lancement** : Google teste automatiquement l'appli sur de vrais téléphones et tablettes ; corrige tout plantage signalé.
5. **Classification du contenu** : catégorie *Référence, actualités ou éducation* ; pas de violence, pas d'achats, pas d'échanges entre utilisateurs.
6. **Public cible** : 13 ans et plus (l'IA facultative contacte des services tiers) — ou retire l'IA pour viser les enfants.
7. **Politique de confidentialité** : URL de `docs/confidentialite.html` publiée (ex. `https://zstudi.github.io/takbira/confidentialite.html`).
8. **Permissions sensibles** : la localisation est « facultative, au premier plan, pour les horaires de prière ».

## 3 bis. Déclaration « service au premier plan » (obligatoire)
L'appli utilise un service de premier plan de type **lecture multimédia** (`mediaPlayback`) pour que la récitation
continue écran éteint. Dans la Console Play › *Contenu de l'appli* › **Services de premier plan** : coche
« Lecture multimédia », explique « Lecture de la récitation du Coran en arrière-plan, contrôlée par l'utilisateur
depuis la notification » et joins une courte vidéo (lancer une sourate, éteindre l'écran, la notification avec ⏯).

## 4. Fiche « Sécurité des données » — réponses proposées

- **L'appli collecte-t-elle ou partage-t-elle des données ?** → *Oui*, uniquement à cause de la fonction IA **facultative** :
  - *Messages / autre contenu créé par l'utilisateur* : partagé avec un fournisseur d'IA choisi par l'utilisateur, **facultatif**, non conservé par le développeur, finalité « Fonctionnalités de l'appli ».
- **Localisation** : non collectée (les horaires sont calculés sur l'appareil ; la position ne quitte pas le téléphone).
- **Données chiffrées en transit** : oui (HTTPS).
- **Suppression des données** : l'utilisateur peut tout effacer dans l'appli (Réglages › Données / Hors ligne) ; aucune donnée n'est stockée côté développeur.

> Si tu retires la fonction IA, tu peux répondre « Aucune donnée collectée ni partagée ».

## 5. Matrice de test avant publication

| Appareil | Écran | Android | À vérifier |
|---|---|---|---|
| Petit téléphone (ou émulateur 320×640) | 4–5" | 7 – 9 | Lisibilité, boutons, lecteur, clavier |
| Téléphone moyen | 6" | 11 – 13 | Parcours complet, téléchargement d'un pack |
| Téléphone récent | 6,5" | 14 – 16 | Bord à bord, retour par geste, thème clair |
| Tablette 8–10" | portrait + paysage | 12+ | Mise en page centrée, Mode Salon |
| Un appareil avec police système au maximum + TalkBack | | | Accessibilité |

Scénarios : premier lancement sans réseau · télécharger « Juz ʿAmma » en Wi-Fi puis écouter en mode avion · couper le réseau en pleine récitation · tourner l'écran · basculer d'appli pendant un téléchargement · mettre à jour l'APK par-dessus l'ancienne version (données conservées).

## 6. Fiche Play Store (proposition)

**Description courte (80 car.)** : Apprends le Coran en phonétique française, verset par verset, même hors ligne.

**Description longue** :
Takbira t'aide à lire et mémoriser le Coran sans savoir lire l'arabe.
• Chaque mot s'allume pendant la récitation, avec sa phonétique française et son sens
• 6 récitants dont Al-Husary « mode enseignant », vitesse réglable, répétition, pause pour répéter
• Hors ligne : télécharge tes sourates et écoute-les sans connexion
• Adhkar du matin, du soir et du coucher avec compteur, références et authenticité
• Bibliothèque de hadiths en français, avec l'arabe et sa phonétique
• Horaires de prière, révisions espacées, quiz, notes et carnets d'étude
• Grand confort, contraste élevé, thèmes, Mode Salon pour la TV
Gratuit, sans publicité, sans compte. Tes données restent sur ton téléphone.
