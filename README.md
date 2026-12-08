# IPTV Android TV

Aplicación Android TV para gestionar y reproducir listas IPTV.

## Funciones implementadas
- Proyecto Android con Kotlin y Jetpack Compose.
- ABI configuradas para ARMv7 (armeabi-v7a) y ARM64.
- Añadir fuentes M3U/M3U8 mediante URL HTTP o HTTPS.
- Guardar las fuentes en el dispositivo.
- Activar y desactivar listas.
- Eliminar fuentes y evitar añadir dos veces la misma URL.
- Descargar las listas activas, analizar sus canales y fusionar resultados eliminando URLs duplicadas.

## Próximas funciones
- Edición del nombre visible y del tvg-id de cada canal.
- Persistencia de la lista unificada y exportación M3U.
- Reproductor integrado.
- Integración con Android TV Live Channels mediante TV Input Framework, si el firmware del dispositivo lo permite.
- Pruebas de compilación y compatibilidad en el Kaonmedia KSTB6130.

## Estado
La estructura inicial y el gestor de fuentes están en desarrollo. Todavía no se ha generado ni validado una APK instalable. La integración con EPG Doble M y TV Input aún no está implementada.

## Configuración
- Application ID: es.tarrasquero.iptvandroidtv
- Min SDK: 23
- Target SDK: 28
- Compile SDK: 35
- JDK: 17
- ABIs: armeabi-v7a, arm64-v8a
