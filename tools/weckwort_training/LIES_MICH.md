# Training für „Computer“, „Ja“ und „Nein“

Erzeugt `app/src/main/assets/worte.onnx`. Nur nötig, wenn das Modell neu trainiert werden soll.

Braucht Python mit numpy, onnx, onnxruntime, sherpa-onnx und in diesem Ordner:

- `modelle/`: `melspectrogram.onnx` und `embedding_model.onnx` von openWakeWord v0.5.1
- `tts/`: Piper-Stimmen aus den sherpa-onnx-Releases: de_DE ramona-low, karlsson-low, pavoque-low, thorsten_emotional-medium, eva_k-x_low, kerstin-low,
  dazu en_US-libritts_r-medium und en_GB-vctk-medium. Bei den beiden englischen zusätzlich eine Kopie `de.onnx`,
  in deren Metadaten `voice` auf `de` steht. So sprechen über 1000 verschiedene Stimmen deutsche Wörter.
- `fleurs/de_de/audio/{train,dev,test}`: echte deutsche Aufnahmen aus Google FLEURS (CC BY 4.0) als Gegenbeispiele

```sh
for i in 0 1 2 3; do python 1_stimmen.py $i 4 & done; wait
for i in 0 1 2 3; do python 2_merkmale.py $i 4 & done; wait
for i in 0 1 2 3; do python 2b_merkmale_schwer.py $i 4 & done; wait
python 3_training.py 128
python 4_schreiben.py ../../app/src/main/assets/worte.onnx
python 5_nutzen.py 0 4
```

Gemessen wird nur an Stimmen und Aufnahmen, die im Training nicht vorkamen.

Für das eingebaute Modell kam eine zweite Runde Clips derselben Stimmen dazu. 300 Rufe von zurückgehaltenen Stimmen, Schwelle 0,9:

| Mikrofon | ohne 2b | mit 2b |
|---|---|---|
| gut | 82 % | 90 % |
| Bluetooth (300 bis 3400 Hz) | 83 % | 91 % |
| dumpf | 50 % | 87 % |
| Lärm (8 dB) | 67 % | 87 % |
| Bluetooth und Lärm | 61 % | 86 % |

Fehlalarme in 2,6 Stunden echter Rede: 4,2 je Stunde ohne, 3,1 mit 2b. Alle Rufe stammen von künstlichen Stimmen.
„Ja“ fiel durch und wird in der App nicht benutzt.

## Einsprechen

`6a_ton_dafuer.py` und `6_einsprechen.py` messen, was das Einsprechen bringt: sechs Rufe einer Stimme als Muster, geprüft mit den übrigen Rufen derselben Stimme, ähnlichen Wörtern und 2,6 Stunden fremder Sprache.

| Stimme (künstlich, nicht im Training) | gut | Bluetooth | dumpf | Lärm | Bluetooth + Lärm | Fehlalarme |
|---|---|---|---|---|---|---|
| kerstin, vorher | 62 % | 65 % | 77 % | 57 % | 52 % | 3,1/h |
| kerstin, eingesprochen | 94 % | 97 % | 86 % | 87 % | 83 % | 3,1/h |
| eva, vorher | 80 % | 83 % | 81 % | 82 % | 67 % | 3,1/h |
| eva, eingesprochen | 96 % | 95 % | 90 % | 84 % | 75 % | 3,1/h |

Im Lärm eingesprochen steigen die Fehlalarme auf bis zu 4,1/h. Stimmen, die schon gut erkannt wurden, ändern sich kaum.
