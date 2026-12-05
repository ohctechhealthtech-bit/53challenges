#!/bin/bash
# 53 Challenges — server settings for ~500 concurrent users.
#
# Run once as root on the Plesk server, BEFORE deploy.sh (deploy.sh restarts
# the service, which picks these up). Safe to run again: it only rewrites its
# own drop-in file and reads everything else.
#
#   bash scale-500.sh
#
# What it does:
#   1. A systemd drop-in for challenges-api: more open files (each connection
#      is one), a heap of 40% of RAM instead of Java's default 25%, and exit on
#      out-of-memory so systemd restarts it cleanly instead of limping on.
#   2. Prints CPU, memory and the MariaDB limits the app's pool depends on,
#      with a warning for any that are too low.
#   3. Checks the two session tables exist (a missing one makes every
#      signed-in request log a warning and run a failing query).
set -euo pipefail

UNIT=challenges-api
DROPIN_DIR=/etc/systemd/system/${UNIT}.service.d

mkdir -p "$DROPIN_DIR"
cat > "$DROPIN_DIR/scale-500.conf" <<'EOF'
# Written by migration/scale-500.sh — load-test settings for ~500 users.
[Service]
LimitNOFILE=65536
Environment="JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=40 -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError"
EOF
systemctl daemon-reload
echo "OK  systemd drop-in written: $DROPIN_DIR/scale-500.conf (applies on the next restart)"

echo
echo "--- Server"
echo "CPU cores: $(nproc)"
free -m | awk 'NR==2 {printf "Memory: %s MB total, %s MB available\n", $2, $7}'
if [ "$(nproc)" -lt 2 ]; then
  echo "WARN only one CPU core: sign-ins will queue under load (each password check is ~0.25 s of CPU)"
fi

echo
echo "--- MariaDB"
if command -v plesk >/dev/null 2>&1; then
  MAXC=$(plesk db -Ne "SELECT @@max_connections")
  WAIT=$(plesk db -Ne "SELECT @@wait_timeout")
  echo "max_connections = $MAXC   wait_timeout = ${WAIT}s"
  if [ "$MAXC" -lt 80 ]; then
    echo "WARN max_connections under 80: lower the app pool (Environment=DB_POOL_SIZE=20 in the unit) or raise max_connections"
  fi
  if [ "$WAIT" -le 120 ]; then
    echo "WARN wait_timeout of ${WAIT}s is at or under the pool's 120 s keepalive; raise wait_timeout to 600 or more"
  fi

  DBN=$(systemctl show "$UNIT" -p Environment | tr ' ' '\n' | sed -n 's/^DB_NAME=//p')
  if [ -n "$DBN" ]; then
    for T in session_revocation session_denylist; do
      N=$(plesk db -Ne "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='${DBN}' AND table_name='${T}'")
      if [ "$N" = "1" ]; then
        echo "OK  table $T exists"
      else
        echo "WARN table $T is missing in $DBN: run the matching file in db/ (011 or 014) before deploying"
      fi
    done
  fi
else
  echo "plesk CLI not found; check max_connections and wait_timeout by hand"
fi

echo
echo "Next: run deploy.sh to install the new jar (it restarts the service)."
