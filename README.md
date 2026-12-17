# Gestor de lectura

Burbuja flotante que se queda **encima del WMS**. Escaneas etiquetas, la burbuja
va sumando los pesos, y al final metes un solo total en el campo del WMS sin
salir de su pantalla.

El peso sale del código de barras: identificador **GS1 AI `310n`** (peso neto en
kilos con `n` decimales). Ejemplo real:

```
921016103310301150010262960731r17260817
          3103 011500   ->  011500 / 10^3  =  11,5 kg
```

Si una etiqueta no trae ese identificador, hay un recorte de posición fija de
respaldo, calibrable desde Ajustes sin recompilar.

---

## 1. Compilar el APK

No hace falta instalar nada en el PC. Compila GitHub.

```bash
git init
git add .
git commit -m "Peso Total"
git branch -M main
git remote add origin https://github.com/TU_USUARIO/TU_REPO.git
git push -u origin main
```

En GitHub, pestaña **Actions** → el job **APK** → al terminar, descarga el
artefacto `peso-total-apk`. Dentro va `app-debug.apk`.

Los tests corren antes de ensamblar: si el parser se rompe, no sale APK.

### Llave de firma: para actualizar sin desinstalar

Android solo instala encima si el APK nuevo está firmado con la **misma llave**.
La llave va en dos secretos del repositorio (Settings → Secrets and variables →
Actions), nunca en el código, porque el repositorio es público:

| Secreto | Contenido |
|---|---|
| `KEYSTORE_B64` | el archivo `firma/peso-total.p12` en base64 (`firma/peso-total.p12.b64.txt`) |
| `KEYSTORE_PASSWORD` | la clave de `firma/clave.txt` |

La carpeta `firma/` no se sube. **Respáldala**: si se pierde la llave, cada
terminal tendrá que desinstalar una vez más. Sin los secretos el APK sale
igual, pero no se puede instalar encima del anterior.

## 2. Instalar y dar permisos

1. Copia el APK al terminal e instálalo (hay que permitir orígenes desconocidos).
2. Abre **Gestor de lectura**. La pantalla de arriba muestra el estado de cada permiso.
3. **Permiso: mostrar sobre otras apps** → concédelo. Sin esto no hay burbuja.
4. **Activar accesibilidad** → búscala en la lista y actívala. Sirve para que el
   total se escriba solo en el campo, y —solo si lo activas aparte— para leer el
   peso que pide el WMS.
   Si el MDM de la empresa lo bloquea, **no pasa nada**: la app cae al
   portapapeles automáticamente y el botón pasa a decir *Copiar*.
5. **Mostrar burbuja**.

## El menú de la app

Dos niveles, pensados para que el operario no tenga que pensar.

**A la vista, para el operario** — tres interruptores que aplican al instante,
sin guardar ni reiniciar nada:

| Interruptor | Qué hace |
|---|---|
| **Burbuja** | Enciende o apaga la burbuja flotante |
| **Pegar dos veces** | El total se inserta en dos momentos (*Insertar 1/2*, *2/2*) |
| **Botón de cámara** | Muestra u oculta el botón *Cámara* en la burbuja |

Si falta un permiso aparece arriba una tarjeta roja con el botón para
concederlo; si no falta nada, no aparece.

**Configuración avanzada** — plegada y con contraseña. Contiene el lector, el
perfil de DataWedge, el objetivo, las preferencias y las pruebas. Se vuelve a
bloquear sola al salir de la app, para que el próximo que la abra sea operario.

> La contraseña dentro del APK **no es seguridad**: se puede sacar descompilando
> la app. Evita que alguien toque la configuración por accidente. Para impedirlo
> de verdad está el MDM. Se guarda sólo su hash, no el texto.

## 3. Configurar el lector (DataWedge)

Esta es la parte que hay que hacer bien. Sin ella la app no recibe nada y
parece rota.

### Primero: la traducción de la UI

Los menús de DataWedge en español no coinciden con la documentación de Zebra,
que está en inglés. Esta es la correspondencia de lo que vas a ver:

