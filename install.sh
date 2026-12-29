#!/bin/bash
# Instalación completa del servidor para la app de Android, sin Telegram.
# La app copia esta carpeta al VPS y ejecuta este archivo. Se puede repetir.
set -euo pipefail

cd "$(dirname "$(readlink -f "$0")")"
DIR="$PWD"
UNIT=/etc/systemd/system/chomelo.service
export DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=a

fail() { echo "❌ $1" >&2; exit 1; }

[ "$(id -u)" = 0 ] || fail "Hay que instalar como root"
command -v apt-get >/dev/null || fail "Solo funciona en Ubuntu o Debian"
if [ -f "$UNIT" ] && ! grep -qx "WorkingDirectory=$DIR" "$UNIT"; then
    fail "Este servidor ya tiene el panel instalado en otra carpeta"
fi

if command -v cloud-init >/dev/null; then
    echo "⏳ Esperando a que el servidor termine de prepararse..."
    timeout 300 cloud-init status --wait >/dev/null 2>&1 || true
fi

echo "📚 Instalando programas (tarda uno o dos minutos)..."
apt-get -o DPkg::Lock::Timeout=300 update -q
apt-get -o DPkg::Lock::Timeout=300 install -y -q \
    python3 python3-psutil python3-dotenv nftables openssl iproute2 procps

[ -f .env ] || printf 'TOKEN=\nADMIN_ID=\nMAX_CONNECTIONS=1\n' > .env
chmod 600 .env

cat > "$UNIT" <<EOF
[Unit]
Description=Chomelo
After=network-online.target
Wants=network-online.target

[Service]
WorkingDirectory=$DIR
ExecStart=/usr/bin/python3 main.py
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable chomelo

./setup-ssh.sh
