# Training the arrow detector and the face finder

The app collects training data when *Settings → Photo scoring → Collect training data* is on: every scored photo with the marked face and arrows. This folder turns such an export into two models that later propose the marks in the app: the **arrow detector** (one keypoint per arrow, the entry point) and the **face finder** (one object per photo with five keypoints: the centre and the highest, rightmost, lowest and leftmost point of the blue ring's edge, computed from the fitted ellipse so they are the same whatever the user tapped). Photos without a usable face marking are left out of the face dataset.

## Data format

The export ZIP holds `images/<id>.jpg`, `records/<id>.json` (one per photo, see `PhotoRecord` in `core`) and `coco.json`, a COCO keypoint file over everything (category `arrow` with the keypoint `entry`, category `face` with the centre and the tapped edge points). Pixel coordinates refer to the **upright** image, i.e. after the EXIF orientation is applied; `rotation` in the record says by how much the camera file was turned.

Useful fields per arrow: `ring` (confirmed), `ringAuto` (what the app computed), `moved`, `tool` (`stylus`/`finger`), `mmX`/`mmY` (millimetres from the face centre). Per photo: face type, the sight's light sensor reading (`light`, 0 dark to 4095 bright, empty without a sight; records of older apps carry `environment`, outdoor or indoor, from a switch that is gone), who placed the face marking (`faceSource`: you, the classical finder, the AI finder or both), sight shot count, distance, exposure data and device.

## Training in the browser (Linux, Chromium, local GPU)

`webui.py` is a small local web page that runs the whole chain on your own machine: upload the export, train on your GPU, judge the result, download the model. Nothing is sent anywhere; the server only listens on `127.0.0.1`.

```sh
cd training
python3 -m venv .venv && . .venv/bin/activate
pip install -r requirements.txt        # ultralytics pulls in PyTorch; litert-torch and ai-edge-litert do the TFLite export
python3 webui.py                        # then open http://localhost:8000 in Chromium
```

Always start the page from the virtual environment: `. .venv/bin/activate` in bash or zsh, `source .venv/bin/activate.fish` in fish (the plain `activate` is a bash script and fish cannot read it), or skip activating and run `.venv/bin/python webui.py`. The page prints which Python it runs on and refuses to start a run when the export packages are missing, because Ultralytics would otherwise train for an hour and then fail at the export while trying to `pip install` into the system Python, which Arch and Debian forbid.

The page shows which device PyTorch found. It should say `cuda` and your card's name:

- **NVIDIA:** the driver has to be installed (`nvidia-smi` works); the PyTorch wheel that `pip` installs brings its own CUDA libraries.
- **AMD:** install the ROCm build of PyTorch first (`pip install torch --index-url https://download.pytorch.org/whl/rocm6.2`), then the requirements; the page reports the card as `cuda` too, that is how ROCm presents itself.
- **CPU only:** works, but a run of 120 epochs takes hours instead of minutes.

On the page: upload the ZIP from *Settings → Photo scoring → Export*, choose image size (640 is the default; 320 for a smaller, faster model, 800 for a little more precision at thin shafts), epochs, model size (`nano` is enough to start, `small` and `medium` are more exact and slower, on the phone too), precision (int8 is small and fast; float32 keeps the keypoints a little more exact at a four times larger model, which the phone's GPU runs as float16; the app takes both) and press *Start training*. The loss curve and the log update while it runs; *Stop* aborts the run (nothing is exported, start a new run with fewer epochs instead). Every run trains both models one after the other (the epochs apply to each). When it finishes, the results table shows, in archery terms, how many arrows were found and missed, the false alarms, the median entry-point error in millimetres, how often the ring was right, and for the face finder how many faces were found, how far its centre was off and how many of your arrows keep their ring when scored with its face instead of yours; plus a preview of the validation photos with your marks. *Download model (.zip)* gives `arrows.tflite`, `face.tflite` and `model.json` with these numbers. Copy the ZIP to the phone and import it under *Settings → Photo scoring → Detection models*; the app shows the evaluation on the settings card, and from then on *Score from photo* finds the face and the arrows itself. Each model can be switched off on its own in the app, and only hand-marked parts train: with the face finder on, the photos train the arrow detector, with the arrow detector on, the face finder. The trainer leaves out what a model proposed (`trainArrows` / `trainFace` in the records, or `model` / `faceSource` for older exports) from the datasets and from the evaluation, and says how many photos count for each.

### Train for release: the models the app downloads

*Train for release* on the page trains the three models the app offers under *Settings → Photo scoring → Detection models*, one after the other on the ticked exports, and uploads them to GitHub. Epochs, batch and validation share come from the fields of the *Train* section above the button (the page repeats the values it will use next to the button and in the question before the start); the same values apply to all three. Model size, image size and precision are fixed per category:

| Category | Model size | Image size | Precision | For |
|---|---|---|---|---|
| **fast** | nano | 640 | int8 | older phones, a small download |
| **medium** | small | 640 | float32 | the usual choice |
| **strong** | medium | 800 | float32 | the most exact, a large download and slow on older phones |

All three train on the same photos and are checked on the same validation photos (the split by session does not depend on the category), so their numbers in the results table compare. A release run takes about as long as three normal runs. On a Linux ARM64 machine the int8 model of *fast* comes from TensorFlow through onnx2tf, which would convert it seven times (float, dynamic range, int8, full int8 and two with int16 activations, the last ones taking hours on the CPU); the trainer lets it build only the int8 file the app uses, which takes a few minutes per model. The log then shows onnx2tf's own warnings that the other variants "failed": that is them being skipped. The batch has to fit the largest of the three: if *strong* (medium model at 800 pixels) runs out of GPU memory, lower the batch and start again.

**The check before the upload.** A model is held back only when it has clearly failed by the trainer's own numbers on the validation photos: the arrow detector found less than 60 % of the arrows or raised more false alarms than there are arrows, there is no face finder, or the face finder found the face on less than 60 % of the photos. Then nothing is uploaded and the page shows which category failed and why; *Publish anyway* uploads all three as they are. A model that is merely a little worse than the last one passes: the app shows its numbers next to those of the installed model. Mock runs are never uploaded.

**Where it goes.** The models live in a repository of their own (`NOCKED_MODELS_REPO`, e.g. `NoDiskNoFun/nocked-models`), one GitHub release per publication: the model ZIPs and `models.json`, the list the app reads from `releases/latest/download/models.json`. The list names one model per category with its download address, size, SHA-256, training date, the settings and what the trainer measured, so the app shows all that before it downloads anything. A release is built as a draft and made public when everything is uploaded. An empty repository gets a README first, because a release needs a commit. Releases beyond the newest three are deleted, except those the list still points at.

**One run as one category.** Every finished run in the results table has *Publish as* with a category next to it: that uploads this run alone and leaves the other two categories as they are (their entries keep pointing at the earlier release).

**Setting it up.** Create a fine-grained personal access token on GitHub (*Settings → Developer settings → Personal access tokens → Fine-grained tokens*): *Only select repositories* with the model repository, and under *Repository permissions* set *Contents* to *Read and write*. Put it into a file `.env` next to `docker-compose.yml` (the file is ignored by git; never commit a token):

```
NOCKED_MODELS_REPO=NoDiskNoFun/nocked-models
NOCKED_GITHUB_TOKEN=github_pat_...
```

Then `docker compose up -d` (Compose reads `.env` and hands both values to the container); without Docker, export the two variables before `python3 webui.py`. The page says next to the button where it uploads to, or that it trains without uploading and what is missing. The token is never shown on the page or written to a log. When it expires, the upload fails with a message saying so, and the three models stay on the page with *Publish now* for after the new token is in place.

`python3 -m unittest test_release` tests the check and the upload against a stand-in for GitHub.

Photos whose proposals the archer accepted untouched never train or validate a model: their points are the earlier model's, not the archer's. They serve as a regression check instead. After the evaluation the trainer runs the new models over them and the results table's *Agreement* column says how far the new model agrees with what was accepted (arrows found, false alarms, rings the same, face found). That is agreement with the old model, not accuracy, and it says nothing about precision; but a sharp drop against an earlier run means the new model has fallen behind where the old one was right, even when the few validation photos do not show it. model.json carries it as `eval.agreement`.

The trainer's own numbers are the ones to look at. Ultralytics' mAP values printed in the console come from its validation split, which with a few photos is one picture and says nothing. The int8 quantisation is calibrated on all photos of the run, not only the validation ones.

Several exports can be uploaded, for example from club mates' phones, and ticked for one run: the records are merged, photo ids and session keys get the export's name as prefix, and the results table lists the hit rate per export when the validation photos come from more than one. `prepare_dataset.py` and `train.sh` take several ZIPs on the command line the same way.

`python3 webui.py --mock` trains stand-in models in seconds, for checking the page without a GPU (`--mock-gpus 2` pretends two GPUs). `train.sh` does the same as the page from the command line (`IMGSZ`, `EPOCHS` and `BATCH` as environment variables) and writes `model.zip`.

## Several GPUs

The page and `train.sh` count the GPUs PyTorch sees. With one, the arrow detector and the face finder train one after the other; with two or more, the arrow detector trains on the first and the face finder on the second at the same time, which roughly halves the time of a run. More than two are not used: with a few hundred photos, spreading one model over several GPUs costs more in synchronisation than it gains. Each model trains in a process of its own; the page shows both with their own progress and curve, and *Stop* ends both. Which GPUs the trainer sees is set by `CUDA_VISIBLE_DEVICES` (or, in Docker, by the GPUs given to the container); `NGPU=1 ./train.sh …` forces turns.

## Docker

```sh
cd training
docker compose up -d --build      # then open http://localhost:8000
```

`docker-compose.yml` gives the container two GPUs (`device_ids`, numbered as `nvidia-smi` shows them) and keeps the page on `127.0.0.1`, because it has no login. Change `device_ids` to the GPUs that are free; next to an Ollama container, give each its own GPUs, otherwise a model Ollama keeps loaded takes the memory a training needs. Uploaded exports land in `training/data`, runs in `training/runs`. Without compose:

```sh
docker build -t nocked-trainer training/
docker run --gpus all --ipc=host -p 127.0.0.1:8000:8000 -v "$PWD/trainer-data:/data" -v "$PWD/trainer-runs:/runs" nocked-trainer
```

The host needs the NVIDIA driver and the NVIDIA Container Toolkit; the CUDA libraries come with the PyTorch wheel, at present CUDA 13, which needs driver 580 or newer. `--ipc=host` (or `--shm-size=8g`) is needed by the data loaders. The image builds on x86_64 and on ARM64; the build exports a small model once to check that the platform's TFLite path works.

## ARM64 (aarch64) Linux

Training on an ARM64 board or server with NVIDIA cards works with the normal PyPI wheels (ARM server boards with UEFI and a PCIe slot, Grace, DGX Spark, Jetson Thor; a Jetson Orin needs NVIDIA's own PyTorch builds for JetPack instead). The TFLite export differs: LiteRT has no Linux ARM64 converter and Ultralytics refuses the LiteRT export there, so on ARM64 `requirements.txt` installs TensorFlow and onnx2tf and the trainer exports through them (Ultralytics' `format=saved_model`). The int8 file it takes is onnx2tf's `*_integer_quant.tflite`: int8 inside, float input and output, calibrated on the run's photos, with the input in NHWC layout; the app takes both layouts. `NOCKED_EXPORT=tensorflow` takes this path on x86_64 too.

The export goes through Ultralytics' LiteRT path (`format=litert`, `quantize=int8`) where available and falls back to the older `format=tflite`, `int8=True` on older versions. LiteRT exports keep the PyTorch input layout `[1, 3, N, N]`; the app takes both layouts.

Start with about 50 ends; expect usable results from roughly 150 to 200 ends spread over the light you shoot in (hall, daylight, dusk). `prepare_dataset.py` splits by session so all ends of one session land on the same side.

## Small devices

The export is int8-quantised with a chosen input size (`IMGSZ=320 ./train.sh <zip>` for a smaller model). That is what TensorFlow Lite for Microcontrollers needs. Whether a model of this class is fast and accurate enough on an ESP32-S3 has to be measured; the phone runs it without trouble.

## Licence note for public datasets

If public images are mixed in (for example CC BY 4.0 sets from Roboflow Universe), keep their attribution next to the exported model.