| Español (tu terminal) | Inglés (documentación Zebra) |
|---|---|
| Salida de pulsación de teclas | Keystroke output |
| Salida de intents | Intent output |
| Acción del intent | Intent action |
| Categoría del intent | Intent category |
| Entrega del intent | Intent delivery |
| **Emitir intent** | **Broadcast intent** ← esta es la que necesitas |
| enviar mediante startActivity | Send via startActivity |
| enviar mediante startService | Send via startService |
| enviar mediante startForegroundService | Send via startForegroundService |

**`Emitir intent` es Broadcast intent.** Las otras tres arrancan un componente
en lugar de emitir un aviso general, y no sirven aquí: la app escucha un
*broadcast*.

### Segundo: qué perfil hay que editar

Un perfil de DataWedge se activa cuando la app que tiene asociada pasa a
primer plano. Si editas el perfil equivocado, la configuración no se aplica
nunca mientras el operario usa el WMS.

1. Abre **DataWedge** y mira la lista de perfiles.
2. Entra en cada uno y revisa **Aplicaciones asociadas**. El que tenga la app
   del WMS es el que hay que editar.
3. Si ninguno la tiene, el que se está usando es **Profile0 (default)**, el
   comodín que cubre a toda app sin perfil propio. Ese es el que editas.

> Editar Profile0 afecta a todas las apps del terminal. Es aceptable aquí
> porque solo vamos a **añadir** una salida, sin quitar la que ya existe.

### Configuración: un solo perfil

**Borra o desactiva el perfil `SUMA`.** No sirve, y ahora explico por qué.

DataWedge elige el perfil según la app que está en primer plano. Un perfil sin
aplicación asociada **nunca se activa solo** — por eso, dejando activo solo
`SUMA`, el escáner no responde dentro del WMS. Y `SWITCH_TO_PROFILE`, la API
que cambia de perfil, está pensada para que la llame la app que está al frente;
la nuestra vive detrás del WMS, así que DataWedge revierte al perfil del WMS.

Con los dos perfiles activos el que manda es el del WMS, que tiene la salida de
teclado encendida: de ahí que el código llegue a los dos sitios.

La app no cambia de perfil. **Le apaga y le enciende la salida de teclado al
perfil del WMS**, que es la opción que decide si el código se escribe en el
campo. Eso sí funciona desde segundo plano, porque no toca cuál perfil está
activo, solo reescribe una opción del que ya lo está.

Configura un único perfil, el asociado a la app del WMS:

1. **Perfil habilitado** → activado.
2. **Entrada de código de barras** → activada.
3. **Salida de pulsación de teclas** → **activada**. La app la apagará y
   encenderá según el modo; este es su estado de reposo.
4. **Salida de intents** → **activada, y se queda activada siempre**:
   - **Acción del intent**: `cl.icestar.pesototal.SCAN`
   - **Categoría del intent**: vacía
   - **Entrega del intent**: **Emitir intent**

En la app:

1. Campo *Nombre del perfil asociado al WMS*: viene con **`Profile0 (default)`**,
   el perfil por defecto de Zebra. Ojo: en la pantalla de DataWedge se ve como
   `Profile0`, pero para la API se llama `Profile0 (default)`; si escribes
   `Profile0` la app lo traduce sola. Si tu WMS usa otro perfil, escribe su
   nombre exacto.
2. La casilla **En modo SUMA, cortar la salida de teclado del lector** viene
   **marcada** por defecto.
3. **Guardar y reiniciar burbuja**.

Ahora el operario puede dejar el cursor dentro del textbox del WMS: en modo
**SUMA** el código no se escribe ahí y solo alimenta la suma; en **WMS** vuelve
a escribirse como siempre.

### Si el terminal no acepta el corte

La app le pide a DataWedge que **conteste** si aceptó el corte. Si lo rechaza
—casi siempre por un nombre de perfil que no existe— la burbuja lo avisa en el
momento, y queda anotado en Ajustes como *Último corte de teclado*. Si aun así
el terminal no acepta `SET_CONFIG`, desmarca la casilla y trabaja con
las dos salidas encendidas — se suma bien, pero hay que limpiar el campo del
WMS a mano.

Dos protecciones para que el corte no deje a nadie tirado:

- Al arrancar, la app **siempre** vuelve al modo WMS y enciende el teclado.
- Al ocultar la burbuja o al morir el servicio, restaura el teclado.

Así, si el proceso muere en modo SUMA, el WMS no queda sin poder escanear.

### Tercero: el formato de los datos

