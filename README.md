# IPTV Android TV

Aplicación IPTV para Android TV, orientada a dispositivos ARMv7 como el Kaonmedia KSTB6130.

## Funciones
- Gestión de varias listas M3U/M3U8 por URL.
- Descarga automática de logotipos ausentes mediante el catálogo público de IPTV-org, con caché local de siete días y coincidencia segura por `tvg-id` o nombre único.
- Los logotipos `tvg-logo` de las listas tienen prioridad; los datos de las listas privadas nunca se envían al catálogo.
- Fusión de canales y eliminación de URLs duplicadas.
- Edición del nombre visible y del `tvg-id` por canal.
- Fuentes XMLTV por URL o archivo local, incluyendo XMLTV comprimido en GZIP.
- Asociación EPG por `tvg-id` normalizado y nombres de canal declarados en XMLTV.
- Publicación de canales y programación mediante Android TV Input Framework / Live Channels.
- Reproducción integrada en el servicio TV Input con AndroidX Media3 / ExoPlayer.
- Configuración de búfer, compatibilidad de decodificadores, códecs preferidos y User-Agent HTTP.
- Registro persistente de estados y errores de reproducción accesible desde Configuración.

## Requisitos
- Application ID: `es.tarrasquero.iptvandroidtv`
- Min SDK: 23
- Target SDK: 28
- Compile SDK: 35
- JDK: 17
- ABI: `armeabi-v7a`

## Estado
La compilación automática genera APK ARMv7 y universal. La compatibilidad real de reproducción y la integración EPG deben validarse en el Kaonmedia KSTB6130 con las fuentes IPTV/XMLTV concretas del usuario. La preferencia de códec orienta la selección de pistas; no instala códecs de software externos ni garantiza soporte de todos los formatos del dispositivo.
