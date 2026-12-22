#!/bin/sh
# nm-boot v5
RES="${RESOLUTION:-1280x720}"
VNC_PORT=5901
WEB_PORT="${NM_WEB_PORT:-6081}"
export HOME=/root
export DISPLAY=:0
export LANG=C.UTF-8
export XDG_RUNTIME_DIR=/tmp/xdg
export XDG_CONFIG_HOME=/root/.config

log() { echo "[nm-linux] $*"; }

ldconfig 2>/dev/null
mkdir -p "$XDG_RUNTIME_DIR" /tmp/.X11-unix /root/Desktop "/root/My Files" 2>/dev/null
chmod 700 "$XDG_RUNTIME_DIR" 2>/dev/null
chmod 1777 /tmp /tmp/.X11-unix 2>/dev/null

rm -f /tmp/.X0-lock /tmp/.tX0-lock /tmp/.X11-unix/X0 2>/dev/null

if [ ! -f /root/.nm-setup-done ]; then
  cp -a /usr/local/share/nm/skel/.config /root/ 2>/dev/null
  touch /root/.nm-setup-done
fi

# the desktop shortcuts come back every boot so new ones appear with
# app updates as well
cp -a /usr/local/share/nm/desktop-entries/. /root/Desktop/ 2>/dev/null
mkdir -p /root/.config/xfce4 2>/dev/null
# the desktop's "Web Browser" helper: point it at epiphany whenever the real
# binary is in place, and fix a stale entry written by an older app whose
# payload was broken (a dead launcher here means every "open in browser"
# click on the desktop fails silently)
if [ -x /usr/bin/epiphany ] && [ -x /usr/bin/epiphany-browser ]; then
  if grep -q "WebBrowser=" /root/.config/xfce4/helpers.rc 2>/dev/null; then
    sed -i "s/^WebBrowser=.*/WebBrowser=epiphany-browser/" /root/.config/xfce4/helpers.rc 2>/dev/null
  else
    echo "WebBrowser=epiphany-browser" >> /root/.config/xfce4/helpers.rc 2>/dev/null
  fi
else
  if ! grep -q "WebBrowser=" /root/.config/xfce4/helpers.rc 2>/dev/null; then
    echo "WebBrowser=epiphany-browser" >> /root/.config/xfce4/helpers.rc 2>/dev/null
  fi
fi

vnc_up() {
  if command -v python3 >/dev/null 2>&1; then
    python3 -c "import socket,sys;sys.exit(0 if socket.socket().connect_ex(('127.0.0.1',$VNC_PORT))==0 else 1)"
  elif command -v nc >/dev/null 2>&1; then
    nc -z 127.0.0.1 "$VNC_PORT" >/dev/null 2>&1
  else
    return 0
  fi
}

XVNC=/usr/bin/Xvnc
if [ ! -e "$XVNC" ] && [ -e /usr/bin/Xtigervnc ]; then XVNC=/usr/bin/Xtigervnc; fi
LOCK=""
if [ -e /usr/local/lib/nm/libnmlock.so ]; then LOCK=/usr/local/lib/nm/libnmlock.so; fi

# The screen server writes its lock file with a hard link, and the phone
# forbids apps from creating hard links. proot hands this script a fake
# root id, which unlocks the server's -nolock switch; the helper library
# turns any remaining link() call into a rename() as a fall-back.
XATTEMPT=0
start_x() {
  OPT=""
  PRE=""
  if [ $XATTEMPT -eq 0 ] || [ $XATTEMPT -eq 3 ]; then OPT="-nolock"; fi
  if [ $XATTEMPT -eq 0 ] || [ $XATTEMPT -eq 1 ]; then PRE="$LOCK"; fi
  XATTEMPT=$((XATTEMPT + 1))
  if [ -n "$PRE" ]; then
    LD_PRELOAD="$PRE" "$XVNC" :0 $OPT -geometry "$RES" -depth 24 \
      -localhost yes -rfbport "$VNC_PORT" -SecurityTypes None -pn >/tmp/xvnc.log 2>&1 &
  else
    "$XVNC" :0 $OPT -geometry "$RES" -depth 24 \
      -localhost yes -rfbport "$VNC_PORT" -SecurityTypes None -pn >/tmp/xvnc.log 2>&1 &
  fi
}

log "starting the screen server ($RES)"
start_x
XVNC_PID=$!

i=0
while [ $i -lt 60 ]; do
  if vnc_up; then
    log "screen server is up"
    break
  fi
  if ! kill -0 $XVNC_PID 2>/dev/null; then
    if [ $XATTEMPT -ge 4 ]; then
      log "the screen server failed to start:"
      tail -n 20 /tmp/xvnc.log 2>/dev/null
      exit 1
    fi
    start_x
    XVNC_PID=$!
  fi
  i=$((i + 1))
  sleep 0.25
done

if ! vnc_up; then
  log "the screen server did not answer"
  tail -n 20 /tmp/xvnc.log 2>/dev/null
  exit 1
fi

if command -v dbus-launch >/dev/null 2>&1; then
  eval "$(dbus-launch --sh-syntax 2>/dev/null)" || true
  export DBUS_SESSION_BUS_ADDRESS DBUS_SESSION_BUS_PID 2>/dev/null
fi

log "starting the desktop"
xfce4-session >/tmp/xfce.log 2>&1 &

log "serving the view on port $WEB_PORT"
if command -v websockify >/dev/null 2>&1; then
  exec websockify --web /usr/local/share/nm/web "$WEB_PORT" localhost:$VNC_PORT
elif command -v python3 >/dev/null 2>&1; then
  exec python3 -m websockify --web /usr/local/share/nm/web "$WEB_PORT" localhost:$VNC_PORT
fi
log "the view server is missing from the pack"
exit 1
