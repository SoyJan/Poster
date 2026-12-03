# Poster (SoundConnect Companion)

Companion app de Android (`com.soundconnect.poster`, Kotlin + Jetpack Compose) diseñada con estética **Studio Poster**, **Carbon Ember** y **Cupertino Glass** para audífonos Sony, Apple AirPods y bocinas Xiaomi.

## Dispositivos soportados
- **Sony WH-XB910N** — Studio Poster, telemetría Sony MDR V2 (`0x16`), batería, códec (LDAC/AAC/SBC), DSEE y control NC / Sonido Ambiente / Off.
- **Sony WH-CH720N** — Studio Poster, Sony MDR V2 (`0x17`), batería, códec, DSEE y control NC / Sonido Ambiente / Off.
- **Sony WH-CH520** y **Sony WI-C100** — Studio Poster, batería, códec y DSEE.
- **Xiaomi Sound Pocket** — Tema dinámico **Carbon Ember (Acústico Intenso)**, batería HFP/AVRCP y vista alternable Mono / Par TWS 2×.
- **Apple AirPods (3.ª generación)** — Tema dinámico **Cupertino Glass**, escáner BLE `0x004C` (`0x1320`, sin root ni Shizuku), batería individual **L / Estuche / R** (pasos de 10% + carga), detección de oído con **Auto-Pausa / Auto-Play**, estado de tapa y **Sonar L / R** estéreo.

## Características principales
- **Now Playing dinámico** (local + Multipoint Sony MDR) con carátula y paleta adaptativa.
- **Panel minimalista NC / Ambiente / Off** (Sony) y **cápsula de batería L / Estuche / R + Auto-Pausa + Sonar L/R** (AirPods 3).
- **Widgets nativos de pantalla de inicio** (`4×2`, `4×1`, `2×2`) con controles interactivos y fondos adaptados al tema activo.
- **Notificación persistente** adaptada a Modo Claro/Oscuro (`DecoratedCustomViewStyle`).
- **Monitor Hex MDR / BLE oculto**: mantén presionado el nombre del dispositivo para inspeccionar y copiar tramas `TX/RX` o `0x004C`.

## Compilación
```bash
gradle assembleDebug
```
El APK generado aparece en `app/build/outputs/apk/debug/app-debug.apk`.
