# Vidéo Game Boy Camera : mélange temporel à cadence fixe

## Objectif et limites

Produire une vidéo à 15 ou 24 images par seconde à partir de captures plus
lentes et irrégulières, par exemple avec une exposition de 200 ms. La cadence
réelle dépend également du temps de lecture, du transfert USB/série ou BLE et
des traitements. Une exposition de 200 ms ne garantit pas 5 captures/s.

Le mélange crée des images intermédiaires, **pas de nouvelles informations sur
le mouvement**. Un objet en déplacement peut apparaître en double ou laisser
des traînées. La longue exposition ajoute déjà son propre flou. Une vidéo
encodée à 24 fps n'a donc pas la résolution temporelle d'une caméra capturant
réellement à 24 fps.

Ce document est une proposition à adapter à la version locale de l'application.
Sur la branche distante `main` examinée, `GBxCartCommands.LiveCameraAsyncTask`
capture puis décode et publie chaque image dans la même boucle ; elle comporte
aussi un `delay(50)`. La trame brute est composée de 16 × 14 tuiles Game Boy
de 8 × 8 pixels, soit 3 584 octets en 2 bpp. `ImageCodec.decodeWithPalette`
crée des bitmaps de tuiles ; ce chemin n'est pas nécessaire pour le mélange
ci-dessous. Ces détails peuvent différer dans une version locale plus avancée.

## Architecture

```text
Capture indépendante                 Rendu / encodage indépendant
cartouche -> lecture -> décodage  -> historique borné horodaté
                                      -> échantillonnage à 15/24 fps
                                      -> mélange -> palette -> encodeur
```

- Le thread de capture possède le port et ne doit pas attendre chaque image
  encodée. Il publie une trame complète et son horodatage après la lecture.
- Le thread vidéo utilise des échéances et des timestamps de présentation
  calculés depuis une origine fixe, indépendamment des arrivées.
- Un historique borné absorbe une partie du jitter sans accumulation infinie
  de mémoire. À capacité atteinte, l'exemple écrase la plus ancienne trame :
  compter ces écrasements pour détecter un historique trop petit.
- Ne pas exécuter la capture ou l'encodage sur le thread principal Android.
  Pour l'aperçu, remettre l'image au thread UI sans lui faire partager un
  tampon que le thread vidéo peut modifier pendant son affichage.

### Horodatage et retard

Utiliser une horloge monotone commune, par exemple
`SystemClock.elapsedRealtimeNanos()`, jamais l'heure civile. Pour une vidéo
démarrant à `startNs` et la sortie numéro `n` :

```text
offsetNs   = n × 1_000_000_000 / fps
deadlineNs = startNs + offsetNs
targetNs   = deadlineNs - delayNs
PTS_us     = offsetNs / 1_000
```

Le retard volontaire `delayNs` permet à la capture suivante d'arriver avant
de calculer le fondu. Essayer par exemple 300 ms, puis mesurer l'intervalle
entre captures et le jitter ; cette valeur n'est pas une garantie. Au démarrage,
les instants antérieurs à la première capture affichent cette première image.

Le plus simple est d'horodater la fin de réception. Il s'agit alors d'un
**horodatage de disponibilité**, pas du milieu réel de l'exposition. Si le
temps de transfert varie beaucoup, mesurer si possible le déclenchement et
la fin d'exposition au plus près du matériel et estimer le milieu de
l'exposition. Les horodatages publiés doivent rester strictement croissants ;
la latence et la taille de l'historique doivent alors aussi couvrir le délai
entre exposition et disponibilité. Ne pas déduire systématiquement le milieu
de l'exposition en retranchant la moitié de sa durée à la fin de réception.

## Algorithme

Pour chaque instant `targetNs`, chercher les captures `A` et `B` telles que
`tA <= targetNs <= tB`, puis calculer :

```text
alpha = (targetNs - tA) / (tB - tA)
pixel = (1 - alpha) × pixelA + alpha × pixelB
```

Avant la première capture disponible ou après la dernière, utiliser la capture
la plus proche. Si `B` arrive trop tard, on conserve donc temporairement `A` :
il est impossible d'interpoler vers une image inconnue. Si l'intervalle entre
`A` et `B` dépasse un seuil, l'exemple évite un fondu très long et conserve
`A` jusqu'à `B`. Un historique trop petit peut également supprimer la capture
nécessaire : ajuster capacité et retard à partir des mesures.

