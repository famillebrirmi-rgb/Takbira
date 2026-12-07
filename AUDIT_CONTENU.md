# Vérification des contenus religieux — Takbira V2 09.00.00

À faire relire par une personne de science avant la publication. Cocher chaque ligne une fois vérifiée.

## 1. Coran
- **Texte arabe** : écriture ʿuthmânî fournie par l'API Quran.com (secours : AlQuran.cloud, édition `quran-uthmani` issue de Tanzil). L'appli n'altère pas le texte.
- **Contrôle automatique** : chaque sourate téléchargée doit avoir le nombre exact de versets ; sinon elle est rejetée et retéléchargée.
- **Traduction** : Muhammad Hamidullah (Quran.com, traduction n° 31 ; secours AlQuran.cloud `fr.hamidullah`).
- **Phonétique** : générée automatiquement depuis la translittération (assimilation des lettres solaires, voyelles longues, chadda). ⚠️ À valider sur un échantillon : Al-Fâtiḥa, Al-Ikhlâṣ, Al-Falaq, An-Nâs, Âyat al-Kursî, et 3 versets longs avec madd et idghâm.
- [ ] Texte arabe conforme sur 5 sourates prises au hasard (comparer à un muṣḥaf de Médine)
- [ ] Phonétique validée sur l'échantillon ci-dessus

## 2. Récitations
Mishary Al-Afasy · Mahmoud Khalil Al-Husary (dont « mode enseignant ») · Muhammad Al-Minshawi · Abdul Basit Abdus-Samad · Abdur-Rahman As-Sudais (Quran.com / EveryAyah).
- [ ] Écoute complète de 3 sourates par récitant, verset affiché = verset récité

## 3. Adhkar intégrés (14) — références contrôlées

| Dhikr | Moment | Nombre | Référence | Degré | Rapporteur | ✓ |
|---|---|---|---|---|---|---|
| Aṣbaḥnâ wa aṣbaḥa l-mulku lillâh | matin | 1 | Muslim 2723 | Ṣaḥîḥ | ʿAbdullâh ibn Masʿûd | [ ] |
| Amsaynâ wa amsâ l-mulku lillâh | soir | 1 | Muslim 2723 | Ṣaḥîḥ | ʿAbdullâh ibn Masʿûd | [ ] |
| Sayyid al-istighfâr | matin/soir | 1 | al-Bukhârî 6306 | Ṣaḥîḥ | Shaddâd ibn Aws | [ ] |
| Allâhumma bika aṣbaḥnâ | matin | 1 | at-Tirmidhî 3391 | Ḥasan | Abû Hurayra | [ ] |
| Allâhumma bika amsaynâ | soir | 1 | at-Tirmidhî 3391 | Ḥasan | Abû Hurayra | [ ] |
| Bismillâhi lladhî lâ yaḍurru… | matin/soir | 3 | Abû Dâwûd 5088 · at-Tirmidhî 3388 | Ḥasan ṣaḥîḥ | ʿUthmân ibn ʿAffân | [ ] |
| Aʿûdhu bi-kalimâti llâhi t-tâmmât… | soir | 3 | Muslim 2709 | Ṣaḥîḥ | Abû Hurayra | [ ] |
| Subḥâna llâhi wa bi-ḥamdih | matin/soir | 100 | Muslim 2692 | Ṣaḥîḥ | Abû Hurayra | [ ] |
| Al-Ikhlâṣ, Al-Falaq, An-Nâs | matin/soir | 3 | Abû Dâwûd 5082 | Ḥasan | ʿAbdullâh ibn Khubayb | [ ] |
| Âyat al-Kursî | coucher | 1 | al-Bukhârî 2311 | Ṣaḥîḥ | Abû Hurayra | [ ] |
| Deux derniers versets d'Al-Baqara | coucher | 1 | al-Bukhârî 5009 | Ṣaḥîḥ | Abû Masʿûd al-Anṣârî | [ ] |
| Souffler dans les mains (3 Qul) | coucher | 3 | al-Bukhârî 5017 | Ṣaḥîḥ | ʿÂʾisha | [ ] |
| Bismika llâhumma amûtu wa aḥyâ | coucher | 1 | al-Bukhârî 6324 | Ṣaḥîḥ | Ḥudhayfa ibn al-Yamân | [ ] |
| Al-ḥamdu lillâhi lladhî aḥyânâ… | réveil | 1 | al-Bukhârî 6324 | Ṣaḥîḥ | Ḥudhayfa ibn al-Yamân | [ ] |

Contrôle effectué : les références, rapporteurs, nombres de répétitions et moments correspondent aux recueils cités (vérification documentaire, sans relecture du texte arabe intégral de chaque dhikr). Reste à vérifier : le texte arabe complet, sa phonétique et la traduction française de chaque dhikr.

## 4. Hadiths
- Source : jeu de données ouvert **fawazahmed0/hadith-api** (domaine public). Traductions françaises **non relues** par un savant : l'appli l'indique et renvoie vers Sunnah.com.
- [ ] Contrôle de 20 hadiths au hasard (texte, numérotation, degré) contre Sunnah.com
- [ ] Décider : garder la bibliothèque complète, ou se limiter aux recueils dont la traduction a été relue

## 5. Signalements
Les signalements (⚑) arrivent par e-mail une fois `SUPPORT_EMAIL` renseigné dans `source/iqra.html`.
