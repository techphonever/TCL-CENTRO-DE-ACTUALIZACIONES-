# Centro de Actualizaciones TCL

App para Android TV (TCL Google TV) que:

1. Lee el modelo y la versión reales del televisor (`ro.software.version_id`).
2. Consulta el catálogo público de firmwares TCL y los canales de Telegram.
3. Detecta si hay una versión más nueva para **tu plataforma** (sirve para cualquier modelo TCL, no solo el C655A).
4. Resuelve un espejo descargable (Yandex Disk, MediaFire o Google Drive).
5. Descarga el ZIP con progreso, reanudación y **verificación MD5/SHA-256**.
6. Comprueba que el ZIP es válido y lo guarda en un USB (FAT32) para instalarlo desde recovery.

> La app **no puede flashear** el firmware por sí sola: el televisor es build `user`,
> sin root y sin `update_engine_client`. El último paso (USB + recovery) es manual,
> igual que con el método clásico. Lo que automatiza es encontrar, descargar y verificar.

## Por qué existe

El CDN oficial de TCL (`*.cedock.com`) resuelve a una única IP en Pekín
(`103.235.236.100`) que no es accesible desde fuera de China: la TV puede consultar
la API de actualizaciones (`huan.tv`) pero no descargar el paquete. Por eso la
comunidad publica los mismos ZIP en espejos alcanzables.

Esta app une las dos piezas: el catálogo oficial (versión + hashes) y los espejos
de la comunidad (descarga real).

## Datos que usa

| Fuente | URL | Uso |
|---|---|---|
| Catálogo oficial | `https://faserf.github.io/TCL-Discussion-Telegram/assets/firmwares.json` | versión estable, build, MD5, SHA-256 |
| Telegram (vista pública) | `https://t.me/s/saibaplustcl` | versiones nuevas y enlaces espejo |
| Yandex Disk API | `https://cloud-api.yandex.net/v1/disk/public/resources` | URL directa, tamaño, MD5, SHA-256 |
| API FOTA TCL | `https://{region}-filter-upgrade.huan.tv/...` | consulta oficial (referencia) |

## Compilar

### Local (Windows)

Necesitas JDK 17 y el Android SDK (platform 34, build-tools 34.0.0).

```powershell
$env:JAVA_HOME="C:\ruta\al\jdk"
$env:ANDROID_HOME="C:\ruta\al\sdk"
gradle assembleDebug
```

El APK queda en `app\build\outputs\apk\debug\app-debug.apk`.
El build `debug` ya va firmado con la clave de depuración, así que se puede instalar
directamente por ADB.

### GitHub Actions

Sube el proyecto a un repositorio y ejecuta el workflow **Build APK**
(`.github/workflows/build-apk.yml`). El APK queda como artefacto descargable.

## Instalar

Con la depuración por ADB activada en la TV:

```powershell
adb connect <IP_DE_LA_TV>:5555
adb install -r app-debug.apk
```

La app aparece en la fila de apps del sistema (categoría `LEANBACK_LAUNCHER`).

## Usar

1. Abre **Centro de Actualizaciones TCL**. Al arrancar compara tu versión con la más
   reciente publicada.
2. Si hay una nueva, pulsa **Descargar directo al USB** y elige la raíz de un USB
   formateado en FAT32. El archivo se escribe directamente en el USB: no ocupa
   espacio en el televisor (importante si la TV solo tiene ~2 GB libres).
3. Al terminar se verifican MD5/SHA-256. Con checksum publicado no hace falta releer
   el archivo; sin checksum se valida el ZIP.
4. Durante la descarga puedes **Pausar** y **Reanudar** con el botón de la pantalla o
   desde la notificación. Al reanudar continúa donde se quedó.
5. Si prefieres descargar al TV, usa **Descargar al TV** y luego **Guardar en USB**.
6. Pulsa **Cómo instalar en la TV** para ver el procedimiento de recovery.

### Canal de YouTube

La tarjeta superior abre el canal **techphone ever**
(<https://www.youtube.com/@techphoneever>) para que quien use la app pueda suscribirse
y apoyar el proyecto. El icono y el banner de la app usan la imagen del canal.

### Actualizar la TV (importante)

La TV **no se actualiza sola** con este ZIP. El menú *Ajustes > Sistema >
Actualización del sistema* seguirá diciendo "tu sistema está actualizado" porque
TCL no publica estas versiones (V664) para todos los números de serie; solo llegan
por OTA las que TCL despliega por regiones.

Procedimiento con el USB ya preparado:

1. USB en FAT32 con el ZIP en la raíz (la app lo deja así).
2. Apaga la TV y desenchúfala de la corriente.
3. Inserta el USB.
4. Mantén pulsado el botón físico de encendido de la TV (no el del mando) y
   enchufa la corriente sin soltarlo.
5. Suelta el botón cuando aparezca la barra de actualización.
6. Espera 10-15 minutos sin cortar la corriente; la TV se reinicia sola.

Si así no arranca, prueba a encender con el USB puesto y mantener el botón del
televisor unos segundos.

### USB y FAT32

La app detecta los USB montados y su sistema de archivos (leyendo `/proc/mounts`) y
avisa si no es FAT32. **No puede formatear el USB**: Android reserva esa operación al
sistema (`MOUNT_FORMAT_FILESYSTEMS`). Para formatear:

- En la TV: Ajustes > Sistema > Almacenamiento > selecciona el USB > Formatear.
- En un PC: FAT32 (Rufus también permite FAT32 en USB de más de 32 GB).

El botón **USB: estado, FAT32 y ajustes** muestra el estado y abre los ajustes de
almacenamiento.

Si el selector del sistema no muestra el USB, la app puede escribir directamente en
la raíz del USB (más fiable). Para ello necesita acceso a todos los archivos, que se
activa en Ajustes o por ADB:

```powershell
adb shell appops set net.sideload.tclupdate MANAGE_EXTERNAL_STORAGE allow
```

Con ese permiso, **Descargar directo al USB** escribe en `/storage/XXXX-XXXX/` sin
usar el selector ni el almacenamiento interno.

## Verificación

- MD5 y SHA-256 se calculan durante la descarga y se comparan con los publicados
  (Yandex los expone en su API; el catálogo oficial también).
- Además se abre el ZIP y se comprueba que tiene entradas válidas.
- Si algún checksum no coincide, el archivo se marca como inválido y no se ofrece
  para USB.

## Limitaciones reales

- **No instala solo.** Ninguna APK sideloaded puede escribir las particiones A/B en
  un build `user`. El instalador es el recovery de TCL vía USB.
- El CDN oficial de TCL no es alcanzable desde fuera de China; por eso se usan
  espejos de la comunidad y por eso la app prioriza Yandex (es el único que publica
  hashes).
- Los espejos pueden desaparecer o cambiar; la app lee los posts públicos de
  Telegram en cada búsqueda.
- Un firmware incorrecto puede dejar la TV inservible y anular la garantía.
  Comprueba siempre plataforma (`R75PT01` / `0008T01`) y versión antes de instalar.

## Estructura

```
app/src/main/java/net/sideload/tclupdate/
  MainActivity.java      UI para D-pad
  DownloadService.java   descarga en primer plano + hashes + ZIP
  Catalog.java           firmwares.json oficial
  TelegramSource.java    parser de t.me/s/...
  MirrorResolver.java    Yandex / MediaFire / Drive -> URL directa
  DeviceInfo.java        props del televisor
  VersionUtil.java       V8-<plataforma>-LF1V<n>
  Net.java               HTTP, redirecciones, copia con progreso
  Firmware.java          modelo de datos
```
