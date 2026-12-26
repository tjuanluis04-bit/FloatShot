# FloatShot

Burbuja flotante para Android que captura la pantalla **completa**, en **cuadrado** o en **círculo**,
y permite editar cada captura: **dibujo**, **resaltador**, **flechas y figuras**, **texto** y
**ocultar datos privados**.

- Android 8.0 (API 26) o superior
- Kotlin, Jetpack Compose (pantalla principal) y vistas nativas (controles flotantes)
- Tema claro y oscuro, en español e inglés

## Compilar el APK en GitHub Actions

1. Crea un repositorio vacío en GitHub.
2. Descomprime el proyecto y súbelo:

   ```bash
   cd FloatShot
   git init -b main
   git add .
   git commit -m "FloatShot"
   git remote add origin https://github.com/TU_USUARIO/FloatShot.git
   git push -u origin main
   ```

3. Abre la pestaña **Actions** del repositorio y entra en la ejecución de **Build APK**.
4. Cuando termine, descarga el artefacto **FloatShot-apk**. Trae dos APK:
   - `FloatShot-xxxxxxx-release.apk`: el recomendado (optimizado y más ligero).
   - `FloatShot-xxxxxxx-debug.apk`: para depurar; se instala aparte, sin pisar al otro.

El flujo también se ejecuta a mano (botón **Run workflow**). Si subes una etiqueta `v1.0.0`, además publica los APK en una *Release*.

> Si subes los archivos desde la web de GitHub en lugar de usar `git`, comprueba que la carpeta oculta
> `.github/workflows/` haya subido. Sin ella no aparece nada en Actions.

### Firma estable (recomendado si vas a actualizar la app)

Sin configurar nada, el APK se firma con una clave de depuración **distinta en cada compilación**.
Se instala sin problema, pero para instalar una versión nueva tendrás que desinstalar antes la anterior.

Para evitarlo, crea tu propia clave una sola vez y guárdala en un lugar seguro:

```bash
keytool -genkeypair -v -keystore release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias floatshot
base64 -w0 release.jks          # en macOS: base64 -i release.jks
```

En **Settings → Secrets and variables → Actions** del repositorio crea estos secretos:

| Secreto             | Valor                                  |
|---------------------|----------------------------------------|
| `KEYSTORE_BASE64`   | El texto que imprimió `base64`         |
| `KEYSTORE_PASSWORD` | La contraseña del almacén              |
| `KEY_ALIAS`         | `floatshot`                            |
| `KEY_PASSWORD`      | La misma contraseña del almacén        |

No subas `release.jks` al repositorio (ya está excluido en `.gitignore`).

## Instalar

Copia el APK al teléfono, ábrelo y permite *instalar apps desconocidas* cuando Android lo pida.

## Uso

1. Abre FloatShot y pulsa el botón principal. Te irá pidiendo lo que falte, un paso cada vez.
2. Acepta el aviso de Android para capturar la pantalla. Aparecerá la burbuja.
3. **Toca** la burbuja y elige:
   - **Completa**: guarda la pantalla entera al momento.
   - **Cuadrado** o **Círculo**: la pantalla se congela y ajustas el recorte (mover, redimensionar,
     pellizcar o dibujar uno nuevo).
4. **Arrastra** la burbuja para moverla. Suéltala sobre la **X** para cerrarla.

Después de cada captura aparece una vista previa para editarla, compartirla o borrarla. Las imágenes se guardan en
`Pictures/FloatShot`. Los recortes circulares siempre se guardan en PNG para conservar la transparencia.

Desde la app puedes cambiar el tamaño y la opacidad de la burbuja, el formato (PNG o JPG), el sonido,
la vibración y la vista previa.

## Editar una captura

En la vista previa, pulsa **Editar**. La barra inferior tiene estas herramientas:

| Herramienta    | Cómo se usa                                                                      |
|----------------|----------------------------------------------------------------------------------|
| Lápiz          | Traza con el dedo.                                                               |
| Resaltador     | Trazo ancho y translúcido; recuerda su propio color.                             |
| Flecha         | Arrastra desde el inicio hasta lo que quieras señalar.                           |
| Rectángulo     | Arrastra de una esquina a la contraria.                                          |
| Círculo        | Igual, para óvalos; si el arrastre es casi redondo se ajusta a un círculo.       |
| Texto          | Toca para añadir. Arrastra, pellizca o toca de nuevo para corregirlo o borrarlo. |
| Ocultar        | Arrastra sobre la zona y elige **Pixelar**, **Difuminar** o **Tapar**.           |

- **Para contraseñas y números de tarjeta usa «Tapar».** Pixelar y difuminar impiden leer a simple vista,
  pero en texto pequeño o muy previsible existen técnicas para intentar reconstruirlo.
- **Deshacer y rehacer:** flechas de la barra superior.
- **Guardar:** crea una copia (el nombre termina en `_edit`). La captura original no cambia.
- **Compartir:** guarda la copia y abre el menú de compartir.

La original **sigue en la galería con todos sus datos**: si ocultaste algo privado, comparte la copia editada
(o bórrala después desde tu galería).

En los recortes circulares las anotaciones no se salen del círculo y el fondo sigue siendo transparente.
Si desactivas la vista previa en los ajustes, no aparece el botón **Editar**.

## Permisos

| Permiso                              | Para qué                                              |
|--------------------------------------|-------------------------------------------------------|
| Mostrar sobre otras apps             | Dibujar la burbuja y el selector                      |
| Captura de pantalla (aviso del sistema) | Tomar la imagen                                    |
| Notificaciones (Android 13+)         | Aviso de servicio activo, con «Capturar pantalla» y «Detener» |
| Almacenamiento (Android 8 y 9)       | Guardar en la galería                                 |

La app no declara permiso de Internet.

## Limitaciones de Android

- En Android 14 o superior el sistema vuelve a pedir permiso de captura cada vez que se activa la burbuja.
- Si Android corta la captura (puede pasar al bloquear el teléfono), la burbuja muestra un punto ámbar:
  tócala para autorizar de nuevo.
- Las pantallas protegidas (bancos, contenido con DRM, etc.) salen en negro.
- En Android 15 o superior, mientras la captura está activa el sistema puede ocultar contenido sensible
  (contraseñas, algunas notificaciones).

## Abrir en Android Studio

Abre la carpeta del proyecto y deja que Gradle sincronice (JDK 17, Android SDK 35).

```
app/src/main/java/com/floatshot/app/
├── capture/   captura (MediaProjection) y recorte
├── data/      ajustes y guardado de imágenes
├── editor/    editor de capturas
├── overlay/   burbuja, menú, selector y vista previa
├── service/   servicio en primer plano
└── ui/        pantalla principal en Compose
```
