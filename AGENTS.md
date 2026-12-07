# AGENTS.md — JForge

JForge is a Java 21 Swing desktop app (plus a headless CLI and an embeddable Java API) for local image generation on ONNX Runtime: Stable Diffusion 1.5, SD Turbo, SDXL Base/Turbo, SD 3.5, and Real-ESRGAN upscaling, with a Hugging Face model downloader and optional PyTorch→ONNX conversion through a managed Python venv. Models live in `~/.jforge-models`.

The long-term product brief ("competitive with Draw Things") is [`docs/PRODUCT_GOAL.txt`](docs/PRODUCT_GOAL.txt). It describes the destination, not the current state.

## Current state (2026-12-05, with PR #12)

What is real and wired into the app:
- Per-architecture pipelines (`inference/Sd15OnnxPipeline`, `SdTurbo…`, `SdxlBase…`, `SdxlTurbo…`, `Sd3OnnxPipeline`, `RealEsrganOnnxPipeline`) behind `GenericOnnxService` (now ~600 lines), shared scheduler math with golden tests, deterministic seeds, typed `GenerationRequest`.
- `api/JForge` facade, `cli/JForgeCli`, the workspace UI (`ui/workspace`, design tokens, command palette, status bar) and the layer canvas.
- `hardware/HardwareMatrix`: every GPU is `unverified` because no hardware run exists; `jforge hardware` prints that table.
- CI runs `mvn test` on Linux (under Xvfb), Windows and macOS and builds the universal and NVIDIA jars. The suite has 184 tests locally; the Windows runner skips the 7 that need FFmpeg or `sh`.
- `TRUTH.md` scores 36.5/100 with a per-point table; the old 100/100 table is historical (see the correction at the top of `TRUTH.md`).

What is real but unverified: **no test or recorded run loads a model**, so text-to-image and upscaling are wired without proof of output; no GPU execution provider has been run.

What exists only as unwired scaffolding — **no code outside its own package uses it**:
- `lora/`, `control/` (ControlNet), `training/`, `script/`, `model/ingest` (safetensors and Diffusers parsers), `server/WorkerRegistry`, `storage/Checksum`.
- `FluxPipeline`, `QwenImagePipeline`, `ZImagePipeline` and `VideoDiffusionPipeline` load a bundle and then return "execution wiring pending".

Reachable now:
- `java -jar jforge-*.jar <args>` dispatches to `JForgeCli`; no arguments still opens the GUI. `MainFrameTest` builds the real window on every test run.
- The layered canvas is a real workspace card: add image layers, select/drag (a drag is one undo step), brush-paint mask layers (each finished stroke is its own PNG, so undo brings the earlier strokes back), undo/redo, delete, visibility, and save/load `.jforge` documents. The canvas shortcuts act only while the canvas is on screen.
- `VideoEncoder` trims, converts to square pixels, scales, pads and concatenates clips through FFmpeg; `jforge video` writes a real MP4. Relative clip paths are taken relative to the timeline file. Tool processes are drained on a reader thread under a real timeout and torn down with their children.
- `jforge video`, `workflow validate`, `comfy import|export`, `plugin list` and `hardware` need no engine. `serve`, `benchmark`, `generate`, `upscale` and `model list` create one. `workflow validate` checks unique node ids, edges that join existing nodes, and a non-empty graph; `comfy import` keeps the ComfyUI node keys, which the links between nodes refer to.
- GPU Maven profiles are opt-in (`-Pgpu-windows` / `-Pgpu-linux`).
- `JForge.generate` runs a `MemoryManager` preflight against the machine's memory budget, because ONNX Runtime keeps weights outside the Java heap, and fails early when the estimate exceeds it. The desktop window is covered too: `PreflightedInferenceService` wraps each task service it calls.
- `SecurityAudit.isSafePath` resolves symbolic links: a link inside the models directory cannot lead a download out of it.

## Commands

Requirements: JDK 21+, Maven 3.8+. Python 3.8+ only for PyTorch→ONNX conversion.

```bash
mvn -B test -Dort.artifactId=onnxruntime                    # what CI runs
mvn clean compile exec:java                                  # run the desktop app from source
mvn clean package -DskipTests -Dort.artifactId=onnxruntime   # CPU (+ CoreML on macOS) fat jar
mvn clean package -DskipTests -Dort.artifactId=onnxruntime_gpu -Djar.classifier=-nvidia   # CUDA/TensorRT fat jar
java -cp target/jforge-*.jar atri.palaash.jforge.cli.JForgeCli model list   # headless CLI (also: java -jar … model list)
```

`MainFrameTest` builds the real window and needs a display. On a headless machine run it as `xvfb-run -a mvn -B test -Dort.artifactId=onnxruntime` (what CI does on Linux); without a display the test is skipped, not failed.

Force an execution provider with `-Djforge.ep=cpu|coreml|cuda|tensorrt|directml|openvino|rocm`.

## Layout (`src/main/java/atri/palaash/jforge/`)

| Package | What it does |
|---|---|
| `app/` | Desktop entry point |
| `api/` | `JForge` facade, `GenerationRequest`/`Result`/`Manifest` |
| `engine/` | Pipeline/scheduler/backend SPIs, scheduler math, latent noise, legacy bridge |
| `inference/` | Per-architecture ONNX pipelines and `GenericOnnxService` |
| `model/`, `storage/` | Registry, ingestion, Hugging Face download, storage, PyTorch→ONNX converter |
| `tokenize/` | CLIP and T5 tokenizers |
| `ui/` | MainFrame, workspace shell, design tokens, panels |
| `cli/` | Headless CLI |
| everything else | Scaffolding — see "Current state" |

## Rules

1. **A feature is done only when a user can reach it and it produces real output.** Scaffolding stays out of README, release notes and `TRUTH.md` scores until it is wired into the app or CLI and has a test that runs a real (small) model or a golden fixture.
2. Don't add new model families or features as more scaffolding packages. Finish and wire one at a time, or delete it.
3. Don't claim GPU support from provider enumeration. Record which hardware was actually tested, by whom, and when.
4. Never block the Swing EDT with model loading, inference or downloads; post results back with `SwingUtilities.invokeLater`.
5. Downloads go to temp files and are moved into place only when complete. Validate archive paths, sanitise model IDs used in paths, and never log Hugging Face tokens.
6. Pin dependency versions in `pom.xml`. Don't commit model weights, generated images or `target/`.
7. Tests must not write into the real home directory: use `@TempDir`, and point components that persist files at it (`CanvasPanel.setMaskDirectory`). `CanvasPanelTest` used to create `~/.jforge/canvas-masks` on every run.
8. A command named `validate` has to reject something. When you add a check that only parses or enumerates, say so in its output and in `TRUTH.md`.

## Git workflow and done

- Branch and open a PR unless the owner explicitly asks for a direct push to `main`.
- `mvn -B test -Dort.artifactId=onnxruntime` passes; if you touched inference, the app generates one image with a small model (SD Turbo) and you say so in the PR.
- If you touched `ui/`, `MainFrameTest` has to have run, not been skipped: the window once failed to construct on a branch whose whole suite was green.
- README describes only what works on `main`.
