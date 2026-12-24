#!/usr/bin/env bash
# Lädt Spracherkennung, Stimme und Bibliothek, die für Git zu groß sind. Jede Datei wird per SHA-256 geprüft.
set -euo pipefail
cd "$(dirname "$0")/.."
S=https://github.com/k2-fsa/sherpa-onnx/releases/download
W=https://github.com/dscripka/openWakeWord/releases/download/v0.5.1
ZIEL=app/src/main/assets/modelle
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
mkdir -p app/libs "$ZIEL"
hole() { # Adresse Datei Prüfsumme
  if [ -f "$2" ] && echo "$3  $2" | sha256sum -c --status; then return; fi
  curl -fsSL --retry 5 --retry-all-errors -o "$2" "$1"
  echo "$3  $2" | sha256sum -c --quiet
}
hole $S/v1.12.40/sherpa-onnx-1.12.40.aar app/libs/sherpa-onnx.aar a7699d6a2e638a38791b2459cb0099c7577e6e5fca6b8ae916742c872a618b82
hole $S/asr-models/silero_vad.onnx "$ZIEL/vad.onnx" 9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6
hole $W/melspectrogram.onnx "$ZIEL/mel.onnx" ba2b0e0f8b7b875369a2c89cb13360ff53bac436f2895cced9f479fa65eb176f
hole $W/embedding_model.onnx "$ZIEL/merkmale.onnx" 70d164290c1d095d1d4ee149bc5e00543250a7316b59f31d056cff7bd3075c1f
if [ ! -f "$ZIEL/fertig" ]; then
  hole $S/asr-models/sherpa-onnx-streaming-zipformer-de-kroko-2025-08-06.tar.bz2 "$TMP/asr.tar.bz2" 9e27b783c20e67b0d0f13a258c1861fce199917c969d9176a438bee38df64962
  hole $S/tts-models/vits-piper-de_DE-thorsten-medium.tar.bz2 "$TMP/tts.tar.bz2" 50487d9c95fdf2191f31d2588569381063ba1591dcd4c7d4bdd30f12b2191714
  mkdir -p "$ZIEL/hoeren" "$ZIEL/stimme"
  tar xjf "$TMP/asr.tar.bz2" -C "$TMP"; tar xjf "$TMP/tts.tar.bz2" -C "$TMP"
  cp "$TMP"/sherpa-onnx-streaming-*/{encoder,decoder,joiner}.onnx "$TMP"/sherpa-onnx-streaming-*/tokens.txt "$ZIEL/hoeren/"
  V=$TMP/vits-piper-de_DE-thorsten-medium
  cp "$V/de_DE-thorsten-medium.onnx" "$ZIEL/stimme/stimme.onnx"; cp "$V/tokens.txt" "$ZIEL/stimme/"
  rm -rf "$ZIEL/stimme/espeak-ng-data"; cp -r "$V/espeak-ng-data" "$ZIEL/stimme/"
  # Von den Wörterbüchern werden nur Deutsch und Englisch gebraucht.
  find "$ZIEL/stimme/espeak-ng-data" -name '*_dict' ! -name de_dict ! -name en_dict -delete
  touch "$ZIEL/fertig"
fi
echo "Modelle bereit."
