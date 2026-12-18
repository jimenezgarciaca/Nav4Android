# Changelog

## 0.2.0 — Limpieza (R0)

* Fuera el código de Android Auto que quedó sin uso: mezclas antiguas (Mix rápido, Mi mix, Mix de descubrimiento), sus constantes, iconos y textos.
* Solo español e inglés, también en los textos de las bibliotecas.
* Sin sabores de compilación: el código del sabor `tempus` pasa a `main`.
* Paquetes y `namespace` pasan a `io.github.jimenezgarciaca.nav4android`. El `applicationId` no cambia.
* Fuera ficheros heredados de Tempus que no son código (metadatos de tienda, capturas, guías, configuración del IDE).
* CI: publicación en la release `ultima`, sin artefactos, comprobación del APK (permisos, componentes exportados, depuración y lanzador), Dependabot y verificación de dependencias de Gradle.

## 0.1.0 — Android Auto con menos toques

* Android Auto: tres pestañas, Inicio, Biblioteca y Descargas.
* Inicio con las secciones del inicio del móvil (Seguir escuchando, Tus mezclas, Añadido recientemente); todo suena con un toque. Fuera Mix rápido, Mi mix, Mix de descubrimiento, Aleatorio, Última canción reproducida, Ver por álbumes, Álbumes más reproducidos y los accesos ★ repetidos.
* Biblioteca en cuadrícula (Canciones favoritas, Listas, Artistas, Álbumes, Géneros, Emisoras), con iconos sobre un color por categoría. Artistas y Álbumes con los favoritos arriba y agrupados por letra.
* Álbumes, listas, favoritas y descargas llevan arriba "Reproducir" y "Aleatorio"; un artista, su radio y "Aleatorio". Cada género suena al azar con un toque.
* Botones del reproductor por prioridad: favorito, radio de esta canción, aleatorio, repetir. En radios y emisoras, sin aleatorio ni repetir.
* La cola lleva nombre: el del origen (álbum, lista, radio…) o "Cola", en lugar del texto que pone Android Auto por defecto.

## 0.1.0 — Radio de similares

* Radio de música parecida hecha en la app a partir de los artistas similares del servidor: más peso a los más parecidos, como mucho 3 canciones por artista y tanda, el artista de partida 1 de cada 4 y sin repetir canciones en toda la radio. También la usan la reproducción continua y la radio de Android Auto.
* Los mixes de artista del inicio no incluyen recopilatorios ni "Varios artistas".

## Origen

Fork de Tempus 4.31.0 (commit `f828564`). El historial de cambios de Tempus está en su repositorio.
