# Poster (SoundConnect Companion)

Companion app de Android (`com.soundconnect.poster`, Kotlin + Jetpack Compose) diseñada con estética **Studio Poster** y **Carbon Ember** para audífonos Sony y bocinas Xiaomi.

## Dispositivos soportados
- **Sony WH-XB910N** — Studio Poster, telemetría Sony MDR V2 (`0x16`), batería, códec (LDAC/AAC/SBC), DSEE y control NC / Sonido Ambiente / Off.
- **Sony WH-CH720N** — Studio Poster, Sony MDR V2 (`0x17`), batería, códec, DSEE y control NC / Sonido Ambiente / Off.
- **Sony WH-CH520** y **Sony WI-C100** — Studio Poster, batería, códec y DSEE.
- **Xiaomi Sound Pocket** — Tema dinámico **Carbon Ember (Acústico Intenso)**, batería HFP/AVRCP y vista alternable Mono / Par TWS 2×.

## Características principales
- **Now Playing dinámico** (local + Multipoint Sony MDR) con carátula y paleta adaptativa.
- **Panel minimalista NC / Ambiente / Off** estilo cápsula translúcida Editorial debajo del arte de los audífonos.
- **Widgets nativos de pantalla de inicio** (`4×2`, `4×1`, `2×2`) con controles interactivos.
- **Notificación persistente** adaptada a Modo Claro/Oscuro (`DecoratedCustomViewStyle`).
- **Monitor Hex MDR oculto**: mantén presionado el nombre del dispositivo para inspeccionar y copiar tramas `TX/RX`.

## Compilación
```bash
gradle assembleDebug
```
El APK generado aparece en `app/build/outputs/apk/debug/app-debug.apk`.
