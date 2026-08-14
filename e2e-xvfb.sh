#!/bin/bash
# Aller-retour REEL : E s'affiche vraiment dans un serveur X (Xvfb 1024x768), chaque image est
# capturee par une vraie copie d'ecran, D reconstitue le fichier, on compare avec cmp.
#
# C'est le seul test qui exerce main(), la fenetre plein ecran et la navigation clavier de E.
# Prerequis : xvfb-run, xdotool, import (ImageMagick).
#
# Usage : ./e2e-xvfb.sh [tailleBloc] [octets]
set -e
cd "$(dirname "$0")"

# Re-lancement sous un serveur X jetable, numero de display choisi automatiquement (-a).
if [ -z "$XFER_E2E_INNER" ]; then
  for BIN in xvfb-run xdotool import; do
    command -v "$BIN" >/dev/null || { echo "manque : $BIN"; exit 2; }
  done
  exec xvfb-run -a -s "-screen 0 1024x768x24" env XFER_E2E_INNER=1 "$0" "$@"
fi

JAVAC="${JAVAC:-javac}"
JAVA="${JAVA:-java}"
if ! command -v "$JAVAC" >/dev/null 2>&1 && [ -x "$HOME/.sdkman/candidates/java/current/bin/javac" ]; then
  JAVAC="$HOME/.sdkman/candidates/java/current/bin/javac"
  JAVA="$HOME/.sdkman/candidates/java/current/bin/java"
fi

BLOCK="${1:-6}"
BYTES="${2:-20480}"
WORK=$(mktemp -d)
EPID=""
trap '[ -n "$EPID" ] && kill $EPID 2>/dev/null; rm -rf "$WORK"' EXIT

"$JAVAC" -nowarn -d . E.java D.java
head -c "$BYTES" /dev/urandom > "$WORK/source.bin"

"$JAVA" E "$WORK/source.bin" "$BLOCK" > "$WORK/e.out" 2>&1 &
EPID=$!
sleep 4

COLS=$(awk '/^grille/{print $2}' "$WORK/e.out")
ROWS=$(awk '/^grille/{print $3}' "$WORK/e.out")
N=$(awk '/^grille/{print $6}' "$WORK/e.out")
SRC_CRC=$(awk '/^CRC32 source/{print $4}' "$WORK/e.out")
[ -n "$N" ] || { echo "E n'a rien affiche :"; cat "$WORK/e.out"; exit 1; }
echo "E : grille ${COLS}x${ROWS}, $N images, CRC32 source = $SRC_CRC"

mkdir -p "$WORK/captures"
PREV=""
for i in $(seq 1 "$N"); do
  # On ne capture pas a l'aveugle apres un delai fixe : on attend que l'ecran ait
  # reellement change par rapport a la capture precedente, sinon on photographie deux
  # fois la meme image et on en perd une.
  for _ in $(seq 1 60); do
    import -window root "$WORK/shot.png"
    HASH=$(md5sum < "$WORK/shot.png")
    [ "$HASH" != "$PREV" ] && break
    sleep 0.1
  done
  [ "$HASH" != "$PREV" ] || { echo "[ECHEC] l'ecran n'a pas change avant l'image $i"; exit 1; }
  PREV="$HASH"
  mv "$WORK/shot.png" "$WORK/captures/$(printf 'cap-%03d' "$i").png"
  xdotool key --clearmodifiers space
done
echo "$N captures d'ecran reelles prises"

"$JAVA" D "$WORK/captures" "$COLS" "$ROWS" "$WORK/out.bin" | tail -4
OUT_CRC=$("$JAVA" D "$WORK/captures" "$COLS" "$ROWS" "$WORK/out.bin" | awk '/^CRC32/{print $3}')

if ! cmp -s "$WORK/source.bin" "$WORK/out.bin"; then
  echo "[ECHEC]  le fichier reconstitue differe de la source"
  exit 1
fi
if [ "$OUT_CRC" != "$SRC_CRC" ]; then
  echo "[ECHEC]  CRC32 different : E=$SRC_CRC D=$OUT_CRC"
  exit 1
fi
echo "[OK]     fichier reconstitue identique octet par octet, CRC32 $OUT_CRC ($BYTES octets, bloc $BLOCK)"
