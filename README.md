# Mon Salon — accueil épuré pour TV TCL (Google TV)

Ce que fait l'appli :
- Accueil sans publicité : heure, date, **Netflix, YouTube, Spotify**, plus « Autres applis » et « Réglages ».
- **Météo** : maintenant + demain + après-demain (Open-Meteo, position détectée automatiquement, Montréal par défaut).
- **Actu photo du jour** : articles des dernières 24 h (Phototrend, Focus Numérique, PetaPixel). Sinon : « Pas d'actu photo aujourd'hui ».
- **Fond d'écran = tes photos en format paysage uniquement** (les photos portrait sont ignorées automatiquement).
- **Veille** : après 5 min sans toucher la télécommande, l'interface disparaît, tes photos défilent (toutes les 20 s) et la luminosité baisse. Une touche de la télécommande la réveille.

## Où mettre les photos
Copie tes photos dans un dossier nommé **MiddleFrame** sur une clé USB, puis branche-la sur la télé.
Si ce dossier existe, seules ses photos sont utilisées ; sinon, toutes les photos paysage trouvées sur la télé.

## Compiler l'APK
Le dépôt GitHub compile tout seul (onglet *Actions*) à chaque modification.
Le fichier **MonSalon.apk** apparaît dans *Releases*.

## Installer sur la télé
1. Télé : Paramètres → Système → À propos → appuie 7 fois sur « Version d'Android TV » (ça active le mode développeur).
2. Installe l'appli **Downloader** (Play Store), puis autorise-la : Paramètres → Confidentialité → Sécurité → Sources inconnues → Downloader.
3. Dans Downloader, tape le lien de l'APK (dans *Releases*) et installe.
4. Ouvre **Mon Salon** et autorise l'accès aux photos.
5. Réglages (dans l'appli) → « Remplacer l'accueil Google TV » → active **Mon Salon**. Le bouton Accueil de la télécommande ouvrira l'appli au lieu de l'accueil avec les pubs.

## Économie d'énergie (réglages de la télé)
Paramètres → Système → Alimentation et énergie : active le mode économie d'énergie et désactive l'arrêt automatique si tu veux la laisser allumée.

## Optionnel : économiseur d'écran système
Google TV ne montre pas les économiseurs d'autres applis dans ses menus. Pour l'utiliser quand même (avec un ordinateur et ADB) :
`adb shell settings put secure screensaver_components ca.monsalon.tv/.PhotoDreamService`
