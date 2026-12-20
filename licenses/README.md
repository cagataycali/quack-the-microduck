# Credits

The MIT license in the project root covers the cockpit. Its pixel lettering is adapted from the wordmark in [Tiny](https://github.com/cagataycali/tiny-the-reachy/blob/69071e6/dashboard/frontend/src/components/Brand.tsx), copyright 2026 Cagatay Cali.

Pollen Robotics publishes the following materials under Apache 2.0.

* [MicroDuck](https://github.com/pollen-robotics/microduck/tree/7cc399920d6ac7b4d7daa6f3f00a0afbb51d0f01), license in `microduck.txt`. The unmodified JSON and WAV files in `app/emotions` come from `robotd/emotions`. The WAVs in `app/sounds` are rendered by `scripts/bake_sounds.py` using the [original voice synthesizer](https://github.com/pollen-robotics/microduck/tree/7cc3999/sounds/src) with a fixed preview seed. The simulator adapts the neutral pose and joint order from `duck-control/src/model.rs` and `duck-ipc-proto`.

## The shape of the duck

Two files are adapted from the mesh files in [MicroDuck RL](https://github.com/pollen-robotics/microduck_rl), copyright Pollen Robotics. Pollen licenses its hardware design files under [Creative Commons Attribution-NonCommercial-ShareAlike 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/), see its [LICENSE-MODELS.md](https://github.com/pollen-robotics/microduck_rl/blob/5cb94acc14fdaeca0e0e2b20e076b18761db0aaf/LICENSE-MODELS.md). These two files are shared under the same license. **Do not use them commercially.**

* `frontend/public/duck.bin`, from [revision 1e79c29](https://github.com/pollen-robotics/microduck_rl/tree/1e79c29c97d8b38aee9eefde77a545860ba7658e). `scripts/bake_model.py` welds, quantizes and shades the meshes and omits hidden electronics. `frontend/tools/optimize-model.mjs` simplifies the result at build time. The viewer recolors parts and articulates the jaw.
* `app/physics/duck.xml`, from [revision 5cb94ac](https://github.com/pollen-robotics/microduck_rl/tree/5cb94acc14fdaeca0e0e2b20e076b18761db0aaf). `scripts/bake_physics.py` replaces each collision mesh by its convex hull and leaves out everything that is only visual. The robot description around the shapes is Apache 2.0, license in `microduck_rl.txt`.

## Servo measurements

`app/physics/servos.json` holds the XL330 friction and motor parameters from [BAM](https://github.com/Rhoban/bam/tree/7aa9bb8c2d6d926fb60972e3de121893a3d7d6ec) by Rhoban, files `bam/params/xl330/m6.json` and `bam/params/xl330m288t-MG/m6.json`, under Apache 2.0. `app/rehearse.py` implements the same friction model.

## Downloaded at run time

Policies found under **Find moves** are not part of this project. Each belongs to its publisher, and the dialog links to its page.

## Fonts

The frontend bundles Inter and JetBrains Mono via Fontsource. Their SIL Open Font Licenses are included here.

## Chat

Chat uses [Marked](https://github.com/markedjs/marked) to parse Markdown, [entities](https://github.com/fb55/entities) to decode character references and [remend](https://github.com/vercel/streamdown/tree/main/packages/remend) to format incomplete streamed text. See `marked.txt`, `entities.txt` and `remend.txt`.

## QR decoding

Setup labels are decoded locally by [jsQR](https://github.com/cozmo/jsQR). Its license is included in `jsQR.txt`.