Si tu DataWedge ofrece una opción de formato dentro de *Salida de intents*
(a veces **Formato de datos del intent**), elige la variante de **cadena de
texto**, no la de **matriz de bytes**.

Si solo tienes la de bytes, no importa: la app también lee
`com.symbol.datawedge.decode_data`, que es el formato en bytes.

### Verificar que funciona

En la pantalla de la app, sección **PRUEBA**: dispara la pistola.

| Lo que ves | Qué significa |
|---|---|
| Aparece el código y sale un peso | Todo correcto |
| No pasa absolutamente nada | El intent no llega. Revisa la acción y que la entrega sea *Emitir intent* |
| Aviso *"Intent recibido pero sin código. Extras: ..."* | El intent llega pero el código viene en otro extra. **Copia el nombre que sale en el aviso** y pégalo en el campo *Nombre del extra* |

La línea **Extras del último intent** en el estado de la app guarda esas claves
para consultarlas después con calma.

> La burbuja tiene que estar visible para recibir escaneos. Es el servicio de la
> burbuja el que escucha; si la ocultas, nadie recibe el intent.

### Copiar la configuración a otros terminales

DataWedge → menú ⋮ → **Importar/Exportar** → exportar el perfil. Genera un
archivo que puedes copiar al resto de los equipos e importar desde el mismo
menú. Ahorra repetir todo esto equipo por equipo.

## 4. Uso diario

1. El operario trabaja en el WMS. La burbuja está en el borde, atenuada.
2. Al llegar a pesar, toca el chip **WMS** para pasarlo a **SUMA**.
3. Escanea las etiquetas. La burbuja va marcando `34,7 kg · 3` y **vibra** en
   cada lectura: una vibración corta confirma, dos seguidas avisan de etiqueta
   repetida. Además **lo dice en voz alta**: *"Duplicado"* si la etiqueta ya se
   había leído (igual se suma: si fue un doble disparo, **Deshacer** la quita),
   *"Sin peso"* si el código no trae peso.
4. Toca la burbuja para ver el detalle, deshacer o borrar una línea.
   Si una etiqueta está rota y el lector no la lee, toca **Manual** y teclea el
   peso: se suma igual y queda marcado en azul en la lista, para que se sepa que
   ese valor lo puso una persona.
5. Enfoca el campo del WMS y **toca el chip SUMA para apagarlo**: eso inserta
   el total. También sirve el botón **Insertar** del panel.
   Sin accesibilidad el botón dice **Copiar**: mantén pulsado el campo y pega.
6. La suma se reinicia sola. **Deshacer** la recupera si te adelantaste.

La burbuja se arrastra a donde estorbe menos y se imanta al borde.

La lista del panel muestra **la última etiqueta arriba**. Cada línea lleva su
número de escaneo, así que invertida no pierde la secuencia: la de arriba es la
de número más alto.

### Leer con la cámara del celular

Para probar sin terminal RF. En el panel, botón **Cámara**: se abre el escáner de
Google, apuntas a la etiqueta, y el peso entra a la suma como si lo hubiera
leído la pistola — mismas reglas de duplicado, objetivo y alertas.

- **Siempre suma**, esté el chip en WMS o en SUMA: la cámara no tiene un campo
  del WMS al que mandar el código, así que el modo WMS no aplica.
- **No pide permiso de cámara** a la app: la cámara la maneja Google Play
  Services con su propia pantalla. Al cerrar, vuelve el WMS.
- Necesita **Google Play Services** (todos los celulares con Play Store lo
  tienen; algunas terminales Zebra sin GMS no) e **internet la primera vez**,
  para bajar el módulo del escáner.
- La burbuja tiene que estar activa: si no, el código se lee pero avisa que no
  se sumó.

### Sumas por cadena (artículo · lote · vencimiento)

De cada etiqueta propia se sacan, con las mismas reglas que la PLANTILLA de Excel:

| Campo | Regla | `921000979310301173010264430961R17261127` |
|---|---|---|
| Artículo | posiciones 3–9, sin ceros a la izquierda | `1000979` |
| Peso | AI 310n fijo en la posición 10 | `11,73` |
| Lote | 9 caracteres antes de la primera R/C/H/X + la letra | `264430961R` |
| Vencimiento | 6 dígitos después de R17/C17/H17/X17 (AAMMDD) | `261127` |

