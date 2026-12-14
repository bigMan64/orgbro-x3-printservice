# ORGBRO X3 PrintService (Android · Kotlin · BLE)

Servicio de impresión nativo de Android (`android.printservice.PrintService`) para la impresora
térmica **ORGBRO X3** por **Bluetooth Low Energy**, basado en el protocolo del repositorio de
referencia [`bigMan64/ORGBRO_X3_BLE_printer_gateway`](https://github.com/bigMan64/ORGBRO_X3_BLE_printer_gateway)
(carpeta `backend/`, Python).

La impresora aparece como impresora seleccionable en el panel de impresión del sistema
(el que se abre al pulsar "Imprimir" desde cualquier app).

## Arquitectura

```
┌────────────────────────────── :app (Android) ──────────────────────────────┐
│  print/X3PrintService          PrintService del sistema                    │
│  print/X3DiscoverySession      Publica la impresora + capacidades          │
│  print/PrinterSpecs            Capacidades, tamaños 50/58/80 mm, rollType  │
│  print/PrintJobProcessor       PDF/imagen → escala → gris → raster → BLE   │
│  ble/X3BleTransport            GATT: conexión, MTU, escritura por tramos   │
│  ble/PrinterScanner            Escaneo BLE (servicio fff0)                 │
│  pairing/PairingActivity       CompanionDeviceManager + densidad           │
│  pairing/PrinterRegistry       Persistencia de asociación                  │
└────────────────────────────────────┬───────────────────────────────────────┘
                                     │ solo Kotlin puro, sin Android
┌────────────────────────────────────┴───────────────────────────────────────┐
│  :core  protocol/  EscPos (init, densidad 0x12, GS v 0, feed, cut)         │
│         Rasterizer  GrayscaleImage → MonoRaster (Floyd–Steinberg)          │
│         PrintPayloadBuilder  copias + orden + rollType → payload           │
│         Chunker  payload → tramas MTU (mtu − 3 bytes ATT)                  │
│         HeadProfile  DPI 203–300, ancho de cabeza 384/576 dots             │
└────────────────────────────────────────────────────────────────────────────┘
```

La capa `:core` no tiene ninguna dependencia de Android: la variante `minSdk 29`
(ramas legacy de permisos BLE Android 10–11) podrá reutilizarla sin cambios; solo
hará falta un flavor nuevo en `:app` con su propio manifiesto y capa de permisos.

## Compilación

Requisitos: JDK 17+ y Android SDK con `platforms;android-36` y `build-tools;36.0.0`
(Gradle 8.14.2 se descarga solo vía wrapper).

```bash
./gradlew assembleDebug
```

APK resultante (firmado con la clave debug, listo para instalar):

```
app/build/outputs/apk/debug/app-debug.apk
```

Tests de la capa de protocolo/rasterizado:

```bash
./gradlew :core:test
```

## Instalación

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

o copia el APK al dispositivo (Android 16 / API 36) e instálalo manualmente.
No hay código ni permisos legacy: la app solo pide `BLUETOOTH_SCAN`
(`neverForLocation`) y `BLUETOOTH_CONNECT` en runtime, e ignora dispositivos
con Android anterior a 16 (`minSdk 36`).

## Puesta en marcha con la impresora

1. Abre **ORGBRO X3 Print** (app lanzadera) y concede los permisos de Bluetooth.
2. Asocia la impresora por cualquiera de estas vías:
   - **Asociar impresora**: abre el diálogo de `CompanionDeviceManager`; muestra
     los dispositivos BLE cercanos cuyo nombre contenga `X3` u `ORGBRO`
     (sin exigir el servicio `fff0` en el anuncio).
   - **Usar un dispositivo ya emparejado**: si la impresora ya está emparejada
     en el sistema, se puede seleccionar directamente de esa lista (no requiere
     CDM).
   La asociación se guarda y la reconexión posterior es automática (por trabajo
   de impresión, con 3 intentos y backoff exponencial).
3. Ajusta la **densidad** (0–255, por defecto 128) en la misma pantalla.
4. En **Ajustes del sistema → Impresión** (o desde cualquier app → Imprimir),
   activa el servicio **ORGBRO X3 Print**: la impresora aparecerá como
   seleccionable.
5. Imprime una imagen o PDF. En el panel podrás elegir:
   - **Tamaño**: 50 mm, 58 mm (predeterminado) u 80 mm.
   - **Tipo de rollo**: `Rollo (papel térmico)` o `Etiqueta (sticker)`
     (ver nota sobre `rollType` más abajo).
   - **Copias**: las gestiona el panel del sistema y se aplican por página.

### Diagnóstico de descubrimiento

El botón **Diagnóstico: ver anuncios BLE** hace un escaneo sin filtros durante
15 s y muestra en pantalla nombre, MAC, RSSI y UUIDs anunciados de todo lo que
emite cerca. Útil cuando el diálogo de asociación no encuentra la impresora:

- Si la impresora **no aparece** con el teléfono sin conexión a ella: no está
  en modo advertising (o el teléfono la mantiene conectada, lo que silencia su
  emisor).
- Si aparece **con otros UUIDs** distintos de `0000fff0-…`: el servicio real
  difiere del esperado; indícalo para ajustar `BleUuids`.
- Si aparece con un **nombre distinto** a `X3`/`ORGBRO`, usa la asociación por
  dispositivos emparejados.

### Pasos de prueba sugeridos

- Imprime una imagen PNG pequeña → debería salir dithered (Floyd–Steinberg)
  a 384 dots (58 mm) o 576 dots (80 mm).
- Sube la densidad a 200 y repite: el resultado debe salir más oscuro
  (comando `0x12 n`).
- Imprime un PDF de varias páginas y comprueba el orden y las copias
  (campo *Copias* del panel).
- Con etiquetas, selecciona `Etiqueta (sticker)`: no se envía corte
  (`GS V 1`) al final del trabajo.

## Protocolo (referencia `backend/printer.py`)

| Paso | Bytes | Nota |
|---|---|---|
| Init | `1B 40` | `ESC @` |
| Densidad | `12 n` | `n` = 0–255, defecto 128 (`0x12 <density>` del backend) |
| Raster | `1D 76 30 00 xL xH yL yH + bits` | `GS v 0 \0`, bits MSB-first por fila |
| Feed | `1B 64 03` | tras cada copia, como en el backend |
| Corte (solo papel) | `1D 56 01` | corte parcial al final del trabajo |

- Escaneo BLE: filtro por servicio `0000fff0-…`; escritura en `0000fff2-…`
  (fallback: NUS `6e400002-…` si `fff2` no está expuesto, como en el backend Python).
- MTU: se negocia (hasta 517) y el payload se fragmenta en tramas de `MTU − 3`
  bytes, escritas secuencialmente con `WRITE_TYPE_NO_RESPONSE` y ack por trama.

### Notas sobre desviaciones de los requisitos

- **`rollType` en el panel**: el framework de impresión público
  (`PrinterCapabilitiesInfo`) no admite atributos personalizados arbitrarios
  (verificado contra `android.jar` de API 36). Se expone como **resolución
  seleccionable** (`Rollo (papel térmico)` / `Etiqueta (sticker)`), que el
  servicio interpreta y mapea a `RollType` del núcleo. Es visible y elegible
  desde el panel de impresión de cualquier app.
- **`android:usesPermissionFixed`**: ese atributo de manifiesto **no existe**
  en las platform de Android 16 (`platform-36` ni `platform-36.1`, verificado
  en `attrs_manifest.xml`). Se usa `usesPermissionFlags="neverForLocation"`
  en `BLUETOOTH_SCAN` (que sí existe) y `BLUETOOTH_CONNECT` normal.
- **Densidad**: el backend de referencia usa `0x12 <n>` (0–255); es lo que
  implementa el servicio, con 128 por defecto.

## Variante futura minSdk 29

Preparado para segunda fase sin tocar la lógica de negocio:

1. `productFlavors { create("modern") { minSdk = 36 } create("legacy") { minSdk = 29 } }`
   en `:app` (o un módulo aparte `:app-legacy`).
2. El flavor `legacy` declarará `ACCESS_FINE_LOCATION` + permisos BLE clásicos
   y su propia capa de escaneo/permisos; `:core`, `X3BleTransport`,
   `PrintJobProcessor` y `PrinterSpecs` no cambian.

## Estructura

```
core/   Protocolo ESC/POS, rasterizado, payload, chunking, tests JUnit
app/    PrintService, BLE GATT, CDM, rasterizado de plataforma, UI de emparejamiento
```
