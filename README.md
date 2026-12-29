# Chomelo

Panel de Telegram para llevar el registro de usuarios de un VPS: crear, renovar,
suspender y eliminar usuarios, con vencimiento automático y estado del servidor.

> **Alcance:** el panel gestiona su propia base de datos. Todavía no crea ni
> bloquea cuentas en el sistema (SSH, VPN, hosting...).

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