Dos cadenas distintas **nunca se suman juntas**. Al abrir la burbuja se ve una fila por cadena con su subtotal; la marcada con ● es la que se muestra en la pastilla, se compara con el objetivo y se inserta. Un toque en otra fila la elige. La última leída queda elegida sola. El peso a mano entra en la cadena elegida. Al insertar, solo se cierra esa cadena: las demás del pallet siguen ahí.

**Con el artículo en pantalla:** si la lectura de pantalla encuentra `Artículo: XXXX - descripción`, la suma pasa a ser la de ese artículo, con todos sus lotes. Una etiqueta de otro artículo queda en su propia fila, no suma y avisa en amarillo con vibración doble.

### Perfiles de etiquetas de clientes

La burbuja trabaja con **un solo perfil a la vez**, que el operario cambia en la burbuja abierta con el botón *⚙ Perfil*: muestra la lista y se toca el que se quiere. En modo SUMA, el botón de modo dice el **texto del botón** del perfil en uso (ej. `MIN51`) en vez de SUMA; se configura en el perfil. Viene con tres:

- **SUMA**: lo de siempre, suma el peso de la etiqueta propia 92 por artículo · lote · vencimiento. No se edita.
- **Red Cárnica / Minerva 51**: transforma la etiqueta del cliente y la envía al WMS.
- **Cárnicos**: etiqueta GS1 `(92)` artículo `(310n)` peso `(10)` lote `(17)` vence, en cualquier orden; envía `#02{articulo:014}10{lote:20}17{vence}` y espera la pantalla "Introduzca cantidad". Trae la variante *Lote con AC*, apagada.

Un perfil puede tener **varios tipos de etiqueta**: cada escaneo se compara con los tipos en orden y manda el primero que calce por largo e inicio. Un tipo se lee **por posiciones** (desde / largo) o como **GS1**: los datos se buscan por su identificador y el peso usa los decimales del `(310n)` (`3103` = 3 decimales, `019500` = 19,500 kg). Si el lector no manda el separador GS1, el `(92)` y el `(10)` se cortan por el largo configurado en el tipo (7 y 10 por defecto).

**Variantes**: juegos de prefijos y sufijos para artículo, lote, vencimiento y peso, que se aplican antes de rellenar la plantilla. No son otro perfil: si el perfil tiene variantes, la burbuja muestra el botón *⇄ Variante*, y cada toque pasa a la siguiente (y de vuelta a *sin prefijos*). La variante en uso queda resaltada y guardada.

En modo **SUMA**, una etiqueta que no calza con el perfil elegido (largo o inicio distintos) se rechaza con aviso; en modo WMS la pistola escribe directo, como siempre.

Con un perfil que **envía**, la burbuja deja de ser una suma: sin objetivo, sin insertar ni teclado. La pastilla dice cuántas cajas se enviaron, y al abrirla se ve cada escaneo con artículo y peso; un toque lo despliega con lote, vencimiento, etiqueta original, lo enviado al WMS y cómo terminó (peso escrito, error del WMS, no calza…). *Reiniciar* limpia esa lista; cambiar de perfil también.

Un perfil de cliente hace una de dos cosas:

- **Sumar el peso** en la burbuja.
- **Enviar al WMS**: arma el código con la plantilla, lo escribe en el campo con el cursor y confirma con Enter. Si la etiqueta trae peso, espera hasta 4 s la pantalla del peso (la reconoce por su texto, por defecto "Introduzca peso") y lo escribe con Enter. Si el WMS muestra un error ("no existe", "mal formateada", "error"…) **no escribe el peso** y avisa. Con **Peso manual (respaldo)** encendido, solo envía el código y la burbuja muestra el peso para teclearlo.

Se crean y editan en *Configuración avanzada → Perfiles de etiquetas de clientes*; cada campo del formulario trae su explicación. **Probar** muestra lo que se leería con una etiqueta real. *Compartir perfiles* / *Pegar perfiles copiados* los pasan de un terminal a otro.

Plantilla: `{articulo}` `{lote}` `{vence}` (AAMMDD) `{peso}` `{codigo}`. `{lote:20}` rellena con espacios a la izquierda hasta 20; `{articulo:014}` con ceros hasta 14. `{codigo}` es la etiqueta original menos los caracteres de **Omitir** (ej. `1-4, 20`). Ejemplos de fábrica, Minerva (51 dígitos, empieza con `3000`) y Cárnicos (GS1):

