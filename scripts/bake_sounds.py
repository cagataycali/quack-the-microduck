#!/usr/bin/env python3


import argparse
import hashlib
import shutil
import subprocess
import tempfile
import wave
from pathlib import Path

TAGS = ("greet", "chirp", "coo", "inquire", "peck", "bwep", "wheee", "alarm")
DEST = Path(__file__).resolve().parents[1] / "app" / "sounds"


# The project's first name. Kept, so the rendered sounds stay the same.
SEED = int.from_bytes(hashlib.sha256(b"duck-the-mini").digest()[:4], "big")
RENDERER = """
mod rng;
mod personality;
mod synth;
mod voices;

use std::io::Write;

fn main() {
    let args: Vec<_> = std::env::args().collect();
    let p = personality::Personality::from_seed(args[1].parse().unwrap());
    let recipe: fn(&personality::Personality, u32) -> Vec<f32> = match args[2].as_str() {
        MATCH_ARMS
        _ => panic!("Unsupported tag"),
    };
    assert_eq!(synth::SR, 48_000);
    let pcm = synth::to_i16(&recipe(&p, args[3].parse().unwrap()));
    let bytes: Vec<u8> = pcm.into_iter().flat_map(i16::to_le_bytes).collect();
    std::io::stdout().write_all(&bytes).unwrap();
}
"""


def main():
    parser = argparse.ArgumentParser(
        description="Render preview WAVs directly from the dependency-free MicroDuck voice modules."
    )
    parser.add_argument("microduck", type=Path, help="Pinned MicroDuck checkout")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as folder:
        work = Path(folder)
        for module in ("rng", "personality", "synth", "voices"):
            shutil.copyfile(args.microduck / "sounds" / "src" / f"{module}.rs", work / f"{module}.rs")
        arms = "\n".join(f'"{tag}" => voices::{tag},' for tag in TAGS)
        (work / "render.rs").write_text(RENDERER.replace("MATCH_ARMS", arms))
        subprocess.run(
            ["rustc", "--edition=2024", "-A", "dead_code", "-O", "render.rs"], cwd=work, check=True
        )
        DEST.mkdir(exist_ok=True)
        for tag in TAGS:
            for variant in range(2):
                pcm = subprocess.check_output([str(work / "render"), str(SEED), tag, str(variant)])
                with wave.open(str(DEST / f"{tag}-{variant}.wav"), "wb") as out:
                    out.setparams((1, 2, 48000, 0, "NONE", "not compressed"))
                    out.writeframes(pcm)


if __name__ == "__main__":
    main()
