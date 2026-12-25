# MirraCast

![Android](https://img.shields.io/badge/Android-7.0%2B-38E8FF?style=for-the-badge&logo=android&logoColor=0B0E14)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-2EE6A6?style=for-the-badge&logo=kotlin&logoColor=0B0E14)
![Codec](https://img.shields.io/badge/Video-H.264%20Hardware-1C2535?style=for-the-badge)
![Audio](https://img.shields.io/badge/Audio-PCM%2048%20kHz%20Est%C3%A9reo-1C2535?style=for-the-badge)
![Sin anuncios](https://img.shields.io/badge/Sin%20anuncios-100%25%20Directo-2EE6A6?style=for-the-badge)

**MirraCast** convierte cualquier móvil o tablet Android en un receptor inalámbrico para transmitir y recibir la pantalla **y el audio interno** de otro dispositivo Android en tiempo real, sin cables, sin servidores externos y **sin anuncios**.

---

## Funciones principales

- **Transmisión de vídeo H.264 por hardware:** baja latencia con perfil *Baseline*, sin B-frames y renderizado directo en `SurfaceView`.
- **Audio interno en tiempo real (Android 10+):** captura de sonido estéreo 48 kHz de apps y juegos compatibles mediante `AudioPlaybackCaptureConfiguration`, con interruptor rápido en **Transmitir** y **Ajustes**.
- **Descubrimiento automático en red local:** encuentra receptores cercanos por mDNS (`NsdManager`) en el mismo Wi-Fi o zona Wi-Fi.
- **Conexión manual por IP:** útil en routers con aislamiento de red o zonas Wi-Fi compartidas, con historial de destinos recientes.
- **Seguridad con PIN opcional:** exige un código de 4 dígitos para evitar conexiones no deseadas.
- **Modo Receptor a pantalla completa:** controles flotantes auto-ocultables para ajustar/llenar pantalla, girar 90°, **silenciar/activar sonido**, refrescar imagen (*keyframe*) y mantener la pantalla encendida.
- **Estadísticas en vivo:** FPS, tasa de bits (Mbps), latencia RTT (ms) y resolución activa.
- **Perfiles configurables:** *Ahorro* (480p · 24 FPS), *Fluidez* (540p · 30 FPS), *Equilibrado* (720p · 60 FPS) y *Alta calidad* (1080p · 60 FPS), más ajuste manual de tasa de bits (1–12 Mbps).
- **Servicio en segundo plano estable:** compatible con Android 14+ (`mediaProjection`) con botón de detención directa desde la notificación.

---

## Cómo usarla

1. Instala el APK de **MirraCast** en ambos dispositivos Android y conéctalos a la **misma red Wi-Fi** (o activa la zona Wi-Fi en uno de ellos).
2. En el dispositivo que mostrará la imagen, entra en **Recibir** y pulsa **Iniciar receptor**.
3. En el otro dispositivo, abre **Transmitir**, selecciona el receptor en la lista (o introduce su IP), acepta los permisos y elige **Toda la pantalla** si Android lo pregunta.

---

## Requisitos y compatibilidad

- **Android 7.0 (API 24) o superior** para transmisión de vídeo (compatible con todas las arquitecturas: ARM64, ARM32, x86 y x86_64).
- **Android 10 (API 29) o superior** en el emisor para transmitir audio interno (algunas apps con protección DRM bloquean la captura de sonido por políticas de Android).
- **Android 11 (API 30) o superior** para las optimizaciones adicionales de baja latencia por hardware.
- *Nota:* Los receptores oficiales de **Chromecast** y **Miracast** requieren licencias o privilegios del sistema; MirraCast funciona directamente entre dispositivos Android con la app instalada e incluye un acceso directo a los ajustes de pantalla inalámbrica del sistema.

---

## Descargas e historial de versiones

- Los archivos `.apk` listos para instalar se publican en la sección **Releases** de este repositorio.
- Consulta todos los cambios de cada versión en [`CHANGELOG.md`](CHANGELOG.md).

## Compilación automática (GitHub Actions)

Este repositorio incluye un flujo automático en `.github/workflows/build-apk.yml` que compila el APK en cada *push* y publica automáticamente los **Releases** con sus notas desde `CHANGELOG.md` al ejecutar **Actions → Build MirraCast APK → Run workflow** indicando un tag (por ejemplo `v1.1.0`) o al crear un tag que empiece por `v`.
