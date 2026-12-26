# Mes heures

Petite appli Android pour noter ses heures de travail : « J'arrive », « Je pars », total du mois, comparaison avec la fiche de paie et export Excel. Elle marche sans réseau. Les heures restent sur le téléphone, jamais dans ce repo.

**Installer :** ouvrir [mes-heures.apk](https://github.com/Trezalord/mes-heures/releases/latest/download/mes-heures.apk) sur un téléphone Android 8 ou plus récent.

## Envoyer une mise à jour

Tout envoi sur `main` lance les tests, puis met une version en ligne si tout passe.

- **Correction de la page** (`web/index.html`) : le téléphone la télécharge seul et l'applique à une ouverture suivante.
- **Changement du dossier `android/`** : augmenter `native` dans `version.properties`. L'appli affiche alors « Une mise à jour est disponible ».
- Si la nouvelle page a besoin de ce nouveau code Android, mettre aussi `needs` à la même valeur.

Une page qui ne démarre pas est abandonnée et la précédente revient. Ne pas renommer ni recréer le workflow : son numéro sert de numéro de version.

## Clé de signature

Le secret `SIGNING_KEY` contient la clé, en base64. Il faut en garder une copie hors de GitHub : sans elle, les téléphones refuseront les prochains APK.