```text
#02{articulo:014}17{vence}10{lote:20}
300069800701300859400100124010273804112026060000800
→ #02000004001001241727010310            04112026   peso 27.38

#02{articulo:014}10{lote:20}17{vence}
921000282310301950010262235661R17260602
→ #020000000100028210          262235661R17260602   peso 19.500
```

Enviar no suma: no hay aviso de duplicado ni de artículo incorrecto, ni cuenta en la burbuja. El Enter automático necesita Android 11 o superior.

### Insertar en dos momentos

El WMS pide el peso, lo procesa, y lo vuelve a pedir. Por eso la suma **no se
cierra en la primera inserción**: el botón dice *Insertar 1/2*, luego
*Insertar 2/2*, y sólo tras la segunda se reinicia la suma y se borra el
objetivo. Si escaneas algo entre las dos, la cuenta vuelve a empezar, porque ya
es otro total.

Se apaga en Ajustes con *Insertar el peso en dos momentos*.

### Señales de la burbuja

| Señal | Qué significa |
|---|---|
| Borde azul | Todo normal |
| **Amarillo unos segundos** | Esa etiqueta ya se había leído. **Se suma igual**, vibra doble, dice *"duplicado"* y la línea queda en amarillo para quitarla si sobra |
| Burbuja **amarilla llena** con borde blanco, chip **SUMA** | Los escaneos alimentan la suma |
| Burbuja **gris**, chip **WMS** | El escaneo va al WMS |
| Chip **SUMA** encendido | Los escaneos alimentan la suma |
| Chip **WMS** apagado | Los escaneos van al WMS |

Salir de **SUMA** con etiquetas acumuladas **inserta el total**. Si la inserción
falla porque no hay ningún campo enfocado, el modo se queda en SUMA: nadie
pierde la cuenta por un descuido.

### Peso a mano

Botón **Manual** en el panel. Abre un teclado numérico propio — no el del
sistema — porque la burbuja no toma el foco: **el cursor del WMS no se mueve** y
no se te tapa media pantalla con el teclado de Android.

- Acepta hasta 4 enteros y 3 decimales (`1234,567`), suficiente para cualquier
  pallet y corta el cero de más por dedo con guante.
- Rechaza lo que no sea un peso válido o pase de 2000 kg: avisa y no suma nada.
- Un peso a mano **nunca se marca duplicado**, aunque repitas el valor: dos
  cajas pesadas a mano con el mismo número son dos cajas, no una lectura
  repetida.
- Mientras el teclado está abierto el panel no se cierra solo, para que no se
  pierda lo tecleado.

### Apagar la burbuja

En el panel, botón **Salir**. Pide **dos toques** — el primero lo pone en rojo
preguntando *¿Seguro?* y se desarma solo a los 3 segundos. Apagar la burbuja en
mitad de un turno sería caro, y con guantes se toca lo que no es.

Para volver a encenderla: abre **Gestor de lectura** y toca *Mostrar burbuja*.

## 5. Peso objetivo y alertas

El WMS le dice al operario cuántos kg tomar. Si ese objetivo se le da a la app,
la burbuja avisa cuando llega y cuando se pasa.

**Fijarlo:** toca la línea *Objetivo* del panel y teclea el peso. Un **0** lo
borra. Se limpia solo al insertar el total, porque la tarea siguiente trae otro
pedido.

**Estados de la burbuja:**

| Estado | Señal |
|---|---|
| Falta | Borde azul, la línea dice cuánto falta |
| Cerca | La línea se pone azul claro al entrar en el umbral de cercanía |
| En peso | Borde y número **verdes**, vibración larga, voz *"completo"* |
| Excedido | Pastilla **rellena de rojo**, vibración triple, voz *"excedido"* |

La pastilla muestra `34,7 / 40 kg`, así que se lee de reojo sin abrir el panel.
El exceso manda sobre el aviso de duplicado: es el error que cuesta plata.

Los avisos suenan **solo al cambiar de estado**. Si hablaran en cada escaneo, el
operario dejaría de oírlos.

