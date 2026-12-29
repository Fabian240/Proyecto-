#!/bin/bash
# Prepara el VPS para que el bot gestione cuentas SSH de solo túnel.
# Se puede ejecutar varias veces. No cambia el acceso de tus cuentas actuales.
set -euo pipefail

cd "$(dirname "$(readlink -f "$0")")"
GROUP=chomelo
SSHD_CONF=/etc/ssh/sshd_config.d/10-chomelo.conf
INTERNAL_PORT=22022

# Únicos puertos de internet que pueden usar los clientes: web, mensajería,
# notificaciones y lectura de correo. Lo demás (torrent, minería...) se rechaza.
ALLOWED_PORTS="80, 443, 993, 995, 5222, 5223, 5228-5230, 8080, 8443"

fail() { echo "❌ $1" >&2; exit 1; }

[ "$(id -u)" = 0 ] || fail "Ejecútalo como root"
[ -f .env ] || fail "Falta .env: termina antes la instalación del README"
command -v apt-get >/dev/null || fail "Solo funciona en Debian o Ubuntu"
command -v sshd >/dev/null || fail "No está instalado el servidor OpenSSH"
grep -Eqi '^\s*Include\s+/etc/ssh/sshd_config\.d/\*\.conf' /etc/ssh/sshd_config ||
    fail "/etc/ssh/sshd_config no carga sshd_config.d (necesitas Ubuntu 22.04+ o Debian 12+)"

echo "📚 Instalando paquetes..."
if ! command -v nft >/dev/null || ! command -v openssl >/dev/null || ! command -v ss >/dev/null; then
    apt-get -o DPkg::Lock::Timeout=300 update -q
    apt-get -o DPkg::Lock::Timeout=300 install -y -q nftables openssl iproute2
fi

getent group "$GROUP" >/dev/null || groupadd --system "$GROUP"
id chomelo-proxy >/dev/null 2>&1 ||
    useradd --system --user-group --no-create-home --home-dir /nonexistent \
        --shell /usr/sbin/nologin chomelo-proxy
GID="$(getent group "$GROUP" | cut -d: -f3)"

echo "🔐 Configurando SSH..."
mkdir -p /run/sshd
mkdir -p /etc/chomelo
LIMITS="PasswordAuthentication yes
AuthenticationMethods password
AllowTcpForwarding local
AllowStreamLocalForwarding no
AllowAgentForwarding no
X11Forwarding no
PermitTunnel no
PermitTTY no
ForceCommand /usr/sbin/nologin
ClientAliveInterval 30
ClientAliveCountMax 3"

cat > "$SSHD_CONF" <<EOF
# Generado por setup-ssh.sh: las cuentas del panel solo pueden abrir túneles.
Match Group $GROUP
$LIMITS
Match all
EOF
if ! sshd -t; then
    rm -f "$SSHD_CONF"
    fail "La configuración de SSH no es válida; se ha retirado"
fi

# Segundo SSH, solo local y solo para las cuentas del panel. Así los puertos HTTP y
# SSL nunca dan acceso a root ni a tus otras cuentas.
cat > /etc/chomelo/sshd_config <<EOF
ListenAddress 127.0.0.1:$INTERNAL_PORT
PidFile none
UsePAM yes
PermitRootLogin no
PubkeyAuthentication no
KbdInteractiveAuthentication no
AllowGroups $GROUP
LoginGraceTime 30
MaxAuthTries 3
MaxStartups 200:30:500
$LIMITS
EOF
# Todas las conexiones llegan desde 127.0.0.1: no se puede castigar por dirección.
if sshd -T | grep -qi '^persourcepenalties '; then
    echo "PerSourcePenalties no" >> /etc/chomelo/sshd_config
fi
sshd -t -f /etc/chomelo/sshd_config || fail "La configuración del SSH interno no es válida"

echo "🧱 Configurando cortafuegos para las cuentas del panel..."
cat > /etc/chomelo/firewall.nft <<EOF
# Generado por setup-ssh.sh. Solo afecta al tráfico de las cuentas del panel.
table inet chomelo
delete table inet chomelo
table inet chomelo {
    # Consumo por usuario e intentos bloqueados: los lee monitor.py
    set up { type uid; size 8192; flags dynamic; counter; }
    set down { type mark; size 8192; flags dynamic; counter; }
    set denied { type uid . inet_service; size 8192; flags dynamic,timeout; timeout 1h; counter; }
    set denied_local { type uid . inet_service; size 8192; flags dynamic,timeout; timeout 1h; counter; }

    chain deny {
        tcp flags syn update @denied { meta skuid . tcp dport }
        reject
    }
    chain deny_local {
        tcp flags syn update @denied_local { meta skuid . tcp dport }
        reject
    }
    # Las llena shaper.py: velocidad por usuario y desvío de DNS para los bloqueos.
    chain limit_up { }
    chain limit_down { }
    chain dns_rules { }
    chain dns {
        type nat hook output priority -100; policy accept;
        meta skgid $GID jump dns_rules
    }
    chain panel {
        # La marca permite reconocer después las respuestas de cada usuario.
        ct mark set meta skuid
        tcp dport 53 accept
        udp dport 53 accept
        # Tras el desvío, "oifname" sigue siendo la salida original: se mira la dirección.
        ip daddr 127.0.0.1 meta l4proto { tcp, udp } th dport 5300 accept
        # Servicios internos del VPS y redes privadas
        oifname "lo" jump deny_local
        ip daddr { 10.0.0.0/8, 100.64.0.0/10, 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16 } jump deny_local
        ip6 daddr { fc00::/7, fe80::/10 } jump deny_local
        tcp dport != { $ALLOWED_PORTS } jump deny
        meta l4proto != tcp reject
        jump limit_up
        update @up { meta skuid }
    }
    chain output {
        type filter hook output priority 0; policy accept;
        # En positivo: el tráfico del propio kernel no tiene grupo y no debe entrar aquí.
        meta skgid $GID jump panel
    }
    chain input {
        type filter hook input priority 0; policy accept;
        ct direction reply ct mark != 0 jump limit_down
        ct direction reply ct mark != 0 update @down { ct mark }
    }
}
EOF
nft -c -f /etc/chomelo/firewall.nft ||
    fail "El cortafuegos no es compatible con este sistema: usa Ubuntu 22.04+ o Debian 12+"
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
cat > /etc/systemd/system/chomelo-sshd.service <<EOF
[Unit]
Description=SSH interno de las cuentas de Chomelo
After=network.target chomelo-firewall.service
Requires=chomelo-firewall.service