Mélanger des **luminances 0–255** plutôt que réarrondir immédiatement à 0–3 :
cela conserve les niveaux intermédiaires du fondu. La palette peut être
appliquée ensuite avec une LUT de 256 couleurs interpolée entre les quatre
couleurs. Pour une palette strictement limitée à quatre couleurs, quantifier
après le mélange, au prix de transitions moins douces. On peut aussi mélanger
les composantes RGB après palette ; le résultat peut être différent, notamment
pour une palette colorée ou non linéaire. Les calculs en RGB codé sont une
approximation visuelle ; un mélange en lumière linéaire est plus fidèle mais
demande une conversion supplémentaire, idéalement par LUT.

## Exemple Java : historique et mélange

Cet exemple autonome utilise un seul producteur et un seul consommateur.
La capture décode dans un tampon privé, puis copie dans un historique protégé
par verrou. Le rendu conserve le verrou pendant le mélange pour éviter
l'écrasement concurrent des trames. Il n'alloue ni bitmap ni tableau à chaque
image ; le transfert et l'encodeur existants peuvent néanmoins allouer.

```java
import java.util.concurrent.CountDownLatch;

public final class TemporalFrames {
    public static final int WIDTH = 128;
    public static final int HEIGHT = 112;
    private static final int PIXELS = WIDTH * HEIGHT;
    private static final int FRAME_BYTES = 16 * 14 * 16;
    private static final int CAPACITY = 16;

    // Un seul thread de capture utilise scratch.
    private final byte[] scratch = new byte[PIXELS];
    private final byte[][] frames = new byte[CAPACITY][PIXELS];
    private final long[] timesNs = new long[CAPACITY];
    private final CountDownLatch firstFrame = new CountDownLatch(1);
    private final long maxBlendGapNs;
    private int head;
    private int count;

    public TemporalFrames(long maxBlendGapNs) {
        if (maxBlendGapNs <= 0) throw new IllegalArgumentException("maxBlendGapNs");
        this.maxBlendGapNs = maxBlendGapNs;
    }

    // Appelé uniquement par le thread capture.
    public void publish(byte[] tiles, long timestampNs) {
        if (tiles.length != FRAME_BYTES) throw new IllegalArgumentException("frame size");
        decodeLuma(tiles, scratch);
        synchronized (this) {
            if (count > 0) {
                int last = (head + count - 1) % CAPACITY;
                if (timestampNs <= timesNs[last]) {
                    throw new IllegalArgumentException("non-monotonic timestamp");
                }
            }
            int slot;
            if (count == CAPACITY) {
                slot = head;
                head = (head + 1) % CAPACITY;
            } else {
                slot = (head + count) % CAPACITY;
                count++;
            }
            System.arraycopy(scratch, 0, frames[slot], 0, PIXELS);
            timesNs[slot] = timestampNs;
        }
        firstFrame.countDown();
    }

    public void awaitFirstFrame() throws InterruptedException {
        firstFrame.await();
    }

    // Appelé par le thread vidéo avec un tableau de sortie réutilisable.
    public synchronized void render(long targetNs, int[] out) {
        if (out.length != PIXELS) throw new IllegalArgumentException("output size");
        if (count == 0) throw new IllegalStateException("no captured frame");

        int a = head;
        int b = head;
        int last = (head + count - 1) % CAPACITY;
        if (targetNs >= timesNs[last]) {
            a = b = last;
        } else if (targetNs > timesNs[head]) {
            for (int i = 1; i < count; i++) {
                b = (head + i) % CAPACITY;
                if (timesNs[b] >= targetNs) break;
                a = b;
            }
        }

        int weight = 0; // 0..256
        if (a != b) {
            long gap = timesNs[b] - timesNs[a];
            if (gap <= maxBlendGapNs) {
                weight = (int) ((targetNs - timesNs[a]) * 256L / gap);
            } else {
                weight = targetNs == timesNs[b] ? 256 : 0;
            }
        }
        byte[] left = frames[a];
        byte[] right = frames[b];
        for (int i = 0; i < PIXELS; i++) {
            int luma = (((left[i] & 0xff) * (256 - weight)
                    + (right[i] & 0xff) * weight + 128) >> 8);
            out[i] = 0xff000000 | (luma << 16) | (luma << 8) | luma;
        }
    }

    private static void decodeLuma(byte[] tiles, byte[] out) {
        for (int ty = 0; ty < 14; ty++) {
            for (int tx = 0; tx < 16; tx++) {
                int tile = (ty * 16 + tx) * 16;
                for (int y = 0; y < 8; y++) {
                    int low = tiles[tile + y * 2] & 0xff;
                    int high = tiles[tile + y * 2 + 1] & 0xff;
                    int dst = (ty * 8 + y) * WIDTH + tx * 8;
                    for (int x = 0; x < 8; x++) {
                        int bit = 7 - x;
                        int index = ((low >> bit) & 1)
                                | (((high >> bit) & 1) << 1);
                        // EVEN_DIST_PALETTE : index 0 blanc, index 3 noir.
                        out[dst + x] = (byte) (255 - 85 * index);
                    }
                }
            }
        }
    }
}
```

