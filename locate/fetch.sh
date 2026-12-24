#!/bin/sh
# Downloads the model nvidia/LocateAnything-3B (7.7 GB) in one fixed revision into locate/weights and checks every file.
# Its license allows research and evaluation only, see README.md. After a break, run it again and it goes on.
set -eu
cd "$(dirname "$0")"
mkdir -p weights
cd weights
from=https://huggingface.co/nvidia/LocateAnything-3B/resolve/c32291ca5e996f5a7a485845b4f57a233936bba0
while read -r sum file; do
  [ -f "$file" ] && continue
  echo "$file"
  curl -fL --progress-bar --retry 5 -C - -o "$file.part" "$from/$file"
  echo "$sum  $file.part" | sha256sum -c --quiet - || { rm "$file.part"; echo "$file is not what it was. Try again." >&2; exit 1; }
  mv "$file.part" "$file"
done <<'S'
1a87d2bec4c707c3946235046555d91f9df6986b8dd4a3ac53e6d0b24c36d176  added_tokens.json
a0cb84f5108587c8a2e944ad7d4b123bb413c34baeef30e3d6d7a3bb486a835d  chat_template.json
59e6b5104f9d948db6a38f778e29f86d5c01e373f46d02008fc3070377917007  config.json
d2738cc180add2b77e88b8cf2bc87ff012f23bd417a99150a033f61b0a8eb857  configuration_locateanything.py
1fda5efb735cae465debd414afc673389fe731afd95c934a469faa23d3d7fdf1  configuration_qwen2.py
863187051772549928bf103b58f6176263c9b786fb19ef83fd7b2e76169fa65e  generate_utils.py
f15f5de33244a61325923e99bad2c061029acb8d6dd5c57f8458b3949ddd8f97  generation_config.json
5109868add766c7e244487ecfff6a6f5a4aa1497b38b385a33a969f12e23b4ec  image_processing_locateanything.py
b4476ee5b676f02083d709e4ba3beb0b6314577bafbcb293d9e247b4eaa758e7  LICENSE
646b565e38b30d58cafe30aeecf0283aee83d198ce8e57936c3488c1dc7b9276  mask_magi_utils.py
7e9d600eb25283963cc1696da060813066b9795da467cf9fb0ca68bfc8de1e1d  mask_sdpa_utils.py
8831e4f1a044471340f7c0a83d7bd71306a5b867e95fd870f74d0c5308a904d5  merges.txt
ffe736fb8ded5d597201704ccd85134d18a8e4dea43d309228644737234b7244  modeling_locateanything.py
aadb676c0a587a16b7071977c159df16299fad22d88ee8ed9754881ab7f59575  modeling_qwen2.py
96479eb121c840f009a32830c78740154171290419108caefcf8778580700373  modeling_vit.py
2ecc63fee5f958ffc8142fa29ff7b704a58e80349e9c9ca155a9710d97700271  model.safetensors.index.json
34f0dc33b40ee26d280d7ed93614c90b1d41a68d6ccfe5a8341e274e6169f94e  preprocessor_config.json
682145ed054b1e912e66273b476e51a25b2d666d4a37b26385af9300b66d40d8  processing_locateanything.py
1274db3b9504d37e57ea41ba7de547194d381265c5946f6db8560f851a940992  processor_config.json
761d6cd50b579b7a178a6976222484769b049f91dd937cdde39e5ef9d7d3abb7  README.md
bfadce2f545458bf9d39fc9153cd2ac1077371ed5ab553fa4988061fefe67ac7  special_tokens_map.json
930b057de30312f861a22780017b09eccd87e893d966bd004bf4d70eec0e2652  tokenizer_config.json
87a257b04b17642a0688c98cd1df89c398bda4fee532d6f88b38a659ecb4ac8d  vocab.json
923cfc10fed19808067da6df85a9a4220ddc1f9eb91ceee94c0fecd05d0f2d58  model-00001-of-00002.safetensors
3459ba101f40594f3f62d3312014f1f8378b4ba3da3b1d562480045938fc7d47  model-00002-of-00002.safetensors
S
echo "The model is in $PWD"
