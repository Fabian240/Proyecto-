# Chomelo

Panel para llevar el registro de usuarios de un VPS: crear, renovar,
suspender y eliminar usuarios, con vencimiento automático y estado del servidor.

> **Alcance:** por defecto solo lleva el registro en su base de datos. Si ejecutas
> `setup-ssh.sh`, también crea, bloquea y borra cuentas SSH reales en el VPS.

## Vigía, la app de Android (la forma más fácil)

La app instala y administra el servidor sola, por SSH y sin Telegram:

1. Crea un droplet con **Ubuntu 24.04** y contraseña de root.
2. Abre la app y crea tu perfil con usuario y contraseña.
3. Toca **Agregar servidor**, escribe la IP y la contraseña, y toca **Instalar**.

El perfil guarda todos tus servidores, cifrados en el teléfono. Se abre con contraseña o
huella y se bloquea solo tras un minuto fuera de la app. La copia de seguridad es un
archivo cifrado con tu contraseña: si la olvidas, nadie puede abrirlo. La app recuerda
la identidad de cada servidor para detectar suplantaciones. En el servidor todo queda en `/opt/chomelo`.

Sin servidor (todo se guarda en el teléfono):

- **Consolas** en el mismo wifi: PS4, PS5 y Xbox responden si están encendidas; Xbox 360 y
  Switch solo se llevan a mano. Diario de juego, metas, juegos, gastos, recordatorios y
  batería del control. Los tiempos y la batería son **estimados**: la consola no los comparte,
  ni tampoco su temperatura.
- **Wifi e internet:** aparatos conectados, aviso de aparato nuevo, ping, velocidad y revisión
  de por qué está lento. El consumo de cada aparato solo lo sabe el router.
- **Mi router** (MitraStar GPT-2841GX2X2): con la contraseña guardada una vez, lee cortes, fibra,
  puertos y aparatos sin mostrar su página. Prueba la contraseña una sola vez, porque a los tres
  fallos el router se bloquea. Los cambios (visitas, reinicio) los confirma siempre la persona.
  No guarda la IP pública ni otras claves.
- **Memoria:** rutina, avisos de lo raro, resumen semanal y logros. Son reglas, no inteligencia
  artificial, y se puede ver y borrar.
- **Horizonte vivo:** un paisaje original que sigue la hora, el clima (Open-Meteo, solo recibe la
  ciudad), la consola y los cortes. También es widget, tablero y fondo de pantalla.
- **Acciones:** «Voy a jugar», «Ya terminé», «Me voy a dormir», reglas propias, voz, gestos, burbuja
  flotante y despertador.
- **Televisor** con Google TV o Android TV, por el protocolo de su control remoto. **Música** con
  los botones del reproductor activo, sin pedir acceso a las notificaciones.
- **Encender la PS4** abre PS Remote Play, la app oficial. Vigía no usa claves de Sony.
- **Día a día:** dónde quedé, retos, cápsulas, pendientes, pagos, compras, ahorro y ofertas (abre la
  PS Store; el precio se mira allí).

Para **Spotify** se crea una app en su panel de desarrolladores con la dirección
`http://127.0.0.1:8765/callback`. El ID de cliente se pega en Música o se pone al compilar con
`SPOTIFY_ID`; el secreto no se usa. El permiso queda cifrado en el teléfono y dura seis meses.

El **consumo en vivo** de cada puerto LAN sale de los bytes que cuenta el router. Depende de que su
página los muestre: si no aparece una tabla con esos datos, Vigía lo dice y no inventa un número.

**En preparación (1.5), sin publicar:** rediseño sobrio, con cada dato leído de verdad y su hora.

- Diseño en `android/design/1.5.html` (datos de ejemplo). Cada color es una cosa: azul PS4, naranja
  TV, verde música, morado internet; el rojo solo marca fallas y siempre lleva texto.
- Carátulas de canciones, juegos y apps del TV, ordenadas por uso. Se piden a su fuente oficial desde
  el teléfono y no se guardan en el repositorio; si falta una, la persona pone su imagen.
  Comprobado: PlayStation da la carátula por el código del juego que dice la consola (`titlecontainer`),
  y Google Play publica el ícono de cada app por su nombre de paquete.
- «Tu día»: qué pasaba en la casa a cada hora, con lo que Vigía alcanzó a anotar.
- ¿Soy yo o es PlayStation?, mi disco, avance por capítulos, álbum, enviar fotos y videos al TV,
  panel táctil, dictado, favoritos, búsqueda única y preguntas sobre los datos propios.
- Prueba de conexiones: router, TV, entrada de la PS4, consola, Spotify e internet.
- Volumen del TV con los botones del celular, control en la notificación y apagado con temporizador.
- Tiempo de una descarga según el cable, historial del cable y aviso si baja a 100 con la PS4 encendida.
- Spotify: lo que sigue en la cola y pedir un artista por voz.
- Datos en vivo con la app abierta: TV al instante, consola e internet cada pocos segundos, Spotify
  según su límite. Cada dato que deja de llegar se marca con la hora de la última lectura.
- Ambiente del juego: el fondo toma la carátula difuminada; los colores de cada cosa no cambian.
- Partida: duración, nota y canciones que sonaron, con botón para guardarlas como playlist
  (`POST /me/playlists`, pide un permiso nuevo) y para compartirla.
- Tu mes en carátulas, con el tamaño según el tiempo, y tablero en vivo con el celular acostado.
- Descartado: que Vigía actúe sola. Solo hace algo cuando la persona lo toca o lo pide.

Con un servidor:

- **Consumo y velocidad** de cada usuario, por día y en vivo. Mide el tráfico entre el
  servidor e internet; no guarda qué páginas visita nadie.
