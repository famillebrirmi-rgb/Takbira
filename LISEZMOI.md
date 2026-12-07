# Takbira pour Android — V2 09.00.00

- `source/iqra.html` : **le fichier à modifier** (version lisible de l'appli).
- `app/src/main/assets/index.html` : version convertie pour Android 7+, régénérée automatiquement par GitHub
  (ou à la main : `node tools/build_android.mjs source/iqra.html app/src/main/assets/index.html`).
- `PLAY_STORE.md` : **guide de publication** (clé de signature, secrets GitHub, fiche Sécurité des données, tests).
- `AUDIT_CONTENU.md` : vérification des contenus religieux à faire valider.
- `docs/confidentialite.html` : politique de confidentialité à publier (GitHub Pages) pour la fiche Play Store.
- `CHANGELOG.md` : nouveautés, affichées dans la *Release* GitHub et dans l'appli (« Mises à jour »).
- `windows/` : **Takbira pour Windows** (fenêtre WebView2, installateur). Voir `windows/LISEZMOI-WINDOWS.md` ; compilé par le workflow « Construire Takbira pour Windows ».

## Compiler
Envoie ce dossier sur GitHub : l'onglet **Actions** produit l'APK (installation directe) et l'AAB (Play Store),
et publie une *Release* `v2.09.00.00`. Dans l'appli : Réglages › 🔄 Mises à jour › indique `ton-compte/ton-depot`.

Le workflow **Tests sur émulateurs** (lancement manuel) installe l'appli sur Android 7, 10 et 14,
vérifie qu'elle ne plante pas et fournit une capture d'écran de chacun.

## Version iPhone et iPad

Voir `ios/LISEZMOI-IPHONE.md` : l'IPA (non signée) est fabriquée par GitHub Actions avec chaque version, ou sur ton Mac avec `bash ios/construire.sh`.

## Version en ligne (Chrome, pour tout le monde)

Voir `web/LISEZMOI-WEB.md` : la page protégée publiée sur https://zstudi.github.io/takbira/, installable depuis Chrome.
