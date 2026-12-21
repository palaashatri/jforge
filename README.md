# JForge

JForge is a local-first, JVM-based generative-media workstation for Windows,
macOS and Linux. It runs Stable Diffusion family models and Real-ESRGAN
upscaling through ONNX Runtime with automatic GPU execution-provider selection,
and ships a headless CLI and an embeddable Java API.

## Features

- **Text-to-image** with Stable Diffusion 1.5 and SD Turbo (SDXL Base/Turbo and SD 3.5 are wired but have not been run yet)
- **Image upscaling** with Real-ESRGAN, including before/after preview and overlapped tiling
- **Model management**: automatic Hugging Face discovery, one-click download with resume/retry, manual ONNX import and PyTorch → ONNX conversion
- **GPU acceleration**: picks the best available provider (CoreML, CUDA, TensorRT, DirectML, OpenVINO, ROCm) and falls back to CPU; force one with `-Djforge.ep=<provider>`
- **Desktop workspace** with a layered canvas, recent-generation history and per-step progress
- **Headless CLI** for generation, upscaling, video timelines, benchmarks, workflow validation, ComfyUI import/export and a local REST server
- **Embeddable Java API** for running the engine without any UI

No GPU execution provider has been exercised in a recorded run;
`java -jar jforge-universal.jar hardware` prints the evidence table.

## Screenshots

![Text-to-image workspace with prompt, settings and output tabs](assets/screenshots/imagine-workspace.png)

![Model manager listing the registered models and their download state](assets/screenshots/model-manager.png)

![Layered canvas workspace with the tool rail](assets/screenshots/canvas-workspace.png)

## Requirements

- Java 21 or later
- Maven 3.8+ (to build from source)
- macOS 10.15+ for CoreML acceleration; CUDA 12 + cuDNN for NVIDIA GPU acceleration
- Python 3.8+ (optional) for PyTorch → ONNX model conversion

## Build

```bash
# Universal build (CPU, plus CoreML on macOS)
mvn clean package -DskipTests -Dort.artifactId=onnxruntime

# NVIDIA GPU build (CUDA + TensorRT)
mvn clean package -DskipTests -Pgpu-windows   # Windows
mvn clean package -DskipTests -Pgpu-linux     # Linux

# Run the test suite
mvn -B test -Dort.artifactId=onnxruntime
```

## Run

```bash
# Run the desktop app from source
mvn clean compile exec:java
```

Pre-built fat JARs are published on GitHub Releases; running one without arguments opens the desktop app:

```bash
java -jar jforge-universal.jar
```

## Usage

The same engine is available without the UI:

```bash
# list registered models
java -jar jforge-universal.jar model list

# generate an image
java -jar jforge-universal.jar generate --model sd_v15_onnx --prompt "a cat" --negative "blurry" --cfg 7.5 --seed 42 --backend auto

# upscale an image
java -jar jforge-universal.jar upscale --model realesrgan --image photo.png
```

Embed it in Java:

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

## License

MIT. See [LICENSE](LICENSE).
