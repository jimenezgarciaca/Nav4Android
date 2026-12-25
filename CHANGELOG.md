# Changelog

## 0.6.1 — Revisiones de seguridad y eficiencia (R5)

* La copia local de las respuestas del servidor ya no guarda credenciales; la copia anterior se borra al arrancar.
* Solo se aceptan las autoridades de certificación del sistema, no las instaladas por el usuario.
* Descargar o comprobar un álbum o una lista grande lee la tabla de descargas una vez, no una por pista.
* Un solo sondeo de la posición de reproducción (antes, dos con el reproductor desplegado).
* CI: el APK solo se publica si es el mismo que salió de la firma.

## 0.6.0 — Navegación en Compose y sin vistas (R4)

* Una sola actividad con Navigation Compose; las pantallas dejan de ser fragmentos. Barra superior, barra de secciones y reproductor (barra pequeña, desplegado y cola) en Compose.
* Hojas de opciones como hojas inferiores de Compose y diálogos de Compose: temporizador, elegir lista, lista nueva, información de la pista, servidor inaccesible, batería, borrar descargas y editor de emisoras con búsqueda en el directorio.
* Inicio de sesión dentro de la app: el editor de servidores es una pantalla más (fuera la bienvenida y la página de permisos). El atajo «Iniciar sesión» abre la lista de servidores.
* Pantalla propia tras un cierre inesperado, con el informe para compartir (sin identificadores del dispositivo).
* Sin Java: la app y sus pruebas, en Kotlin. Fuera View Binding, los diseños y menús XML, 169 recursos sin uso y las bibliotecas que ya no se usaban (RecyclerView, ConstraintLayout, CoordinatorLayout, SwipeRefreshLayout, Shimmer, sdp, navegación de fragmentos, media3-ui).
* APK de 8,2 a 7,4 MB.
* Corrección: en la hoja de una lista, Siguiente, A la cola y Descargar vuelven a funcionar.

## 0.5.0 — Interfaz en Compose, primer bloque (R3, en curso)

