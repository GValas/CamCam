#!/usr/bin/env bash
# Génère un certificat HTTPS auto-signé pour le serveur Vite (dev/preview), afin qu'un accès
# par IP LAN (ex. https://192.168.1.45:5173) soit un *contexte sécurisé* — requis par
# getUserMedia (caméra) et WebGPU. localhost l'a gratuitement, une IP en http:// non.
#
#   bash tools/gen-dev-cert.sh [IP_LAN]   # défaut : 192.168.1.45
#
# Sortie : web/certs/{dev-key.pem,dev-cert.pem} (ignorés par git). vite.config.ts les charge
# automatiquement s'ils existent. Sur le téléphone : accepter l'avertissement de certificat.
set -euo pipefail

IP="${1:-192.168.1.45}"
DIR="$(cd "$(dirname "$0")/.." && pwd)/certs"
mkdir -p "$DIR"

openssl req -x509 -newkey rsa:2048 -nodes \
  -keyout "$DIR/dev-key.pem" -out "$DIR/dev-cert.pem" -days 825 \
  -subj "/CN=camcam-dev" \
  -addext "subjectAltName=IP:${IP},IP:127.0.0.1,DNS:localhost"

echo "OK → $DIR/dev-cert.pem (SAN: IP ${IP}, 127.0.0.1, localhost)"
