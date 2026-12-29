#!/bin/bash
# Empaqueta los archivos del servidor que la app copia al VPS: bundle.sh DESTINO
set -euo pipefail
OUT="$(readlink -f "$1")"
cd "$(dirname "$(readlink -f "$0")")/.."
FILES=(accounts.py config.py db.py install.sh main.py monitor.py panel.py service.py setup-ssh.sh system.py tasks.py tunnel.py)
# Sin fechas ni dueños, para que el mismo código dé siempre la misma versión.
tar --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner -cf - "${FILES[@]}" | gzip -9n > "$OUT/server.tar.gz"
sha256sum "$OUT/server.tar.gz" | cut -c1-16 > "$OUT/server.version"
