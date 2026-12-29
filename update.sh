#!/bin/bash
set -euo pipefail

cd "$(dirname "$(readlink -f "$0")")"

echo "🔄 Actualizando desde GitHub..."
git fetch origin main
git reset --hard origin/main

if [ ! -f .env ]; then
    echo "❌ Falta .env: copia .env.example y complétalo. No se reinicia el servicio."
    exit 1
fi

# Instala con el mismo Python que usa el servicio.
PYTHON="${PYTHON:-$(systemctl show -p ExecStart --value chomelo | sed -n 's/.*path=\([^ ;]*python[^ ;]*\).*/\1/p' | head -n1)}"
PYTHON="${PYTHON:-python3}"

echo "📚 Instalando dependencias con $PYTHON..."
"$PYTHON" -m pip install -q -r requirements.txt

if grep -q '^SSH_ACCOUNTS=1' .env; then
    # Actualiza también túneles y cortafuegos, y reinicia el bot.
    exec ./setup-ssh.sh
fi

echo "♻️ Reiniciando servicio..."
systemctl restart chomelo
sleep 3
systemctl is-active --quiet chomelo || {
    echo "❌ El servicio no arrancó. Revisa: journalctl -u chomelo -n 50"
    exit 1
}

echo "✅ Listo"