**Márgenes** (en Ajustes): *Tolerancia hacia abajo* es cuánto puede quedar
corto el pedido y contar como completo — 2 kg por defecto, así que un pedido de
40 kg está en peso entre 38 y 40. **Hacia arriba no hay tolerancia**: pasarse un
gramo ya es exceso y la pastilla se rellena de rojo. *Aviso de cercanía* es
cuántos kg antes de esa banda empieza a avisar (2 kg por defecto).

### Leer el objetivo desde la pantalla del WMS

Ya funciona contra easyWMS. En la pantalla *Tareas de picking* el objetivo está
en la línea **`Cantidad pendiente: 40 [KG]`**, y de ahí lo saca la app.

Dos trampas de esa pantalla, ya resueltas:

- Justo debajo hay **`Cantidad restante`**, casi igual de nombre. Por eso se
  ancla al texto exacto y no a algo como "Cantidad".
- Antes aparece `Dejar en: 000000000000788021`, un número de 18 dígitos. Por eso
  solo se lee lo que viene **después** del ancla, nunca antes.

### Quién lee, y por qué no estorba la burbuja

La burbuja **no lee nada**: sólo dibuja. Quien lee es el **servicio de
accesibilidad**, otra pieza de la misma app que no tiene ventana propia.

Android le entrega el árbol de nodos de la ventana activa. No son píxeles ni
OCR: son los textos tal como el WMS los publica. Por eso da igual que la burbuja
tape parte de la pantalla.

Y funciona porque la burbuja **no toma el foco**: la ventana activa sigue siendo
el WMS, así que es el WMS lo que se lee.

> Esto también explica por qué la lectura se pide **desde la burbuja** y no desde
> la pantalla de ajustes: si estás dentro de Gestor de lectura, la ventana activa es
> Gestor de lectura, y lo que se leería son sus propios textos.

**Para activarlo:**

1. Ajustes → campo *Texto antes del peso pedido en el WMS*. Trae
   `Cantidad pendiente`, que es lo correcto para easyWMS.
2. Marca *Leer el objetivo desde la pantalla del WMS* y guarda.

A partir de ahí el objetivo se rellena solo: cuando el operario abre una tarea,
el WMS redibuja, el servicio lee y la burbuja pasa a marcar `0 / 40 kg`.

**Para comprobarlo o ajustar el ancla:**

1. Deja el **WMS al frente** con una tarea abierta.
2. Abre el panel de la burbuja y **mantén pulsada la línea *Objetivo***. Eso
   captura la pantalla en ese instante, aplica el objetivo si lo encuentra, y
   guarda la lista de textos.
3. Abre Gestor de lectura → **PRUEBA → Ver la última lectura de pantalla**. Arriba sale
   el veredicto (*Objetivo detectado: 40 kg*) y debajo todo lo que vio.
4. Si no lo detectó, copia de esa lista el texto que precede al número y pégalo
   en el campo de anclaje.

La captura a mano funciona **aunque la casilla esté apagada**: es una lectura
puntual, no una suscripción. Lo que enciende la casilla es el automatismo.

**Si el WMS cambia de pantalla o de idioma** y el ancla deja de calzar, el
diagnóstico lo dice y basta con cambiar el texto del campo. Sin recompilar.

> Un separador de miles (`1.234` por 1234 kg) se leería como 1,234 kg. Se ve a
> simple vista en la burbuja y el objetivo siempre se puede teclear a mano.

La casilla *Leer el objetivo desde la pantalla del WMS* viene **apagada**.
Encenderla amplía el alcance real del servicio de accesibilidad: declarado solo
escucha el foco de entrada, y los eventos de cambio de pantalla se piden en
caliente únicamente si tú lo activas. Consúltalo con TI antes.

> El botón de diagnóstico funciona sin encender esa casilla: es una lectura
> puntual, no una suscripción.

## Accesibilidad: dejarla encendida

La accesibilidad está pensada para **quedarse encendida todo el turno**. Si hay
que apagarla y encenderla para que algo funcione, es un error de la app, no un
paso de uso.

Las versiones anteriores sí estorbaban, por dos motivos que ya están corregidos:

- **Bloqueaba el teclado.** Cuando la inserción por accesibilidad fallaba, la
  app copiaba al portapapeles y para eso le quitaba el foco al WMS un instante.
  Android no se lo devolvía solo, y el campo quedaba sin teclado. Ahora copia
  **sin tocar el foco de nadie**. (Esto se basaba en una afirmación mía que era
  falsa: Android 10+ impide *leer* el portapapeles en segundo plano, no
  *escribirlo*.)
