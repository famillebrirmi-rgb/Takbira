# Takbira — Sécurité et protection (V2 15 « Forteresse »)

## Ce qui protège l'appli

| Couche | Ce qu'elle fait |
|---|---|
| Minification + obfuscation | Le JavaScript est compacté puis brouillé à chaque compilation GitHub. |
| Scellé chiffré | `assets/index.html` n'existe plus dans l'APK : il est chiffré (AES-256-GCM) dans `index.html.enc` et déchiffré en mémoire. |
| Clé liée à la signature | La clé du scellé est dérivée du certificat qui signe l'APK. Un APK modifié et re-signé affiche « Cette copie a été modifiée » et ne s'ouvre pas. |
| Verrou d'hôte | Sortie de l'appli officielle, la page affiche « copie non officielle ». |
| R8 durci | Classes regroupées et renommées, journaux supprimés, débogage WebView coupé. |
| HTTPS partout | Trafic en clair interdit, sauf l'IA locale sur `localhost` et, depuis la V2 19, la lecture de `hisnulmuslim.com` (site uniquement en http). |
| Pont réseau limité (V2 19) | `Android.netGet` ne lit que des domaines fixés dans le code (hisnulmuslim.com, opendua, mp3quran.net). Chaque redirection est revérifiée ; tout autre site est refusé. |
| Bêtas contrôlées | Chaque bêta porte le prénom du testeur et une date d'expiration. |
| Tatouage invisible | L'identifiant du build (et du testeur) est caché à côté du numéro de version. |
| Contrôle automatique | La compilation échoue si du code lisible ou la page en clair se retrouve dans l'APK. |

## À faire une seule fois

1. **Rendre le dépôt GitHub privé** : Settings → General → Danger Zone → Change visibility. Sans cela, tout le reste est inutile : le code source est dans `source/iqra.html`.
2. **Créer la clé de publication** (à garder précieusement, avec une copie hors ligne) :
   ```
   keytool -genkeypair -keystore iqra-upload.jks -alias iqra -keyalg RSA -keysize 4096 -validity 10000
   base64 -w0 iqra-upload.jks      # macOS : base64 -i iqra-upload.jks
   ```
   Puis dans GitHub → Settings → Secrets and variables → Actions, créer :
   `IQRA_KEYSTORE_BASE64`, `IQRA_KEYSTORE_PASSWORD`, `IQRA_KEY_ALIAS` (= `iqra`), `IQRA_KEY_PASSWORD`.
3. **Avant de publier sur Google Play** : Google re-signe l'appli avec sa propre clé. Copier l'empreinte SHA-256 de la « clé de signature d'application » (Play Console → Intégrité de l'appli → Signature d'application) dans le secret `PLAY_CERT_SHA256`. **Sans ce secret, la version du Play Store affichera « copie modifiée ».**
4. **Déposer une preuve d'antériorité** : chaque compilation produit `PREUVE_ANTERIORITE.txt` (empreintes de toutes les sources). La déposer avec le code dans une enveloppe e-Soleau (INPI).
5. **Publier l'empreinte de signature** (fichier `EMPREINTE.txt` de la compilation) sur ta page officielle. Les utilisateurs la comparent dans Moi → Réglages → À propos → Authenticité.

## Envoyer une bêta à un proche

GitHub → Actions → « Construire Takbira » → Run workflow → saisir le prénom du testeur et le nombre de jours (par exemple 30).
L'APK obtenu affiche « bêta J-30 », porte le prénom du testeur et cesse de s'ouvrir après la date. Il n'est pas publié dans les Releases.
Le mieux reste le **test interne de la Play Console** (100 testeurs invités par e-mail, aucun fichier à envoyer).

## Limites, sans détour

- Aucune protection côté téléphone n'est absolue : une personne experte et outillée (Frida, téléphone rooté) peut récupérer la page une fois déchiffrée en mémoire. Ces couches rendent la copie longue et coûteuse, pas impossible.
- Les noms des fonctions globales et des méthodes du pont Android restent lisibles après obfuscation.
- Les versions déjà partagées (APK et fichiers `.html` d'avant la V2 15) ne sont pas protégées et ne peuvent pas être rappelées.
- Perdre la clé de publication, c'est ne plus pouvoir mettre l'appli à jour : garde-en une copie.
- La version iPhone et la version TV ne sont pas encore scellées.
- La version Windows est scellée (voir ci-dessous), mais pas encore signée numériquement : Windows affiche un avertissement au premier lancement.

## Version Windows (V2 22.01)

Mêmes principes que l'APK, adaptés à Windows (détails : `windows/LISEZMOI-WINDOWS.md`) :

| Couche | Ce qu'elle fait |
|---|---|
| Obfuscation | Même chaîne que l'APK (`IQRA_OBF=1`). |
| Verrou d'hôte | `IQRA_LOCK=win` : la page ne tourne que sur l'hôte virtuel `appassets.iqra.example` de l'exe, avec le pont `IqraWin` injecté par lui. |
| Scellé | `tools/seal_windows.mjs` : gzip, AES-256-CBC, HMAC-SHA256. La page n'existe que chiffrée dans `Takbira.exe` et n'est jamais écrite sur le disque. Une altération est refusée au démarrage. |
| Pont limité | `IqraWin.netGet` ne lit que la même liste fermée de sites que l'APK (hisnulmuslim.com, opendua, mp3quran.net). Chaque redirection est revérifiée. |
| Autorisations | Position, micro, notifications et presse-papiers : accordés seulement à la page de l'appli. Les autres sites s'ouvrent dans le navigateur. Outils de développement et menu contextuel désactivés. |
| Contrôle automatique | La compilation échoue si la page en clair ou du code lisible se retrouve dans l'exe. |

À faire : ne jamais publier `windows/IqraWin/SealKey.g.cs` (fichier généré, exclu par `.gitignore`). Pour supprimer l'avertissement SmartScreen, ajouter une signature de code dans la CI.

## Version iPhone (V2 23.01)

- La page est la même que celle de l'APK : minifiée, obfusquée, tatouée avec le numéro de build,
  et **verrouillée** : elle refuse de tourner hors de l'appli Takbira (page locale + ponts natifs
  `iqra` et `iqraOff` injectés par l'appli).
- Différence avec Android et Windows : la page n'est **pas chiffrée** dans l'IPA. Une IPA non signée
  n'a ni clé de signature ni chiffrement Apple sur lesquels appuyer un scellé ; quelqu'un qui ouvre
  le fichier .ipa (c'est un zip) lit donc la page obfusquée. Le chiffrement pourra être ajouté
  quand l'appli sera signée avec un compte développeur Apple.
- Rien de secret n'est dans le projet iOS : aucun fichier à exclure avant de publier le dépôt.

