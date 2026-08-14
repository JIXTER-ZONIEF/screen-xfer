#!/bin/sh
# Compile et lance toute la suite de tests, en headless.
set -e
cd "$(dirname "$0")"

JAVAC="${JAVAC:-javac}"
JAVA="${JAVA:-java}"
if ! command -v "$JAVAC" >/dev/null 2>&1 && [ -x "$HOME/.sdkman/candidates/java/current/bin/javac" ]; then
  JAVAC="$HOME/.sdkman/candidates/java/current/bin/javac"
  JAVA="$HOME/.sdkman/candidates/java/current/bin/java"
fi

echo "=== Garde : E.java doit rester tapable a la main sur un vieux JDK"
LINES=$(wc -l < E.java)
echo "  E.java : $LINES lignes"
[ "$LINES" -le 40 ] || { echo "  [ECHEC] E.java depasse 40 lignes"; exit 1; }
MOTIFS='\->|\bvar\b|<>|try *\(|Files\.|@Override|::|List<|ArrayList'
if grep -nE "$MOTIFS" E.java; then
  echo "  [ECHEC] E.java utilise une construction indisponible en Java 5/6"
  exit 1
fi
# Temoin : le garde ci-dessus doit rejeter un fichier volontairement non conforme.
TEMOIN=$(mktemp)
printf 'x -> y; var z; new ArrayList<>();\n' > "$TEMOIN"
if grep -qE "$MOTIFS" "$TEMOIN"; then
  echo "  [OK]     aucune construction post-Java 6 dans E.java (garde verifiee sur un temoin)"
else
  echo "  [ECHEC] le garde de syntaxe ne detecte rien, il ne prouve donc rien"
  rm -f "$TEMOIN"; exit 1
fi
rm -f "$TEMOIN"
echo

rm -f ./*.class
"$JAVAC" -nowarn -d . E.java D.java T.java
"$JAVA" -Djava.awt.headless=true T