- **Competía con lo que se escribe.** Con la lectura de pantalla activa, cada
  tecla escrita en el WMS disparaba una relectura, y la propia burbuja también
  al redibujarse. Ahora se ignoran los cambios de campos de texto y los de la
  propia app, se escucha sólo al WMS, y el recorrido de la pantalla corre en un
  hilo aparte que no toca al teclado.

Para insertar en campos tipo página web, que rechazan a menudo la escritura
directa, ahora selecciona el contenido y **pega** encima — reemplaza el valor
que el WMS deja precargado.

**La app no puede encenderse la accesibilidad sola** al abrir el WMS: Android lo
prohíbe a cualquier app normal, precisamente para que nadie la active sin
permiso. Si se quiere dejar activada en todos los terminales sin tocar cada uno,
lo hace TI por MDM — en Zebra, con el perfil *AccessMgr* de StageNow.

**La app del WMS se aprende sola** la primera vez que mantienes pulsada la línea
*Objetivo* con el WMS al frente. Aparece en Ajustes como *App del WMS aprendida*.

## 6. Calibración

- **Recorte de respaldo (desde / largo):** solo entra si el código no trae el
  `310n`. Si un peso no calza con la planilla, ajústalo aquí. Por defecto
  *desde 13, largo 7*.
- **Separador decimal:** coma por defecto. Si el WMS rechaza el valor, cámbialo
  a punto.
- **Opacidad y modo barra de borde:** para que estorbe menos.
- **Aviso hablado:** encendido por defecto. Los audios (*duplicado*, *sin
  peso*, *completo*, *excedido*) van **grabados dentro del APK**: no dependen
  del motor de voz del equipo, que en terminales como la Zebra MC3401 no viene o
  viene sin español. Suenan por el **canal de alarma**, porque en bodega el de
  notificaciones suele estar bajado. Si no se oye nada, sube el volumen de
  **alarma** del equipo y prueba con **Probar la voz**.
- **Cortar la salida de teclado en modo SUMA:** apagado por defecto. Enciéndelo
  cuando el operario necesite escanear con el cursor dentro del textbox del WMS
  sin que el código se escriba ahí. Requiere que el *Nombre del perfil asociado
  al WMS* sea exacto. Ver la sección 3.

## 7. Si algo falla

| Síntoma | Causa más probable |
|---|---|
| La burbuja no aparece | Falta el permiso de superposición, o el servicio se detuvo |
| Escaneo sin efecto | El intent no está configurado, o el chip está en **WMS** |
| En SUMA el código igual se escribe en el WMS | El nombre del perfil no calza, o el terminal no acepta `SET_CONFIG` |
| Aviso "Intent recibido pero sin código" | El extra tiene otro nombre: cópialo del aviso al campo *Nombre del extra* |
| Funcionaba y dejó de funcionar | La burbuja se ocultó, o el servicio murió: vuelve a abrir la app y toca *Mostrar burbuja* |
| "Sin peso en el código" | La etiqueta no trae `310n` y el recorte no calza. Si está rota, usa **Manual** |
| El botón dice *Copiar* | La accesibilidad no está activa (o la bloqueó el MDM) |
| El total entra mal en el WMS | Coma vs punto |
| No avisa al llegar al peso | No hay objetivo fijado: toca la línea *Objetivo* del panel |
| *Ver la última lectura* sale vacío | Aún no has capturado: mantén pulsada la línea Objetivo en la burbuja, con el WMS al frente |
| Lee la pantalla pero no detecta el objetivo | El texto de anclaje no calza: cópialo de la lista que sale en el diagnóstico |
| No se oye nada | Volumen de **alarma** al mínimo, o el aviso hablado está desmarcado |
| En SUMA el código igual entra al WMS | Mira *Último corte de teclado* en Ajustes: si dice RECHAZADO, el nombre del perfil no es el de DataWedge |

## Banco de pruebas

`index.html` abre en cualquier navegador y valida el parser contra la planilla
sin compilar nada. `node test.js` corre los mismos 11 casos que los tests de
Kotlin: **es la especificación**, si cambia una regla, cambia en los dos lados.