- **Límites** de datos al mes y de velocidad, cuentas de prueba y botón de pánico.
- **Alertas** por intentos en puertos de torrent, minería, correo o servicios internos, y
  por cuentas compartidas. Se detectan por el puerto, así que son una pista, no una prueba.
  Con la app cerrada, Android revisa cada 15 minutos o más; los avisos al instante mantienen
  una conexión abierta y gastan algo de batería.
- **Bloqueo** de juegos, anuncios o adultos por DNS. Ayuda, pero no es infalible.
- **Nube:** el perfil se guarda cifrado en el servidor y se abre en `https://…/vigia/`. El
  servidor no puede leerlo. Se recupera con un código por correo (Resend) **y** el código de papel.
- **Llave SSH** en vez de contraseña, con fail2ban, reinicio y actualización desde la app.
- **Dominio propio** para dar a los clientes en lugar de la IP. No la oculta del todo: un
  dominio siempre se puede traducir a su IP.

Para compilarla hace falta el SDK de Android (plataforma 34 y build-tools 35.0.0):

```bash
KEYSTORE_PASSWORD=... android/build.sh RUTA_SDK clave.jks vigia.apk
```

Usa la misma clave en cada versión: Android no deja actualizar una app firmada con otra.

| Archivo | Qué hace |
|---|---|
| `android/assets/` | Pantallas: `app.js` (perfil y servidores), `home.js` (Inicio y Casa), `web.js` (navegador) |
| `android/java/…/Home.java` | Memoria de la casa |
| `panel.py` | Órdenes que la app envía al servidor |
| `monitor.py` | Consumo y alertas |
| `shaper.py`, `dnsfilter.py` | Límite de velocidad y bloqueo por categorías |
| `cloud.py`, `web.py` | Perfil en la nube y su página |

© 2026 Fabian. Todos los derechos reservados.

El resto de este documento es para la instalación manual con el bot de Telegram.
No mezcles las dos en el mismo servidor.

## Instalación

Requiere Python 3.10 o superior.

```bash
cd /root/Proyecto-
python3 -m venv venv
venv/bin/pip install -r requirements.txt
cp .env.example .env && chmod 600 .env
nano .env                       # TOKEN y ADMIN_ID
cp chomelo.service /etc/systemd/system/
systemctl daemon-reload
systemctl enable chomelo
systemctl restart chomelo
```

Solo el usuario `ADMIN_ID` puede usar el bot, y solo en chat privado.

## Actualizar desde la versión anterior (una sola vez)

El `.env` antiguo estaba en git, así que `git reset` lo borra al actualizar.
Además cambian las dependencias. **No uses el `update.sh` antiguo**; haz esto:

1. En @BotFather, revoca el token antiguo (`/revoke`) y copia el nuevo.
2. En el VPS:

```bash
cd /root/Proyecto-
cp .env /root/chomelo.env.copia
git fetch origin main
git reset --hard origin/main
cp /root/chomelo.env.copia .env && chmod 600 .env
nano .env                       # pon el TOKEN nuevo
```

3. Sigue la instalación desde `python3 -m venv venv`, sin el paso `cp .env.example .env`.

En el primer arranque la base de datos se convierte sola: las contraseñas pasan a
guardarse cifradas (hash) y, si hay nombres repetidos (sin distinguir mayúsculas),
queda el último. Antes se crea una copia `saas.db.<fecha>.bak`, que **contiene las
contraseñas en claro**: bórrala cuando compruebes que todo está bien.

Las siguientes veces basta con `./update.sh`.

## Cuentas SSH reales (opcional)

Para apps que se conectan por SSH, como HTTP Injector. Requiere Ubuntu 22.04+ o
Debian 12+, con el bot ya funcionando:

```bash
./setup-ssh.sh
```

- Los usuarios nuevos reciben una cuenta. A los que ya tenías se les crea al pulsar
  **NUEVA CONTRASEÑA**.
- Al suspender, vencer o borrar, la cuenta se bloquea y se cortan sus conexiones.
- **Una conexión por usuario** (`MAX_CONNECTIONS` en `.env`). Si entra un segundo
  dispositivo se queda el más nuevo y se corta el anterior en unos segundos.
- **Solo navegación:** se permiten los puertos web, de mensajería y de lectura de correo
  (`ALLOWED_PORTS` en `setup-ssh.sh`). El resto se rechaza, incluidos los habituales de
  torrent, minería y envío de correo. No es infalible: algo que use el puerto 443 parece
  una web normal.
- Las cuentas no dan consola ni acceso a los servicios internos del VPS.
- El bot nunca toca cuentas que no haya creado él. Tu propio acceso no cambia.

| Puerto | Modo en HTTP Injector |
|---|---|
| 22 (el de tu SSH) | SSH directo |
| 80 | SSH + payload HTTP (el bot te da el payload) |
| 443 | SSH + SSL/TLS (SNI), con o sin payload |

Si el 80 o el 443 ya están ocupados por una web, usa 8080 u 8443. El panel muestra los
puertos reales. El túnel SSH no transporta UDP: algunos juegos y llamadas no funcionarán.

No cierres tu sesión SSH actual hasta comprobar que puedes abrir otra.

Para desactivarlo, bloquea o borra antes los usuarios desde el bot y luego:

```bash
sed -i 's/^SSH_ACCOUNTS=.*/SSH_ACCOUNTS=0/' .env && systemctl restart chomelo
```

Deja puestas la configuración de SSH y el cortafuegos mientras exista alguna cuenta.

## API (opcional)

Define `API_KEY` en `.env` y ejecuta:

```bash
venv/bin/uvicorn api:app --host 127.0.0.1 --port 8000
curl -H "X-API-Key: TU_CLAVE" http://127.0.0.1:8000/status
```

## Pruebas

```bash
pip install -r requirements-dev.txt
python -m pytest
```