[Service]
ExecStart=$(command -v sshd) -D -f /etc/chomelo/sshd_config
Restart=always
RestartSec=3
LimitNOFILE=65536
# Compartido con el SSH principal: no borrarlo al parar este.
RuntimeDirectory=sshd
RuntimeDirectoryMode=0755
RuntimeDirectoryPreserve=yes

[Install]
WantedBy=multi-user.target
EOF

echo "🌐 Configurando los puertos HTTP y SSL..."
install -m 755 tunnel.py /etc/chomelo/tunnel.py
mkdir -p /etc/chomelo/acme
if [ ! -f /etc/chomelo/tls.key ]; then
    openssl req -x509 -newkey rsa:2048 -nodes -days 3650 -subj "/CN=localhost" \
        -keyout /etc/chomelo/tls.key -out /etc/chomelo/tls.crt 2>/dev/null
fi
chown root:chomelo-proxy /etc/chomelo/tls.key
chmod 640 /etc/chomelo/tls.key

# Si ya hay una web en 80 o 443 no se toca: se usa el puerto alternativo.
systemctl stop chomelo-tunnel 2>/dev/null || true
free_port() {
    for port in "$@"; do
        if [ -z "$(ss -Hltn "sport = :$port")" ]; then echo "$port"; return; fi
    done
    return 1
}
HTTP_PORT="$(free_port 80 8080 8880)" || fail "Los puertos 80, 8080 y 8880 están ocupados"
TLS_PORT="$(free_port 443 8443 2053)" || fail "Los puertos 443, 8443 y 2053 están ocupados"

cat > /etc/systemd/system/chomelo-tunnel.service <<EOF
[Unit]
Description=Puertos HTTP y SSL de Chomelo
After=network.target chomelo-sshd.service

[Service]
User=chomelo-proxy
AmbientCapabilities=CAP_NET_BIND_SERVICE
CapabilityBoundingSet=CAP_NET_BIND_SERVICE
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes
LimitNOFILE=65536
# HUP: vuelve a leer el certificado sin cortar a nadie.
ExecReload=/bin/kill -HUP \$MAINPID
ExecStart=/usr/bin/python3 /etc/chomelo/tunnel.py $HTTP_PORT $TLS_PORT $INTERNAL_PORT /etc/chomelo/tls.crt /etc/chomelo/tls.key
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF

# Panel web: solo local. Se entra por el puerto SSL, en /vigia/, cuando se activa la nube.
cat > /etc/systemd/system/chomelo-web.service <<EOF
[Unit]
Description=Panel web de Vigía
After=network.target chomelo-tunnel.service

[Service]
WorkingDirectory=$PWD
ExecStart=/usr/bin/python3 web.py
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable chomelo-firewall chomelo-sshd chomelo-tunnel chomelo-web
systemctl restart chomelo-firewall
systemctl restart chomelo-sshd
systemctl restart chomelo-tunnel
systemctl try-reload-or-restart ssh

if command -v ufw >/dev/null && ufw status | grep -q '^Status: active'; then
    ufw allow "$HTTP_PORT/tcp"
    ufw allow "$TLS_PORT/tcp"
fi

SSHD_EFFECTIVE="$(sshd -T)"
if grep -Eq '^(allowusers|allowgroups) ' <<<"$SSHD_EFFECTIVE"; then
    echo "⚠️ Tu SSH limita quién entra (AllowUsers/AllowGroups): añade el grupo $GROUP a AllowGroups."
fi

echo "⚙️ Activando las cuentas en .env..."
PORT="$(awk '$1 == "port" {print $2; exit}' <<<"$SSHD_EFFECTIVE")"
[ -z "$(tail -c1 .env)" ] || echo >> .env
sed -i '/^SSH_ACCOUNTS=/d; /^SSH_PORT=/d; /^HTTP_PORT=/d; /^TLS_PORT=/d' .env
printf 'SSH_ACCOUNTS=1\nSSH_PORT=%s\nHTTP_PORT=%s\nTLS_PORT=%s\n' \
    "$PORT" "$HTTP_PORT" "$TLS_PORT" >> .env
systemctl restart chomelo
systemctl restart chomelo-web
sleep 3
for service in chomelo-firewall chomelo-sshd chomelo-tunnel chomelo chomelo-web; do
    systemctl is-active --quiet "$service" ||
        fail "$service no arrancó. Revisa: journalctl -u $service -n 50"
done

echo "✅ Listo. Puertos: SSH $PORT, HTTP $HTTP_PORT, SSL $TLS_PORT."
echo "   Si tu proveedor tiene cortafuegos propio, abre también ahí esos puertos."
