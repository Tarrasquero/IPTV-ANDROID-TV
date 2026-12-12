# IPTV Android TV

Aplicación IPTV para Android TV, orientada a dispositivos ARMv7 como el Kaonmedia KSTB6130.

## Funciones
- Gestión de varias listas M3U/M3U8 por URL.
- Descarga automática de logotipos: primero respeta `tvg-logo`, después consulta el catálogo español de TDTChannels (nacionales, autonómicos, locales y temáticos) y usa IPTV-org como respaldo.
- Catálogos almacenados localmente durante siete días; coincidencia por `tvg-id` o nombre inequívoco. Las listas privadas nunca se envían a los catálogos.
- Actualización automática de listas activas cada seis horas con conexión, además de actualización inmediata al añadir o modificar una fuente.
- Si una fuente falla o devuelve una lista vacía, se conserva la parrilla anterior; los canales antiguos distintos no se eliminan durante la actualización.
- Los registros ocultan URL, tokens y credenciales; se desactivan las copias de seguridad Android de los datos privados de la aplicación.
- Fusión de canales y eliminación de URLs duplicadas.
- Edición del nombre visible y del `tvg-id` por canal.
- EPG Doble M configurada por defecto (`guiatv.xml`) y fuentes XMLTV adicionales por URL o archivo local, incluyendo XMLTV comprimido en GZIP.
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


### Catálogo de logotipos

La resolución automática utiliza los metadatos públicos de [TDTChannels](https://github.com/LaQuay/TDTChannels) (licencia Apache-2.0) para canales de España y [IPTV-org](https://github.com/iptv-org) (Unlicense) como catálogo complementario. La aplicación descarga y conserva una copia local temporal; no remite las listas privadas ni sus identificadores a esos proyectos. Como fuente adicional de logotipos, el índice local incluye 1.022 picons disponibles de `davidmuma/picons_dobleM` y 423 correspondencias de nombres de canales de `EPG_dobleM`, cubriendo DAZN F1, DAZN MotoGP, DAZN LaLiga, M+ LaLiga, M+ Liga de Campeones, M+ Deportes, Eurosport y otras señales deportivas y de pago recogidas por esa guía. Los archivos de imagen se sirven desde el repositorio de origen; ese repositorio no declara una licencia explícita para los picons, cuyos derechos corresponden a sus titulares. El acceso a los ficheros alojados por TDTChannels está sujeto también a sus condiciones de servicio.
