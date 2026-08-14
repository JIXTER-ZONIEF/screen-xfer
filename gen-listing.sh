#!/bin/sh
# Regenere E-a-taper.txt : le listing de E.java avec les lignes numerotees,
# pour la saisie manuelle au clavier sur le vieux PC.
set -e
cd "$(dirname "$0")"
{
  printf 'E.java - listing a taper a la main\n'
  printf '%s lignes, %s caracteres\n' "$(wc -l < E.java)" "$(wc -c < E.java)"
  printf 'Les numeros et le caractere | ne font PAS partie du code.\n'
  printf 'Le code commence apres "| ". Respecter la casse et les espaces.\n\n'
  awk '{printf "%2d| %s\n", NR, $0}' E.java
} > E-a-taper.txt
echo "E-a-taper.txt regenere ($(wc -l < E-a-taper.txt) lignes)"
