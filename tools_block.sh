[ "$1" = backup ] || exit 0
# the main database is "down": nothing from here reaches it
for i in 1 2 3; do for a in $(getent ahostsv4 images.launchbox-app.com | cut -d' ' -f1 | sort -u); do sudo iptables -I OUTPUT -d ${a%.*}.0/24 -j REJECT; echo blocked $a; done; done
curl -m 5 -sS -o /dev/null -w '%{http_code}\n' https://images.launchbox-app.com/ || true
