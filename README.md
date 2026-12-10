# CapyBrush

Tooth-brushing helper for Íris: 2:00 brushing (9 steps of 13 s) + 0:30 rinse, each with a song and a
fireworks / flowers / leaves finale. Android 4.4+ (minSdk 19).

Build: push to GitHub (Actions builds the APK and publishes it under Releases), or open this folder in Android Studio (Gradle JDK = the JetBrains Runtime 21 that ships with it).

## The capybara
The pictures are in `app/src/main/res/drawable-nodpi/`:

| file | used for |
|------|----------|
| `capy_p0.png` | brush in front (Frente, Baixo, Cima), start screen, celebration |
| `capy_p1.png` | brush on the left (Esquerda) |
| `capy_p2.png` | brush on the right (Direita) |
| `capy_rinse.png` | rinsing: no brush, closed mouth |
| `capy_paw.png`, `capy_cup.png` | the fist and the strawberry cup drawn over `capy_rinse.png` |

The app moves them by warping (breathing, brush scrubbing, cheeks puffing, jumping), so the pictures
must stay 303 : 508 in shape. `app/src/main/res/raw/capy_masks.bin` tells the warp where the capybara
is (so the wall behind stays still); it has to be regenerated if the drawing changes a lot.

## Text, timing, voice
* All texts are at the top of `ScenePanel.java` (Portuguese).
* `SWAP_LEFT_RIGHT` swaps Esquerda / Direita if the brush feels mirrored.
* Voice: the phone's Portuguese text-to-speech, high pitch. To use a recording, save it as
  `app/src/main/res/raw/muito_bem_iris.mp3` (or .ogg / .wav).
* A grown-up can stop at any time by long-pressing the small × in the top-right corner.
