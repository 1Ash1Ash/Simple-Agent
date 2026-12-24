# Training für „Computer“, „Ja“ und „Nein“

Erzeugt `app/src/main/assets/worte.onnx`. Nur nötig, wenn das Modell neu trainiert werden soll.

Braucht Python mit numpy, onnx, onnxruntime, sherpa-onnx und in diesem Ordner:

- `modelle/`: `melspectrogram.onnx` und `embedding_model.onnx` von openWakeWord v0.5.1
- `tts/`: Piper-Stimmen aus den sherpa-onnx-Releases: de_DE ramona-low, karlsson-low, pavoque-low, thorsten_emotional-medium, eva_k-x_low, kerstin-low,
  dazu en_US-libritts_r-medium und en_GB-vctk-medium. Bei den beiden englischen zusätzlich eine Kopie `de.onnx`,
  in deren Metadaten `voice` auf `de` steht. So sprechen über 1000 verschiedene Stimmen deutsche Wörter.
- `fleurs/de_de/audio/{dev,test}`: echte deutsche Aufnahmen aus Google FLEURS (CC BY 4.0) als Gegenbeispiele

```sh
for i in 0 1 2 3; do python 1_stimmen.py $i 4 & done; wait
for i in 0 1 2 3; do python 2_merkmale.py $i 4 & done; wait
python 3_training.py
python 4_schreiben.py ../../app/src/main/assets/worte.onnx
python 5_nutzen.py 0 4
```

Gemessen wird nur an Stimmen und Aufnahmen, die im Training nicht vorkamen.

| Ergebnis | nur Spracherkennung | mit Modell (ab 0,9) |
|---|---|---|
| „Computer“, 60 Clips von zwei neuen deutschen Stimmen | 48 % | 70 % |
| „Computer“, 100 Clips von anderen neuen Stimmen | 80 % | 100 % |

Fehlalarme am Satzanfang: 2 in 2,6 Stunden durchgehender echter Rede. Alle Rufe stammen von künstlichen Stimmen.
„Ja“ fiel durch (0,9: 1 % bei neuen deutschen Stimmen, 14 von 683 kurzen Wörtern falsch) und wird in der App nicht benutzt.
