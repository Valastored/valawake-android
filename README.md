# ⏰ ValaWake

**Réveils automatiques selon ton emploi du temps.** ValaWake lit ton agenda (lien ICS, comme EpiValastor) et programme tout seul tes réveils avant ton premier cours de la journée.

## Fonctionnalités

- ⏰ **Plusieurs réveils** avant le premier cours (par défaut **2 h** et **1 h 30** avant) — ajoute ou supprime les délais que tu veux
- 🕛 **Pas de réveil si le premier cours commence à partir de 12:00** (heure réglable, ou désactivable)
- 🙈 **Cours ignorés** : décoche une matière, ValaWake se base sur le cours suivant de la journée. Fériés et vacances ignorés automatiquement
- 📅 Vue des **14 prochains jours** avec un interrupteur pour couper les réveils d'un jour précis
- 🔔 **Vraie alarme** : écran plein écran même téléphone verrouillé, boutons **Arrêter** / **Rappel** (5, 10 ou 15 min), sonnerie et vibration au choix
- 🔄 Synchro automatique toutes les 6 h + à l'ouverture, réveils reprogrammés après un redémarrage
- 🌗 Thème système, clair ou sombre
- 🧪 Bouton « Tester l'alarme »
- ⏰ **Réveils manuels** (onglet Réveils), comme l'horloge du téléphone : une fois ou jours choisis, nom et sonnerie propres à chaque réveil
- ⏳ **Minuteurs** : plusieurs en même temps, cercle de progression, +1 min, notification avec le temps restant, sonnerie plein écran à la fin
- ⏱️ **Chronomètre** avec tours (meilleur et pire tour en couleur), visible dans la notification
- 🔗 **Synchro avec [EpiValastor](https://github.com/Valastored/epivalastor-android)** (Réglages › EpiValastor) : les réveils suivent les emplois du temps activés dans EpiValastor et ignorent les matières qui y sont masquées

## 📥 Télécharger et installer

1. Sur ton téléphone Android (8.0 ou plus), télécharge **[ValaWake.apk](download/ValaWake.apk)** (bouton *Download raw file* sur la page du fichier).
2. Ouvre le fichier téléchargé. Si Android le demande, autorise **« Installer des applis inconnues »** pour ton navigateur ou ton gestionnaire de fichiers.
3. Appuie sur **Installer**. Si Play Protect affiche un avertissement, choisis **Plus de détails › Installer quand même** (l'app n'est simplement pas publiée sur le Play Store).

## 🔗 Ajouter ton emploi du temps (lien ICS)

1. Sur **Zeus** (https://zeus.ionis-it.com), clique sur **« Générer un lien ICS »**.
2. Choisis **Group**, puis sélectionne tes groupes **un par un**.
3. Copie le lien généré.
4. Dans ValaWake : **Réglages › Agendas › Ajouter**, colle le lien et valide.

Si tu utilises déjà EpiValastor sur le même téléphone, pas besoin de lien : active **Réglages › EpiValastor › Synchroniser avec EpiValastor**.

Tous les autres agendas au format ICS (Google Agenda, Outlook…) fonctionnent aussi.

## ✅ Pour que les réveils sonnent à coup sûr

Dans **Réglages › Fiabilité**, tout doit être vert :
- **Notifications** autorisées
- **Écran plein écran** autorisé (Android 14+)
- **Afficher par-dessus les autres applis** (pour que l'écran de réveil s'ouvre aussi quand le téléphone est déverrouillé)
- **Alarmes exactes** autorisées
- **Batterie sans restriction** (recommandé, pour la synchro en arrière-plan)

Puis appuie sur **Tester l'alarme** et verrouille l'écran : le réveil doit sonner 10 secondes après.

## 🛠️ Compiler soi-même

Ouvre le dossier dans **Android Studio** puis ▶ Run, ou :

```bash
./gradlew assembleRelease
```

Kotlin · Jetpack Compose · AlarmManager · WorkManager — minSdk 26, targetSdk 36.

---
Développé par **valastor**
