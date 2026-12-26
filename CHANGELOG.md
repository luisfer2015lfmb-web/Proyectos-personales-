# Historial de cambios — MirraCast

Todas las mejoras y novedades relevantes de cada versión de **MirraCast**.

## [v1.0.12] - 2026-12-26

### Otros cambios
- Delete public/assets/aistudio directory (acb501e)
- Delete public/assets/aistudio/SVID_20261225_023648_1_9813af6d.mp4 (2dfd035)
- docs: actualizar CHANGELOG para v1.0.10 [skip ci] (5a64ffb)

---
## [v1.0.10] - 2026-12-26

### Otros cambios
- Update build-apk.yml (43ee1ca)
- docs: actualizar CHANGELOG para v1.0.9 [skip ci] (5a67a1b)

---
## [v1.0.9] - 2026-12-26

### Otros cambios
- Update build-apk.yml (2dbc1f4)

---
## [v1.1.0] - 2026-12-25

### Novedades
- **Transmisión de audio interno en tiempo real (Android 10+):** ahora puedes enviar el sonido de apps y juegos compatibles en estéreo **48 kHz** con baja latencia.
- **Control rápido de audio en el Emisor:** nuevo interruptor **Audio interno** en la pantalla **Transmitir** y en **Ajustes**, con indicador en vivo del estado de audio.
- **Botón de silenciar/activar sonido en el Receptor:** control instantáneo en la barra flotante de pantalla completa.
- **Solicitud inteligente de permisos:** pide `RECORD_AUDIO` cuando el audio interno está activado y, si se deniega, continúa transmitiendo vídeo sin interrupciones.

### Mejoras
- **Menor latencia de vídeo:** codificación H.264 ajustada al perfil *Baseline* (sin B-frames), tiempos de espera más cortos en el codificador y repetición más ágil de fotogramas para pantallas estáticas.
- **Reproducción de audio no bloqueante:** el receptor usa `AudioTrack` en modo de baja latencia (`WRITE_NON_BLOCKING`) para evitar que el audio retrase la imagen.

---

## [v1.0.0] - 2026-12-25

### Lanzamiento inicial
- Transmisión y recepción inalámbrica de pantalla Android a Android en tiempo real mediante **H.264 por hardware** sobre TCP (`TCP_NODELAY`).
- Descubrimiento automático en red local mediante **NsdManager (mDNS)** y conexión manual por **IP:Puerto** con historial reciente.
- Seguridad opcional con **PIN de 4 dígitos** y puerto TCP configurable.
- Modo **Receptor** a pantalla completa con rotación 90°, ajuste/llenado, refresco de *keyframe*, copia rápida de IP y bloqueo de pantalla encendida.
- Perfiles de calidad (*Ahorro*, *Fluidez*, *Equilibrado*, *Alta calidad*), ajuste de FPS (24/30/60) y tasa de bits (1–12 Mbps).
- Estadísticas en vivo (FPS, Mbps, latencia RTT y resolución) y servicio en segundo plano compatible con Android 14+.
- Acceso directo a los ajustes nativos de Cast / Miracast del sistema.
- Interfaz oscura *Obsidian Broadcast*, icono adaptativo personalizado y compilación automática de APK con **GitHub Actions**.
