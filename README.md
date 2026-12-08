# IPTV Android TV

Aplicación Android TV para gestionar y reproducir listas IPTV.

## Objetivo del proyecto
- Compatibilidad inicial con dispositivos ARMv7 (armeabi-v7a) y ARM64.
- Gestión de varias fuentes M3U/M3U8.
- Fusión de canales y eliminación de duplicados.
- Edición local del nombre visible y del identificador tvg-id para ajustar la correspondencia con EPG externas, incluida Doble M.
- Exportación de una lista M3U unificada.
- Evolución hacia reproducción integrada y compatibilidad con Android TV Live Channels mediante TV Input Framework, si el firmware del dispositivo lo permite.

## Estado
Versión inicial: estructura Android Gradle, pantalla de inicio, modelos de datos y parser M3U básico. Aún no es una APK terminada ni incluye reproducción, persistencia completa, EPG o integración TV Input.

## Compilación
Abrir el proyecto con Android Studio y sincronizar Gradle. Se requiere JDK 17 y Android SDK 35.

## Identificador
- Application ID: es.tarrasquero.iptvandroidtv
- Min SDK: 23
- Target SDK: 28
- ABIs: armeabi-v7a, arm64-v8a