* «Radio» queda solo para la radio de artistas parecidos; las de internet son «Emisoras», también la pestaña inferior.
* Inicio en Compose: botón de reproducir en cada casilla de acceso rápido y en cada carátula; el resto abre la página. Fuera «Descubre álbumes».
* Biblioteca en Compose: fuera «Listas de reproducción» (las listas están debajo, con «Ver todo») y «Aleatorio». Favoritos, Descargas y cada lista suenan con un toque.
* Catálogo de álbumes: botón de reproducir en cada carátula.
* Páginas de álbum y lista: cabecera nueva con carátula, una línea de datos (año, género, pistas, duración; en las listas, descargadas) y una fila de acciones: favorito y descargar a la izquierda, aleatorio y un botón grande de reproducir a la derecha. Las notas se pliegan a tres líneas. Una lista sin carátula muestra un mosaico de cuatro.
* Página de artista: el botón grande reproduce las populares, con Radio y aleatorio al lado. Se ven cinco populares en vez de tres y la biografía pasa al final.
* Búsqueda en Compose: resultados mientras se escribe, búsquedas recientes con ✕, filtros Todo, Artistas, Álbumes y Pistas, y arriba el mejor resultado con botón de reproducir. Fuera «Reproducir todas las N canciones».
* Descargas en Compose: pistas, duración y espacio arriba, con aleatorio y reproducir. Agrupar por Pistas, Álbumes, Artistas o Listas con filtros a la vista; fuera Género y Año (un valor guardado antiguo vuelve a Pistas). Buscar descargas que falten y carpeta de descarga, en el menú ⋮.
* Catálogos de Álbumes, Artistas, Géneros y Listas en Compose, con el mismo marco: filtro por texto, menú de orden y cuadrícula o lista. Reproducir en cada álbum y lista.
* Reproductor en Compose, al estilo de Spotify: carátula (se desliza para cambiar de pista), título, artista y favorito, barra de posición y controles; abajo, temporizador y cola. En ⋮: radio de la canción, añadir a una lista, descargar, valorar, velocidad e información (formato y calidad). Fuera detener, retroceder y avanzar 10 s, saltar silencios, el formato a la vista y los enlaces de compartir.
* Hojas de opciones (canción, álbum, artista, lista y descargas) en Compose: cabecera con carátula y favorito, tres accesos en cuadro (Siguiente, A la cola, A una lista) y debajo el resto. «Valorar» pasa a Información (y sigue con mantener pulsado el corazón). «Eliminar de la lista» solo desde una lista.
* Emisoras en Compose: «Añadir una emisora» arriba, un toque suena, ⋮ o mantener pulsado edita; tirar hacia abajo actualiza (antes, mantener pulsado el título).
* Ajustes en Compose, con las mismas opciones, en el mismo orden y guardadas en las mismas claves.
* Páginas de álbum, lista y artista enteras en Compose. Álbum: número de pista, separador por disco y marca de descargada. Lista: marca de descargada y «Mantener sincronizada» en ⋮. Artista: populares, secciones por tipo (álbum, EP, sencillo, recopilatorio…) con «Ver todo», «Aparece en», artistas parecidos y biografía plegable.
* Inicio de sesión y filtro de géneros (con botón «Ver canciones») en Compose. En el inicio de sesión, un solo botón «Añadir o editar servidor» (fuera «Iniciar sesión», que solo llevaba a la bienvenida).
* «A una lista»: se ven las listas (antes podían quedar ocultas), un toque añade y avisa del resultado; fuera el interruptor de lista pública.
* Menos funciones: fuera fijar listas en Inicio (y el orden «Fijadas»), velocidad de reproducción (siempre la normal), valorar con estrellas la carpeta de descarga propia (las descargas van solo dentro de la app; el menú ⋮ de Descargas desaparece) y las emisoras guardadas solo en el móvil (todas en el servidor) y la elección de almacenamiento de descargas (siempre interno; fuera la tarjeta SD).
* Listas del servidor: la app solo les añade canciones y crea listas nuevas. Fuera el editor de listas, renombrar, editar detalles, «Eliminar de la lista» y borrar listas.
* Páginas de lista (álbumes de un género, recientes, más escuchados y favoritos; artistas favoritos; canciones favoritas, populares de un artista, por géneros) y Favoritos en Compose, con el marco de los catálogos. Las de canciones llevan aleatorio y un botón de reproducir; la de un género, «Reproducir mezcla».

## 0.4.0 — Servicio y repositorios en Kotlin (R2)

* Repositorios, servicio de reproducción (MediaManager), servicio y gestor de descargas, aviso de progreso, proveedor de carátulas, módulo de Glide, cliente de Radio Browser y receptor de conectividad en Kotlin.
* Glide con KSP en lugar de kapt/annotationProcessor.
* Pruebas de las comprobaciones de seguridad del proveedor de carátulas (identificadores firmados, rutas dentro de la carpeta, esquemas permitidos).
* Correcciones: la mezcla aleatoria de un artista incluye el álbum que completa la cifra (antes podía salir vacía); cargar todas las canciones de un artista ya no deja un observador permanente por álbum; la búsqueda reutiliza un único hilo en vez de crear uno por búsqueda.
* Temporizador de apagado: 15, 30 o 60 minutos, o hasta acabar la canción. Las opciones se ven también con un temporizador en marcha (antes solo quedaba «Cancelar»).

## 0.3.0 — Datos y protocolo en Kotlin (R1)

* Base de datos, DAO y modelos en Kotlin. Room con KSP; el esquema exportado (versión 26) es idéntico al anterior y el CI falla si cambia.
* Cliente Subsonic (servicios de Retrofit, clientes, autenticación y utilidades) en Kotlin.
* Interfaces de retrollamada en Kotlin.
* Utilidades de datos, descargas, mapeo, red, ganancia de reproducción y temporizador de apagado en Kotlin. Quedan en Java las cuatro utilidades de interfaz y los ayudantes de RecyclerView, que se rehacen en R3 y R4.
* Kotlin 2.4.21 y KSP 2.3.13.
* La propiedad isUniversal de Playlist pasa a llamarse universal, con la misma columna.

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
