#!/bin/sh
# nm-network v1 - connection panel for the NativeMorph machine

BOLD="\033[1m"
DIM="\033[2m"
GREEN="\033[32m"
RED="\033[31m"
YELLOW="\033[33m"
CYAN="\033[36m"
OFF="\033[0m"

RESOLV=/etc/resolv.conf
PHONE_PRESET=/etc/resolv.conf.nm-phone

hr() { printf "${DIM}------------------------------------------------------------${OFF}\n"; }

show_dns() {
    printf "${BOLD}Name servers in use:${OFF}\n"
    grep -v "^#" "$RESOLV" 2>/dev/null | grep -v "^$" || echo "(none)"
}

dns_ok() {
    getent hosts deb.debian.org >/dev/null 2>&1
}

net_ok() {
    ping -c1 -W3 8.8.8.8 >/dev/null 2>&1
}

show_status() {
    printf "\n"
    hr
    printf "${BOLD}  Connection check${OFF}\n"
    hr
    printf "Internet (raw ip)   : "
    if net_ok; then printf "${GREEN}reachable${OFF}\n"; else printf "${RED}unreachable${OFF}\n"; fi
    printf "Name lookup (DNS)   : "
    if dns_ok; then printf "${GREEN}working${OFF}\n"; else printf "${RED}broken${OFF}\n"; fi
    printf "Download speed      : "
    SPEED=$(curl -m 12 -o /dev/null -s -w '%{speed_download}' \
        http://deb.debian.org/debian/dists/bookworm/Release 2>/dev/null)
    case "$SPEED" in
        ""|0) printf "${YELLOW}no answer (offline or blocked)${OFF}\n" ;;
        *)
            KBS=$(awk -v s="$SPEED" 'BEGIN{printf "%.0f", s/1024}')
            printf "${GREEN}${KBS} KB/s${OFF}\n"
            ;;
    esac
    printf "\n"
    show_dns
    printf "\n"
    printf "${DIM}interfaces:${OFF}\n"
    ip -4 -brief addr 2>/dev/null | sed 's/^/  /' || true
    hr
}

set_dns() {
    DESC="$1"; shift
    if [ "$1" = "phone" ]; then
        if [ -f "$PHONE_PRESET" ]; then
            cp "$PHONE_PRESET" "$RESOLV" 2>/dev/null
        else
            printf "${YELLOW}no phone preset on disk, using public servers${OFF}\n"
            printf 'nameserver 8.8.8.8\nnameserver 1.1.1.1\n' > "$RESOLV" 2>/dev/null
        fi
    else
        : > "$RESOLV" 2>/dev/null
        for ip in "$@"; do
            echo "nameserver $ip" >> "$RESOLV" 2>/dev/null
        done
    fi
    printf "DNS set to ${BOLD}%s${OFF}\n" "$DESC"
    printf "testing name lookup... "
    sleep 1
    if dns_ok; then printf "${GREEN}working${OFF}\n"; else printf "${RED}still broken${OFF}\n"; fi
}

dns_menu() {
    printf "\n${BOLD}  Switch DNS${OFF}\n"
    hr
    printf "  1) Phone servers (recommended)\n"
    printf "  2) Google     (8.8.8.8 / 8.8.4.4)\n"
    printf "  3) Cloudflare (1.1.1.1 / 1.0.0.1)\n"
    printf "  4) AdGuard    (94.140.14.14 / 94.140.15.15)\n"
    printf "  5) Custom, type the addresses yourself\n"
    printf "  0) Back\n"
    printf "choice: "
    read -r CHOICE
    case "$CHOICE" in
        1) set_dns "phone servers" phone ;;
        2) set_dns "Google" 8.8.8.8 8.8.4.4 ;;
        3) set_dns "Cloudflare" 1.1.1.1 1.0.0.1 ;;
        4) set_dns "AdGuard" 94.140.14.14 94.140.15.15 ;;
        5)
            printf "addresses separated by spaces: "
            read -r IPS
            if [ -n "$IPS" ]; then
                # shellcheck disable=SC2086
                set_dns "custom" $IPS
            fi
            ;;
        *) ;;
    esac
}

while true; do
    printf "\n"
    hr
    printf "${BOLD}${CYAN}  Network & Internet${OFF}\n"
    hr
    printf "  1) Check the connection\n"
    printf "  2) Switch DNS servers\n"
    printf "  3) Show the current name servers\n"
    printf "  q) Quit\n"
    printf "choice: "
    read -r ANSWER
    case "$ANSWER" in
        1) show_status ;;
        2) dns_menu ;;
        3) printf "\n"; show_dns; printf "\n" ;;
        q|Q|*) break ;;
    esac
done
clear 2>/dev/null
exit 0
