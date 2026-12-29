#!/bin/bash
# Prepara el VPS para que el bot gestione cuentas SSH de solo túnel.
# Se puede ejecutar varias veces. No cambia el acceso de tus cuentas actuales.
set -euo pipefail

cd "$(dirname "$(readlink -f "$0")")"
GROUP=chomelo
SSHD_CONF=/etc/ssh/sshd_config.d/10-chomelo.conf

fail() { echo "❌ $1" >&2; exit 1; }

[ "$(id -u)" = 0 ] || fail "Ejecútalo como root"
[ -f .env ] || fail "Falta .env: termina antes la instalación del README"
command -v apt-get >/dev/null || fail "Solo funciona en Debian o Ubuntu"
command -v sshd >/dev/null || fail "No está instalado el servidor OpenSSH"
grep -Eqi '^\s*Include\s+/etc/ssh/sshd_config\.d/\*\.conf' /etc/ssh/sshd_config ||
    fail "/etc/ssh/sshd_config no carga sshd_config.d (necesitas Ubuntu 20.04+ o Debian 11+)"

echo "📚 Instalando nftables..."
command -v nft >/dev/null || { apt-get update -q; apt-get install -y -q nftables; }

getent group "$GROUP" >/dev/null || groupadd --system "$GROUP"
GID="$(getent group "$GROUP" | cut -d: -f3)"

echo "🔐 Configurando SSH..."
mkdir -p /run/sshd
cat > "$SSHD_CONF" <<EOF
# Generado por setup-ssh.sh: las cuentas del panel solo pueden abrir túneles.
Match Group $GROUP
    PasswordAuthentication yes
    AuthenticationMethods password
    AllowTcpForwarding local
    AllowStreamLocalForwarding no
    AllowAgentForwarding no
    X11Forwarding no
    PermitTunnel no
    PermitTTY no
    ForceCommand /usr/sbin/nologin
Match all
EOF
if ! sshd -t; then
    rm -f "$SSHD_CONF"
    fail "La configuración de SSH no es válida; se ha retirado"
fi

echo "🧱 Configurando cortafuegos para las cuentas del panel..."
mkdir -p /etc/chomelo
cat > /etc/chomelo/firewall.nft <<EOF
# Generado por setup-ssh.sh. Solo afecta al tráfico de las cuentas del panel.
table inet chomelo
delete table inet chomelo
table inet chomelo {
    chain panel {
        tcp dport 53 accept
        udp dport 53 accept
        # Servicios internos del VPS y redes privadas
        oifname "lo" reject
        ip daddr { 10.0.0.0/8, 100.64.0.0/10, 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16 } reject
        ip6 daddr { fc00::/7, fe80::/10 } reject
        # Correo: evita que usen el VPS para spam
        tcp dport { 25, 465, 587 } reject
    }
    chain output {
        type filter hook output priority 0; policy accept;
        # En positivo: el tráfico del propio kernel no tiene grupo y no debe entrar aquí.
        meta skgid $GID jump panel
    }
}
EOF
cat > /etc/systemd/system/chomelo-firewall.service <<EOF
[Unit]
Description=Cortafuegos de las cuentas de Chomelo
After=nftables.service ufw.service

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=$(command -v nft) -f /etc/chomelo/firewall.nft

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable chomelo-firewall
systemctl restart chomelo-firewall
systemctl try-reload-or-restart ssh

SSHD_EFFECTIVE="$(sshd -T)"
if grep -Eq '^(allowusers|allowgroups) ' <<<"$SSHD_EFFECTIVE"; then
    echo "⚠️ Tu SSH limita quién entra (AllowUsers/AllowGroups): añade el grupo $GROUP a AllowGroups."
fi

echo "⚙️ Activando las cuentas en .env..."
PORT="$(awk '$1 == "port" {print $2; exit}' <<<"$SSHD_EFFECTIVE")"
[ -z "$(tail -c1 .env)" ] || echo >> .env
sed -i '/^SSH_ACCOUNTS=/d; /^SSH_PORT=/d' .env
printf 'SSH_ACCOUNTS=1\nSSH_PORT=%s\n' "$PORT" >> .env
systemctl restart chomelo
sleep 3
systemctl is-active --quiet chomelo ||
    fail "El bot no arrancó. Revisa: journalctl -u chomelo -n 50"

echo "✅ Listo. Los usuarios nuevos del bot tendrán cuenta SSH en el puerto $PORT."
