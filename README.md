# JForge

[![Build JForge](https://github.com/palaashatri/jforge/actions/workflows/build.yml/badge.svg)](https://github.com/palaashatri/jforge/actions/workflows/build.yml)

A local-first, JVM-based generative-media workstation for Windows,
macOS, and Linux. Runs Stable Diffusion family models and Real-ESRGAN
upscaling through ONNX Runtime with automatic GPU execution-provider
selection (CoreML, CUDA, TensorRT, DirectML, OpenVINO, ROCm).

> Status: **SD 1.5, SD Turbo and Real-ESRGAN have been run on CPU with real
> weights; SDXL, SDXL Turbo and SD 3.5 have not, and no GPU provider has been
> exercised.** See [TRUTH.md](TRUTH.md) (score table and blockers first),
> [docs/PRODUCT_GOAL.txt](docs/PRODUCT_GOAL.txt) for the end-state product brief, and
> [AGENTS.md](AGENTS.md) for contributor instructions. This README
> describes what actually works today.

## What works today

### Image generation
- **Text → Image**: Stable Diffusion v1.5 and SD Turbo (checked against a Diffusers-based reference on CPU). SDXL Base, SDXL Turbo and SD 3.5 are wired but have not been run
- **Image upscaling**: Real-ESRGAN 4× with before/after preview and overlapped tiling
- Guidance scale and negative prompt (not used by Turbo models)
- Seed control (repeat a seed to reproduce an image on the same backend/config)
- Aspect ratio presets + custom size fields
- Style presets, applied as extra prompt wording
- Recent generations as thumbnails; click one to restore its settings
- Export pipeline logs for debugging

### SD 3.5 support
- MMDiT transformer architecture with Flow Matching Euler scheduler
- Triple text encoding: CLIP-L (768d) + CLIP-G (1280d) + T5-XXL (4096d)
- Built-in T5 tokenizer (SentencePiece/Unigram with Viterbi segmentation)
- 16-channel latent space

### Model management
- **Automatic HuggingFace discovery**: finds ONNX and PyTorch Stable Diffusion + ESRGAN models
- **One-click download** with resume, retry, and stall detection
- **PyTorch → ONNX auto-conversion**: downloading a PyTorch model triggers automatic conversion via managed Python venv
- Manual ONNX model import
- Gated model support with HuggingFace token authentication
- Local model storage in `~/.jforge-models` for the app, CLI and Java API (override with `JFORGE_MODELS`)

### GPU acceleration
Intelligent execution provider selection — JForge probes available EPs at runtime and picks the best one:

| Platform | Priority (highest → lowest) |
|---|---|
| **macOS** | CoreML (GPU + ANE + CPU) → CPU |
| **Windows** | TensorRT → CUDA → DirectML → OpenVINO → CPU |
| **Linux** | TensorRT → CUDA → ROCm → OpenVINO → CPU |

Override with `-Djforge.ep=cuda` (or any EP key) to force a specific provider.

> No GPU execution provider has been exercised in a recorded run.
> `java -jar jforge-universal.jar hardware` prints the evidence table; today
> every entry is `unverified`.

On a machine with little memory relative to the model, JForge uses lighter graph
optimisation and frees each component after its stage. SD Turbo then needs about
6 GB free on CPU.

### UI
- Native look-and-feel: system-native on macOS, FlatLaf with dark/light detection on Windows/Linux
- Async generation using virtual threads (UI never blocks during inference)
- Per-step progress with timing and ETA
- Session and tokenizer caching for fast repeated inference

### Headless CLI & embeddable Java API
The same engine runs without any UI:

```bash
# list registered models
java -jar jforge-universal.jar model list

# generate; --steps, --cfg, --width and --height default to what the model expects
java -jar jforge-universal.jar generate --model sd_v15_onnx --prompt "a cat" --negative "blurry" --cfg 7.5 --seed 42 --backend auto

# upscale an image
java -jar jforge-universal.jar upscale --model realesrgan --image photo.png

# assemble a video timeline (needs ffmpeg on PATH or JFORGE_FFMPEG);
# a relative clip path in the timeline is taken relative to the timeline file
java -jar jforge-universal.jar video --timeline scene.json --out clip.mp4 --width 512 --height 512 --fps 30

# benchmark a model
java -jar jforge-universal.jar benchmark --model sd_v15_onnx --steps 20 --runs 3

# validate a workflow graph / serve the REST API / show hardware evidence
java -jar jforge-universal.jar workflow validate --file workflow.json
java -jar jforge-universal.jar serve --port 8080        # this machine only
java -jar jforge-universal.jar hardware
java -jar jforge-universal.jar plugin list
java -jar jforge-universal.jar comfy import --file comfy.json --out workflow.json
```

Running the jar without arguments opens the desktop app.

The REST server listens on `127.0.0.1`, accepts `POST /api/generate` only as
`application/json`, and refuses other web origins. To listen elsewhere you must
set a token: `serve --host 0.0.0.0 --token SECRET` (or `JFORGE_TOKEN`), then send
`Authorization: Bearer SECRET`. Traffic is plain HTTP.

Java applications can embed the engine directly — no Swing/UI classes on
this path:

```java
try (JForge forge = JForge.create()) {
    GenerationResult result = forge.generate(
            GenerationRequest.builder()
                    .model("sd_v15_onnx")
                    .prompt("a cat")
                    .steps(20)
                    .build());
    System.out.println(result.images().get(0).path());
}
```

## Not yet built (honest list)
The following are **planned** per [docs/PRODUCT_GOAL.txt](docs/PRODUCT_GOAL.txt) or only
partially wired. Do not report these as working end to end: img2img for diffusion
models (only the upscaler reads an input image), inpainting/outpainting,
LoRA/ControlNet runtime application, the training optimizer loop, diffusion video
generation (FFmpeg timeline assembly works), workflow execution (validation and Comfy
import/export work), remote workers, the Compose desktop UI, and signed installers.
The canvas supports layers, select/move, brush-painted masks, undo/redo and
save/load; tiles, resize/rotate and inpaint/outpaint execution are still missing.

## Roadmap

In priority order — each item is something a user would notice:

1. **A recorded generation for the remaining families** (SDXL, SDXL Turbo, SD 3.5), and a small-model test that CI can run.
2. **Image-to-image and inpainting in the workspace**: the canvas already has a mask brush and the request API accepts an input image; wire both into the diffusion pipelines.
3. **LoRA support end to end**: apply LoRA weights in the SD 1.5/SDXL pipeline, with a picker in the settings column.
4. **FLUX.1 schnell** as the first modern model family, wired to the existing pipeline SPI with a golden-image test.
5. **Generation queue with cancel and a history you can re-run** (manifest round-tripping already exists).
6. **Installers**: `jpackage` builds for macOS, Windows and Linux so users don't need a JDK.

## Downloads

Pre-built fat JARs are available from [GitHub Releases](https://github.com/palaashatri/jforge/releases):

| JAR | GPU Support | Use When |
|---|---|---|
| `jforge-universal.jar` | macOS CoreML (M-series GPU/ANE), CPU everywhere | macOS, or Windows/Linux without NVIDIA GPU |
| `jforge-nvidia.jar` | CUDA + TensorRT (Windows/Linux) | Windows/Linux with NVIDIA GPU + CUDA installed |

> **Note**: DirectML (AMD/Intel on Windows), OpenVINO (Intel), and ROCm (AMD on Linux) are auto-detected at runtime if the native libraries are installed on the system.

```bash
java -jar jforge-universal.jar
java -jar jforge-nvidia.jar
```

## Build from source

Requires **Java 21+** and **Maven 3.8+**.

```bash
# Universal build (CPU + CoreML on macOS)
mvn clean package -DskipTests -Dort.artifactId=onnxruntime

# NVIDIA GPU build (CUDA + TensorRT)
mvn clean package -DskipTests -Pgpu-windows   # Windows
mvn clean package -DskipTests -Pgpu-linux     # Linux
# or name the runtime directly:
mvn clean package -DskipTests -Dort.artifactId=onnxruntime_gpu -Djar.classifier=-nvidia
```

### Run from source

```bash
mvn clean compile exec:java
```

### Run tests

```bash
# CPU-only test run
mvn -B test -Dort.artifactId=onnxruntime
```

The suite covers the typed request API, scheduler values taken from Diffusers,
the CLIP/T5 tokenizers, session caching, tiling, server request checks, CLI
parsing, the desktop window, canvas editing, video encoding with a real FFmpeg,
workflow validation and manifest round-tripping. No test loads a model, so a
change to inference also needs a real run. `MainFrameTest` needs a display and is
skipped on a headless machine; CI runs it under Xvfb.

### Build an installer

```bash
mvn clean package -DskipTests -Dort.artifactId=onnxruntime
python scripts/package-installer.py --jar target/jforge-1.0.0-SNAPSHOT.jar --version 1.0.0 --dest dist
```

This produces an app-image ZIP, plus the host installer type (MSI/DMG/DEB)
when `jpackage` succeeds. Native installer creation is best effort: when it
fails the script still exits 0 with only the ZIP, so check `dist/` for the
native package (or pass `--require-native` to make a missing installer a
failure). No installer build has been recorded yet, and installers are
**unsigned**; signing secrets are not part of this repository.

## CI / CD

GitHub Actions runs `mvn test` plus both JAR builds on push/PR to
`main` (see [.github/workflows/build.yml](.github/workflows/build.yml)).
Packaged artifacts are uploaded; version tags create GitHub Releases.

## Requirements

- **Java 21** or later
- **macOS 10.15+** for CoreML acceleration (M-series recommended)
- **CUDA 12 + cuDNN** for NVIDIA GPU acceleration (RTX 30xx+ recommended)
- **Python 3.8+** (optional) for PyTorch → ONNX model conversion

## Notes

- Runtime inference is pure Java — ONNX Runtime with GPU fallback. No Python bridge at inference time.
- If a model requires external tensor files (e.g. `weights.pb`), import the complete ONNX bundle into the model directory.
