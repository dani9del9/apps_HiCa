# HiCa

App Android (clon de "Grabadora de vídeo de fondo" / Quick Video Recorder): graba vídeo con la
**pantalla apagada** y se **detiene con los botones de volumen**.

## Pantallas
- Pestaña **Grabar**: botón grande «HiCa» (círculo rojo); al grabar pasa a «Parar» con cronómetro.
- Pestaña **Resources**: lista de lo grabado (miniatura, fecha y tamaño); tócalo para reproducir
  o usa la papelera para borrarlo (con confirmación).
- Pestaña **Ajustes**: cámara, calidad, orientación, control por volumen, sonido, vibración,
  apagar la pantalla al empezar a grabar, y
  el **diseño** de la pantalla de grabar (temas Clásico, Neón, Aurora y Retro; solo cambian
  los colores de HiCa).

## Cómo se usa
1. Abre la app, elige cámara, calidad y orientación, y pulsa **GRABAR**.
2. Apaga la pantalla con el botón de encendido: sigue grabando.
3. Con los botones de volumen: **1 pulsación** pausa o reanuda; **2 pulsaciones seguidas** terminan y guardan el vídeo.
   El móvil vibra al empezar, al pausar/reanudar y al guardar.
4. Los vídeos se guardan en `Movies/HiCa` y salen en la galería.

También puedes parar desde la notificación («Detener»), desde el acceso directo del icono
(mantener pulsado → «Grabar / detener») o desde el mosaico **HiCa** de ajustes rápidos.

## Apagar la pantalla automáticamente
El interruptor «Apagar la pantalla al empezar a grabar» usa el permiso de **administrador de
dispositivo** (force-lock). Al activarlo, Android pide que concedas ese permiso; HiCa solo lo
usa para bloquear la pantalla con `lockNow()` justo después de empezar a grabar. Quitando a HiCa
como administrador en Ajustes de Android se revoca.

## Cómo funciona
- `RecorderService`: servicio en primer plano (tipo cámara + micrófono) con Camera2 + MediaRecorder,
  **sin vista previa**, así que no necesita la pantalla. Mantiene un wakelock parcial.
- Botones de volumen: mientras graba reproduce **silencio en bucle** (así Android aplica las
  teclas al volumen multimedia también con la pantalla apagada), pone el volumen a la mitad y
  vigila si cambia. Cada cambio cuenta como pulsación: 1 pausa/reanuda (`MediaRecorder.pause/resume`),
  2 seguidas terminan. El volumen vuelve a su sitio al momento y al terminar se restaura el que tenías.
- Pestañas deslizables: `HorizontalScrollView` con las tres páginas; al soltar hace snap a la más cercana.
- Calidad «Auto»: perfil de vídeo recomendado por el fabricante para esa cámara (hasta 1080p).
- Orientación «Auto»: lee el acelerómetro al empezar (vertical, horizontal o boca abajo).
- Estabilización de vídeo activada si la cámara la soporta.
- Sin dependencias externas (solo el SDK de Android). minSdk 26 (Android 8), targetSdk 34.

## Notas
- Android obliga a mostrar la notificación y el punto verde de cámara en uso; no se pueden ocultar.
- Mientras graba, los botones de volumen no cambian el volumen (los "captura" la app).
- En Xiaomi/Samsung/Huawei conviene pulsar «Quitar optimización de batería» para que el
  sistema no mate la grabación larga.
- Grabar a otras personas sin su consentimiento puede ser ilegal: úsala con cabeza.

## Compilar
Sube la carpeta a un repo de GitHub: el workflow `.github/workflows/build.yml` compila el APK
en cada push (pestaña **Actions** → artefacto `HiCa-apk`).
En local: abrir con Android Studio y Run.
