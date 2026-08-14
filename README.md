# screen-xfer - transférer un fichier par l'écran

Sortir un fichier binaire d'un vieux PC qui n'a **ni réseau, ni USB, ni accès au disque** :
le vieux PC affiche le fichier sous forme de damiers noir et blanc en plein écran, on capture
chaque image (photo ou carte d'acquisition HDMI/VGA), et un décodeur reconstitue le fichier
octet par octet sur la machine récente.

Cas d'usage d'origine : une archive `.7z` de 325 Ko contenant un projet Java.

Deux programmes, aucune dépendance, pas de Maven ni Gradle :

| Fichier | Tourne sur | Rôle |
|---|---|---|
| `E.java` | le vieux PC | encodeur, 29 lignes, tapé à la main au clavier |
| `D.java` | la machine récente | décodeur, copié-collé, lisibilité prioritaire |

`E.java` n'utilise que le JDK standard (AWT/Swing, `java.util.zip.CRC32`) et reste compatible
JDK ancien (Java 5/6) : pas de lambdas, pas de `var`, pas de diamant, pas de
try-with-resources, pas de `Files.readAllBytes`, pas de generics.

---

## Marche à suivre

### 1. Taper l'encodeur sur le vieux PC

Ouvrir `E-a-taper.txt` (listing numéroté, généré par `./gen-listing.sh`) et recopier le contenu
dans un fichier nommé **exactement** `E.java`. Les numéros de ligne et le caractère `|` ne font
pas partie du code : le code commence après `| `.

Points d'attention à la frappe : la casse compte, les accolades et les points-virgules aussi.
Les codes clavier sont écrits en clair (`27` = Échap, `32` = Espace, `37` = flèche gauche,
`39` = flèche droite) pour raccourcir la saisie.

```
javac E.java
java E archive.7z 4
```

Le second argument est la taille de bloc en pixels (4 par défaut). Voir le tableau plus bas
pour la choisir.

L'encodeur affiche **deux lignes qu'il faut noter** :

```
grille 232 168   4861 octets/image   69 images
CRC32 source = 3f2a91be
```

- `232` et `168` sont les `cols` et `rows` à donner au décodeur ;
- `4861` est la charge utile par image ;
- `69` est le nombre de captures à faire ;
- le CRC32 sert à vérifier le fichier reconstitué à la fin.

Puis une fenêtre plein écran s'ouvre sur la première image.

### 2. Capturer les images

Navigation clavier :

| Touche | Effet |
|---|---|
| Espace ou flèche droite | image suivante |
| flèche gauche | image précédente |
| Échap | quitter |

Le numéro `image/total` s'affiche en gris clair sous le cadre. Il est volontairement trop clair
pour être vu par le seuillage du décodeur, mais assez lisible pour suivre où on en est.

Capturer chaque image dans un dossier. **Le nom des fichiers n'a aucune importance** : le
numéro de l'image est encodé dans l'image elle-même, donc l'ordre des photos ne compte pas et
une photo en double est simplement décodée deux fois.

### 3. Décoder sur la machine récente

```
javac D.java
java D ./captures 232 168 archive.7z
```

`232` et `168` sont les deux nombres affichés par `E`. Le décodeur **ne les devine pas** : c'est
délibéré. Mesurer l'épaisseur de la bordure sur une photo floue est trop fragile et fait
échouer tout le décodage au lieu d'une seule image.

Sortie, une ligne par capture :

```
IMG_0142.jpg -> image 1/69 OK
IMG_0143.jpg -> image 2/69 OK
IMG_0144.jpg -> ECHEC (CRC32 invalide)
```

S'il manque des images, le décodeur affiche leurs numéros **tels qu'ils s'affichent à l'écran**
et n'écrit rien :

```
Il manque 2 image(s) sur 69 :
  3, 41
Rien n'a ete ecrit. Refaire uniquement ces captures-la, puis relancer.
```

Il suffit alors de refaire ces photos-là et de relancer sur le même dossier.

Sinon, il écrit le fichier et affiche sa taille et son CRC32 :

```
69 images OK -> archive.7z
taille = 332800 octets
CRC32  = 3f2a91be   (doit egaler celui affiche par E)
```

**Comparer ce CRC32 à celui affiché par `E`.** S'ils sont égaux, le fichier est identique
octet pour octet.

---

## Conseils de prise de vue

- **Bien en face de l'écran**, appareil parallèle à la dalle. Une photo prise de biais déforme
  la grille : les cellules du bord tombent à côté de leur centre et le CRC saute.
- **Pas de flash, pas de reflet.** Éteindre les lampes qui se reflètent dans la dalle, fermer
  les rideaux derrière soi. Un reflet blanc au milieu du damier détruit les cellules noires
  qu'il recouvre.
- **L'écran doit remplir le cadre**, sans le déborder. Le décodeur cherche le rectangle noir
  extérieur : s'il est coupé, la géométrie est fausse. Garder une petite marge tout autour.
- **Caler l'appareil** (trépied, pile de livres, bord de table) et ne plus y toucher entre les
  images : on ne change que d'image, pas de cadrage. Le bougé est la première cause d'échec.
- **Désactiver le mode « embellissement » / « beauté » / « HDR intelligent »** du téléphone,
  ainsi que tout filtre. Ces traitements lissent les contours et effacent les petits blocs.
- **Désactiver l'autofocus continu** si possible, ou faire la mise au point une fois puis la
  verrouiller (appui long sur l'écran de l'appareil photo).
- Si le décodeur rejette beaucoup d'images : **augmenter la taille de bloc** (`java E fichier 6`).
  Il y aura plus d'images à photographier, mais chacune est beaucoup plus tolérante.
- Une **carte d'acquisition HDMI/VGA** enlève tout ce paragraphe : capture 1:1 en PNG, la taille
  de bloc 2 passe sans difficulté.

---

## Choisir la taille de bloc

Mesuré par la suite de tests, pour **325 Ko en 1024×768** :

| bloc | grille | octets/image | images | qualité de capture minimale |
|---:|---|---:|---:|---|
| 2 | 468×340 | 19 879 | **17** | photo nette (échoue dès une photo moyenne) |
| 3 | 310×225 | 8 707 | **39** | photo nette (échoue dès une photo moyenne) |
| 4 | 232×168 | 4 861 | **69** | photo moyenne |
| 6 | 153×110 | 2 092 | **160** | photo moyenne |

Ce que recouvrent les niveaux de qualité, tels qu'ils sont simulés dans les tests :

- **carte d'acquisition (PNG 1:1)** : capture parfaite, aucune dégradation ;
- **photo nette** : redimensionnement ×1,2, flou gaussien 3×3, gradient d'éclairage à 0,92,
  JPEG qualité 92 ;
- **photo correcte** : ×0,9, flou 3×3, éclairage 0,85, JPEG 80 ;
- **photo moyenne** : ×1,4, flou gaussien 5×5, éclairage 0,78, JPEG 70.

En pratique : **bloc 4 pour une photo au téléphone** (69 images, bon compromis), **bloc 2 si on
a une carte d'acquisition** (17 images seulement), **bloc 6 si les photos passent mal**.

Blocs 2 et 3 échouent au niveau « photo correcte » pour une raison mécanique : à ×0,9 une
cellule de 2 px n'occupe plus que 1,8 px dans la capture, le rayon d'échantillonnage tombe à 0
et un flou 3×3 mélange déjà la cellule avec ses voisines.

---

## Format

### Géométrie d'une image

Avec `M = 40` (marge) et `B` = taille de bloc en pixels :

```
cols = (largeurEcran - 2*M - 4*B) / B
rows = (hauteurEcran - 2*M - 4*B) / B
cap  = cols*rows/8 - 11        // octets utiles par image
n    = ceil(tailleFichier / cap)
```

Rendu :

1. fond blanc ;
2. rectangle **noir plein** en `(M, M)`, taille `cols*B + 4*B` par `rows*B + 4*B` : c'est le
   repère de cadrage du décodeur ;
3. rectangle **blanc** inséré de `B` : il reste une bordure noire d'épaisseur `B`, puis une
   zone de silence blanche d'épaisseur `B` ;
4. la grille de données commence en `(M + 2*B, M + 2*B)`, bloc noir = bit à 1, parcours ligne
   par ligne, bit `t = r*cols + c`, poids fort en premier ;
5. le numéro `image/total` en gris `RGB(200,200,200)` sous le cadre.

Si `cols*rows` n'est pas multiple de 8, les bits en trop sont ignorés.

### En-tête d'une image (11 octets)

Tampon de `cols*rows/8` octets :

| Offset | Taille | Contenu |
|---|---|---|
| 0 | 1 | `0xA5` (magie) |
| 1–2 | 2 | index de l'image, big-endian |
| 3–4 | 2 | nombre total d'images, big-endian |
| 5–6 | 2 | longueur de la charge utile, big-endian |
| 7 | `len` | charge utile |
| 7+len | 4 | CRC32 des octets `0` à `7+len-1`, big-endian |

Le reste du tampon est laissé à zéro.

La longueur est codée sur 2 octets, donc `cap` est plafonné à 65 535 octets par image. Ce
plafond n'est atteint qu'au-delà de ~2560×1440 avec un bloc de 2 ; en 1024×768 ou 1280×1024 il
ne joue jamais.

### Décodage

1. niveaux de gris ITU-R 601-2 : `l = (R*299 + G*587 + B*114) / 1000` ;
2. seuil global par la **méthode d'Otsu** ;
3. boîte englobante de tous les pixels `<= seuil` : c'est le rectangle noir extérieur ;
4. taille de cellule en flottant, `cw = (x1-x0+1) / (cols+4)` et `ch = (y1-y0+1) / (rows+4)`,
   ce qui absorbe automatiquement une capture à une autre échelle que l'original ;
5. origine des données en `(x0 + 2*cw, y0 + 2*ch)` ;
6. par cellule, moyenne de la luminance sur un carré central de rayon `(int)(cw*0.3)` et
   `(int)(ch*0.3)` — **le rayon peut valoir 0**, et c'est nécessaire : sinon on déborde sur les
   cellules voisines quand les blocs sont petits ;
7. vérification magie, bornes, puis CRC32.

**Aucune correction d'erreur.** Une image est soit parfaite, soit rejetée. Refaire une photo
coûte moins cher que récupérer une archive silencieusement corrompue.

---

## Tests

```
./run-tests.sh
```

Le script compile puis lance tout, en headless :

- **garde de saisie** : `E.java` doit rester sous 40 lignes et ne contenir aucune construction
  postérieure à Java 6 (le garde est lui-même vérifié sur un témoin non conforme, sinon il ne
  prouverait rien) ;
- **test 1 — aller-retour complet** : 325 Ko pseudo-aléatoires (graine fixe), toutes les images
  rendues dans des `BufferedImage` **par la méthode de dessin de `E` elle-même** (`E.r`, pas une
  réimplémentation), décodées par `D`, comparaison octet par octet. Blocs 2, 3, 4 et 6 en
  1024×768 ;
- **test 1b — témoin** : une seule cellule de données inversée doit faire rejeter l'image. Sans
  ce témoin, le test 1 resterait vert même si la vérification CRC était retirée ;
- **test 2 — capture dégradée** : redimensionnement, flou gaussien, gradient d'éclairage puis
  compression JPEG, aux quatre niveaux du tableau ci-dessus. Le niveau le plus dégradé qui passe
  encore est mesuré, pas supposé, et c'est lui qui alimente la colonne « qualité minimale » ;
- **test 3 — image manquante** : une image est supprimée du dossier ; le décodeur doit la
  signaler par son numéro et n'écrire aucun fichier. Témoin inverse dans la foulée : l'image
  remise, le même dossier décode complètement.

Le script se termine par le tableau récapitulatif et un code de sortie non nul si un test échoue.

### Aller-retour réel sur écran

```
./e2e-xvfb.sh 4 332800
```

Les tests ci-dessus rendent les images en mémoire. Celui-ci est le seul qui exerce vraiment
`main()`, la fenêtre plein écran et la navigation clavier : il lance `E` dans un serveur X
jetable (`xvfb-run`, 1024×768), prend une **vraie copie d'écran** par image via `import`, avance
avec `xdotool key space`, puis décode le dossier de captures et compare avec `cmp`.

Prérequis : `xvfb-run`, `xdotool`, `import` (ImageMagick). Les deux arguments sont la taille de
bloc et la taille du fichier de test.

Mesure du 14/08/2026 sur le cas réel (325 Ko, bloc 4) : 69 captures, fichier reconstitué
identique octet par octet, `CRC32 = d78a74c0` des deux côtés, 18 s au total.

## Régénérer le listing de saisie

```
./gen-listing.sh
```

Après toute modification de `E.java`.
