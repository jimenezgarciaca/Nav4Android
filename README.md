# Nav4Android

Cliente Android para Navidrome (API Subsonic/OpenSubsonic) con Android Auto.

## Origen y licencia

Nav4Android es un fork independiente de [Tempus](https://github.com/eddyizm/tempus), creado a partir del commit `f828564` (Tempus 4.31.0) el 8 de noviembre de 2026. No sigue los cambios posteriores de Tempus.

El código se distribuye bajo la licencia GPL-3.0, la misma que el proyecto original (ver `LICENSE`). Este repositorio contiene modificaciones respecto a Tempus; el historial de git identifica cada cambio y su fecha.

## Cambios respecto a Tempus

- Identificador de aplicación propio (`io.github.jimenezgarciaca.nav4android`) y nombre Nav4Android, de modo que puede convivir con Tempus en el mismo teléfono.

- Retirada del comprobador de actualizaciones de GitHub de Tempus.

- Compilación en GitHub Actions con generación del APK en cada cambio.

## Compilación

Cada push a cualquier rama ejecuta `.github/workflows/build.yml`, que compila la variante `tempus` en modo depuración, ejecuta las pruebas unitarias y publica el APK universal como artefacto de la ejecución.

El APK de release se firma con los secretos `SIGNING_KEYSTORE_BASE64` (almacén en base64) y `SIGNING_STORE_PASSWORD` (contraseña del almacén y de la clave, alias `nav4android`). Sin ellos la firma falla y no se publica nada.

En local se puede compilar con Android Studio o con `./gradlew assembleTempusDebug`.

## Android Auto

Al instalarse fuera de Google Play, Android Auto solo muestra la aplicación si está activada la opción de desarrollador de fuentes desconocidas en los ajustes de Android Auto.
