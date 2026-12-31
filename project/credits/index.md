# Credits

The MIT license in the project root covers the cockpit.

Pollen Robotics publishes the following materials under Apache 2.0.

* [MicroDuck](https://github.com/pollen-robotics/microduck/tree/7cc399920d6ac7b4d7daa6f3f00a0afbb51d0f01), license in `microduck.txt`. The unmodified JSON and WAV files in `app/emotions` come from `robotd/emotions`. The WAVs in `app/sounds` are rendered by `scripts/bake_sounds.py` using the [original voice synthesizer](https://github.com/pollen-robotics/microduck/tree/7cc3999/sounds/src) with a fixed preview seed. The simulator adapts the neutral pose and joint order from `duck-control/src/model.rs` and `duck-ipc-proto`.

## The shape of the duck

Some files are adapted from the mesh files in [MicroDuck RL](https://github.com/pollen-robotics/microduck_rl), copyright Pollen Robotics. Pollen licenses its hardware design files under [Creative Commons Attribution-NonCommercial-ShareAlike 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/), see its [LICENSE-MODELS.md](https://github.com/pollen-robotics/microduck_rl/blob/5cb94acc14fdaeca0e0e2b20e076b18761db0aaf/LICENSE-MODELS.md). These files are shared under the same license. **Do not use them commercially.**

* `frontend/public/duck.bin`, from [revision 1e79c29](https://github.com/pollen-robotics/microduck_rl/tree/1e79c29c97d8b38aee9eefde77a545860ba7658e). `scripts/bake_model.py` welds, quantizes and shades the meshes and omits hidden electronics. `frontend/tools/optimize-model.mjs` simplifies the result at build time. The viewer recolors parts and articulates the jaw.
* The 8-bit logo and icon: `docs/media/quack.svg`, `docs/media/quack-icon.svg`, `frontend/src/quack.svg`, `frontend/public/favicon.svg` and the app icons `frontend/public/app-icon-*.png`. `scripts/logo.py` draws them from pixel maps traced over a render of `duck.bin`.
* The duck's pictures and loops in `docs/media/story/` and the social card `docs/media/social-preview.png`, drawn from `duck.bin` by `frontend/tools/portraits.mjs`.
* The iPhone app: `ios/Quack/duck.bin`, a copy of the file above, the pixel duck in `ios/Shared/Theme/PixelDuck.swift`, and the app icons `ios/Quack/AppIcon.icon`, `ios/QuackWatch/AppIcon.icon` and `ios/AppStore/icon/`, which are drawn from it.
* The Android app: the same `duck.bin`, which its build copies into both apps, the pixel duck in `android/look/src/main/kotlin/technology/tiny/quack/look/PixelDuck.kt`, and the app icons, which `android/scripts/icon.py` draws from it.
* `app/physics/duck.xml`, from [revision 5cb94ac](https://github.com/pollen-robotics/microduck_rl/tree/5cb94acc14fdaeca0e0e2b20e076b18761db0aaf). `scripts/bake_physics.py` replaces each collision mesh by its convex hull and leaves out everything that is only visual. The robot description around the shapes is Apache 2.0, license in `microduck_rl.txt`.

## Servo measurements

`app/physics/servos.json` holds the XL330 friction and motor parameters from [BAM](https://github.com/Rhoban/bam/tree/7aa9bb8c2d6d926fb60972e3de121893a3d7d6ec) by Rhoban, files `bam/params/xl330/m6.json` and `bam/params/xl330m288t-MG/m6.json`, under Apache 2.0. `app/rehearse.py` implements the same friction model.

## Preview clips

The animated previews and their still frames in `docs/media/policies/` are shortened from the replay videos in [cagataydev's MicroDuck repositories](https://huggingface.co/collections/cagataydev/microduck) on Hugging Face. They show the duck's 3D shape, so the non-commercial terms above apply to them too.

The documentation site plays its scenes (`docs/media/scenes/`, recorded by `frontend/tools/scenes.mjs`) in a copy of `duck.bin` that `make docs` puts in `docs/assets/motion/`, and its clips (`docs/media/clips/`, filmed by `frontend/tools/clips.mjs`) show the dashboard drawing it. Both show the duck's 3D shape, so the non-commercial terms above apply to them as well. So do the pictures and films of the apps: `docs/screens/ios-*.png`, `docs/screens/android-*.png`, `docs/media/clips/ios-*`, `docs/media/ios-*.webp` and `docs/media/android-*.webp`.

## Downloaded at run time

Policies found under **Find moves** are not part of this project. Each belongs to its publisher, and the dialog links to its page.

## Recognising things

The dashboard recognises people, animals and everyday things in a duck's camera frames with [YOLOX](https://github.com/Megvii-BaseDetection/YOLOX) by Megvii, under Apache 2.0, license in `yolox.txt`. The image build downloads the unmodified `yolox_s.onnx` weights from its [0.1.1rc0 release](https://github.com/Megvii-BaseDetection/YOLOX/releases/tag/0.1.1rc0) and checks their SHA-256. `app/detector.py` reimplements its preprocessing and box decoding.

Whoever chooses Locate Anything instead downloads [LocateAnything-3B](https://huggingface.co/nvidia/LocateAnything-3B/tree/c32291ca5e996f5a7a485845b4f57a233936bba0) by NVIDIA with `locate/fetch.sh`. Its [license](https://huggingface.co/nvidia/LocateAnything-3B/blob/c32291ca5e996f5a7a485845b4f57a233936bba0/LICENSE) allows research and evaluation only. **Do not use it commercially.** Neither the model nor its code is part of this project. The loop in `locate/engine.py` is made after [LocateAnything-3B-batch](https://github.com/liuwang97/LocateAnything-3B-batch), copyright 2026 Akira, under the MIT license in `locateanything-batch.txt`.

## Fonts

The frontend bundles Inter and JetBrains Mono via Fontsource, and the documentation site serves the same files. Their SIL Open Font Licenses are included here.

## The Android app

`Quack.apk` and `Quack-watch.apk` contain these, unmodified, as Gradle fetched them:

| What | By | License |
| --- | --- | --- |
| [Android Jetpack](https://github.com/androidx/androidx), such as Compose, CameraX, Media3, Glance and WorkManager, and on the watch Wear Compose, Tiles and ProtoLayout | The Android Open Source Project | Apache 2.0, `apache-2.0.txt` |
| [Kotlin](https://github.com/JetBrains/kotlin) with [coroutines](https://github.com/Kotlin/kotlinx.coroutines) and [serialization](https://github.com/Kotlin/kotlinx.serialization) | JetBrains | Apache 2.0, `apache-2.0.txt` |
| [OkHttp](https://github.com/square/okhttp) and [Okio](https://github.com/square/okio) | Square | Apache 2.0, `apache-2.0.txt` |
| [ZXing](https://github.com/zxing/zxing), which reads and draws QR codes | The ZXing authors | Apache 2.0, `apache-2.0.txt` |
| [Guava](https://github.com/google/guava), [Dagger](https://github.com/google/dagger), [Jakarta Inject](https://github.com/jakartaee/inject) and [JSpecify](https://github.com/jspecify/jspecify), which the parts above use | Google, the Eclipse Foundation and the JSpecify authors | Apache 2.0, `apache-2.0.txt` |
| [Material Icons](https://github.com/google/material-design-icons) | Google | Apache 2.0, `apache-2.0.txt` |
| [Protocol Buffers](https://github.com/protocolbuffers/protobuf), inside Glance and ProtoLayout | Google | BSD 3-Clause, `protobuf.txt` |
| The [Public Suffix List](https://publicsuffix.org), inside OkHttp | Mozilla | MPL 2.0, `mpl-2.0.txt`. Its source is the list itself |
| [Nunito](https://github.com/googlefonts/nunito), the font of titles and numbers | The Nunito Project Authors | SIL Open Font License 1.1, `nunito.txt` |
| [Google Play services](https://developers.google.com/android/guides/overview), only the client that talks to a watch | Google | [Android SDK License Agreement](https://developer.android.com/studio/terms.html). It is not open source |

## Chat

Chat uses [Marked](https://github.com/markedjs/marked) to parse Markdown, [entities](https://github.com/fb55/entities) to decode character references and [remend](https://github.com/vercel/streamdown/tree/main/packages/remend) to format incomplete streamed text. See `marked.txt`, `entities.txt` and `remend.txt`.

## QR decoding

Setup labels are decoded locally by [jsQR](https://github.com/cozmo/jsQR). Its license is included in `jsQR.txt`.