Avec 16 entrées, l'historique de luminance occupe environ 224 Kio, plus le
tampon de décodage et le tableau ARGB. Les 14 336 pixels sont mélangés avec
des entiers ; mesurer le temps sous verrou sur les appareils visés avant de
complexifier la gestion des tampons.

Dans la boucle de capture, à adapter aux noms et au transport existants :

```java
byte[] frame = captureLiveCameraFrame(port, context, settings);
long receivedNs = android.os.SystemClock.elapsedRealtimeNanos();
temporalFrames.publish(frame, receivedNs);
```

Conserver séparément les réglages automatiques et la publication d'état déjà
nécessaires. Le `delay(50)` de la branche distante ajoute une pause à chaque
capture : avant de le retirer, vérifier pourquoi il existe et si le matériel
et le transport tolèrent une capture immédiate.

## Exemple : boucle vidéo

Cet extrait illustre l'ordonnancement ; `FrameSink` est **un adaptateur à
implémenter**, pas un encodeur complet. Il consomme les pixels avant son
retour et ne conserve pas le tableau. La boucle doit être lancée sur un thread
de travail ; interrompre ce thread à l'arrêt, y compris si aucune première
capture n'est arrivée.

```java
interface FrameSink {
    void write(int[] argb, long presentationTimeUs) throws Exception;
}

static void encodeLoop(TemporalFrames frames, FrameSink sink, int fps,
                       long delayNs, java.util.concurrent.atomic.AtomicBoolean running)
        throws Exception {
    if (fps <= 0 || delayNs < 0) throw new IllegalArgumentException();

    frames.awaitFirstFrame();
    int[] pixels = new int[TemporalFrames.WIDTH * TemporalFrames.HEIGHT];
    long startNs = android.os.SystemClock.elapsedRealtimeNanos();

    for (long n = 0; running.get(); n++) {
        long offsetNs = n * 1_000_000_000L / fps;
        long deadlineNs = startNs + offsetNs;
        while (running.get()) {
            if (Thread.interrupted()) throw new InterruptedException();
            long remaining = deadlineNs - android.os.SystemClock.elapsedRealtimeNanos();
            if (remaining <= 0) break;
            java.util.concurrent.locks.LockSupport.parkNanos(remaining);
        }
        if (!running.get()) break;
        frames.render(deadlineNs - delayNs, pixels);
        sink.write(pixels, offsetNs / 1_000L);
    }
}
```

Pour `MediaCodec`, convertir les pixels dans un format et une disposition
acceptés par le codec, puis utiliser le PTS calculé lors de la soumission.
Avec une surface EGL, utiliser `eglPresentationTimeANDROID` avant l'échange
de surface. Gérer également la négociation du format, le drainage du codec,
la fin de flux, le muxer et la fermeture du fichier. Ne pas supposer qu'un
codec accepte directement ARGB ou 128 × 112 sans vérifier ses capacités.

Si l'encodage prend du retard, cette boucle tente de rattraper les échéances
sans sauter de PTS. Si la surcharge persiste, signaler l'erreur et arrêter
proprement, ou enregistrer les captures pour un export hors ligne : une
file illimitée ne résout pas le problème. Propager les erreurs de capture et
d'encodage à l'interface et annuler l'autre thread ; ne pas laisser l'attente
de la première capture bloquée après une erreur.

## Autres modes et validation lors de l'intégration

- **Fenêtre glissante** : moyenne pondérée de plusieurs captures antérieures,
  éventuellement avec des poids décroissants et un intervalle maximum. Elle
  réduit le bruit mais augmente le flou et les traînées ; elle ne prédit pas
  le mouvement futur. Une moyenne exponentielle est peu coûteuse, mais sa
  constante de temps doit tenir compte des intervalles de capture irréguliers.
- **Export hors ligne** : enregistrer les captures brutes et leurs timestamps,
  puis interpoler entre captures connues à cadence fixe. Définir explicitement
  le début et la fin de la vidéo ; conserver ou rogner les extrémités. Ce mode
  évite de sacrifier la fidélité pour respecter une échéance temps réel, mais
  nécessite du stockage et un passage d'encodage supplémentaire.
- **Contrôles** : comparer le décodage au rendu `ImageCodec` pour les quatre
  indices et les bords de tuiles ; vérifier les valeurs aux deux extrémités et
  à mi-fondu, les arrivées irrégulières, les trous longs, le débordement de
  l'historique et l'arrêt avant la première image. Vérifier aussi les PTS et
  la durée du fichier produit à 15 et 24 fps, puis observer latence, charge et
  traînées sur téléphone avec le matériel réel.
