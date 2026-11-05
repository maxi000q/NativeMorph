#!/bin/sh
# nm-win v2 - NativeMorph Windows environment, device boot script (inside proot).
VNC_PORT=5902
WEB_PORT=${NM_WEB_PORT:-6082}
RAM_MB=${NM_RAM_MB:-1024}
SMP=${NM_SMP:-2}
DISK=/root/env-disk.img
FMT=${NM_DISK_FORMAT:-raw}

export HOME=/root
export LANG=C.UTF-8
log() { echo "[nm-win] $*"; }

ldconfig 2>/dev/null
mkdir -p "/root/My Files" /run/samba /var/lib/samba/private \
  /var/cache/samba /var/log/samba /run/lock 2>/dev/null

if [ ! -s "$DISK" ]; then
  log "ERROR: no Windows disk found at $DISK"
  sleep 2
  exit 99
fi

# --- the player's files, shared into Windows over SMB ---------------
cat > /root/nm-smb.conf <<'CONF'
[global]
  workgroup = WORKGROUP
  netbios name = NATIVEMORPH
  security = user
  map to guest = Bad User
  load printers = no
  printing = bsd
  printcap name = /dev/null
  disable spoolss = yes
  log file = /var/log/samba/log.%m
  max log size = 20
  interfaces = 127.0.0.0/8
  bind interfaces only = yes
  smb ports = 445
  server role = standalone server
[My Files]
  path = /root/My Files
  read only = no
  browseable = yes
  guest ok = yes
  force user = root
CONF

port445() {
  python3 -c "import socket,sys;sys.exit(0 if socket.socket().connect_ex(('127.0.0.1',445))==0 else 1)" 2>/dev/null
}

start_smb() {
  smbd -s /root/nm-smb.conf -D >>/tmp/smbd.log 2>&1
}

start_smb
i=0
while [ $i -lt 12 ]; do
  if port445; then break; fi
  sleep 0.5
  i=$((i + 1))
done
if ! port445; then
  log "the file share did not answer, restarting it once"
  start_smb
  sleep 2
fi
if port445; then
  log "file share up: \\\\10.0.2.2\\My Files"
else
  log "WARNING: the file share failed - see /tmp/smbd.log"
fi

# --- the machine -----------------------------------------------------
log "booting Windows 7 (x86 emulated, ${RAM_MB} MB, ${SMP} cores)"
qemu-system-x86_64 \
  -machine pc,accel=tcg \
  -cpu max \
  -smp "$SMP" \
  -m "$RAM_MB" \
  -drive "file=$DISK,format=$FMT,if=ide,index=0,media=disk" \
  -vnc 127.0.0.1:2 -k en-us \
  -usb -device usb-tablet \
  -netdev user,id=n0 -device e1000,netdev=n0 \
  -boot c -name nm-windows >/tmp/qemu.log 2>&1 &
QEMU_PID=$!
sleep 3
if ! kill -0 $QEMU_PID 2>/dev/null; then
  log "qemu failed to start:"
  tail -20 /tmp/qemu.log
  sleep 2
  exit 98
fi

log "serving the screen on 127.0.0.1:$WEB_PORT"
exec websockify --web /usr/local/share/nm/web "$WEB_PORT" localhost:$VNC_PORT
