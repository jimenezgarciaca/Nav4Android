# Nav4Android

Cliente Android para Navidrome (API Subsonic/OpenSubsonic) con Android Auto.

## Origen y licencia

Nav4Android es un fork independiente de [Tempus](https://github.com/eddyizm/tempus), creado a partir del commit `f828564` (Tempus 4.31.0) el 8 de noviembre de 2026. No sigue los cambios posteriores de Tempus.

El código se distribuye bajo la licencia GPL-3.0, la misma que el proyecto original (ver `LICENSE`). Este repositorio contiene modificaciones respecto a Tempus; el historial de git identifica cada cambio y su fecha, y `CHANGELOG.md` los resume.

## Descarga

El APK de la última publicación está en la release `ultima`: https://github.com/jimenezgarciaca/nav4android/releases/download/ultima/nav4android.apk

## Compilación

`.github/workflows/build.yml` compila en GitHub Actions. En pull requests y en ramas distintas de `main`, depuración y pruebas unitarias sin secretos. En `main` y al lanzarlo a mano, release firmada con los secretos `SIGNING_KEYSTORE_BASE64` y `SIGNING_STORE_PASSWORD` (alias `nav4android`) y publicada en la release `ultima`.

En local: `./gradlew assembleDebug`.

## Android Auto

Al instalarse fuera de Google Play, Android Auto solo muestra la aplicación si está activada la opción de desarrollador de fuentes desconocidas en los ajustes de Android Auto.
