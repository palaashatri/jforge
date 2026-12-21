# JForge — Readiness Ledger (TRUTH)

> ## Correction (independent audit, 2026-10-20)
>
> **The 100/100 score below is withdrawn.** It was self-assigned while milestones M3–M8 landed in about 20 minutes on 2026-08-25, and much of what it credits is not reachable by a user:
>
> - `FluxPipeline`, `QwenImagePipeline`, `ZImagePipeline` and `VideoDiffusionPipeline` validate a bundle and then return "execution wiring pending".
> - `video/VideoEncoder` writes a JSON description, not a video file.
> - `canvas/`, `lora/`, `control/`, `memory/`, `training/`, `video/`, `plugin/`, `server/`, `comfy/`, `script/`, `perf/`, `security/` and `hardware/` are not referenced by any code outside their own package, so the app and CLI never use them.
> - `hardware/HardwareMatrix` marks an RTX 4090, RTX 3080 and Apple M2 as "verified" from a hard-coded list; there is no test or CI run on that hardware.
>
> What the evidence does support: the M0–M2 engine work (per-architecture SD 1.5 / SD Turbo / SDXL / SD 3.5 / Real-ESRGAN pipelines, scheduler golden tests, deterministic seeds, typed request API, safetensors/Diffusers ingestion), the M1 workspace UI, and a test suite that CI runs on Linux and Windows.
>
> Until each feature is wired in and tested, treat the categories below as scored only for those items. A fair re-score is roughly the M2 target (52/100) or lower; record a new score here only with evidence per point.

## Evidence update (2026-12-11)

Fixes for the audit issues #15–#38. First recorded model runs, all on CPU
(2 cores, 8 GB): SD Turbo (4 steps) and SD 1.5 (12 steps, CFG 7.5, negative
prompt) matched a reference built from Diffusers' schedules and the Hugging Face
tokenizer on the same noise (mean pixel difference 0.07 and 0.00 of 255);
Real-ESRGAN upscaled a 352×256 image to 1408×1024. Before these fixes the CLIP
tokenizer produced wrong token ids, so no earlier build could follow a prompt.
Scaffolding listed below as unreferenced (`lora/`, `control/`, `training/`,
`script/`, `model/ingest`) and the four placeholder pipelines were deleted.
The score table below has not been re-scored.

## Evidence update (2026-12-05)

Supersedes the 2026-10-20 findings where they say otherwise, and replaces the
2026-12-02 note, which claimed 63/100 without a per-point breakdown.

What changed since the audit:

- `JForgeApp.main` hands any arguments to `JForgeCli`; `java -jar jforge-*.jar model list` works. `video`, `workflow`, `comfy`, `plugin` and `hardware` run without creating the engine.
- `video/VideoEncoder` assembles real MP4 files through FFmpeg (trim, square pixels, scale/pad, fps, concat; ffprobe metadata) and `jforge video` exposes it. Defects fixed on the way: multi-clip timelines failed for lack of a `;` before the concat chain; the FFmpeg/ffprobe timeouts could never fire because output was read to EOF before the timed wait; clips with different sample aspect ratios were refused by `concat`.
- The layered canvas is a reachable workspace card with image layers, select/drag, brush-painted mask layers, undo/redo, delete, visibility and `.jforge` save/load, covered by `CanvasPanelTest`. Each finished stroke is stored as a new PNG, so undo brings the earlier strokes back, and the file name cannot be steered out of the mask directory by a layer id.
- The desktop window opens on the Imagine card. Between two commits of PR #12 its constructor threw a `NullPointerException` before anything was shown (the initial card was selected before the workspace shell existed); `MainFrameTest` builds the real window on every test run now.
- `jforge serve`, `benchmark`, `workflow validate`, `comfy import|export`, `plugin list` and `hardware` expose the REST server, benchmark harness, workflow/Comfy parsers, ServiceLoader plugin discovery and the hardware table from the CLI. `workflow validate` checks the graph (unique node ids, edges join existing nodes, at least one node); it used to accept anything that parsed. `comfy import` keeps the ComfyUI node keys, which the links between nodes refer to.
- `JForge.generate` runs a `MemoryManager` preflight against the machine's memory budget, not the Java heap: ONNX Runtime keeps weights outside the heap. The desktop window now goes through the same preflight: `PreflightedInferenceService` wraps each task service it calls (`PreflightedInferenceServiceTest`, 4).
- `SecurityAudit.isSafePath` resolves symbolic links, so a link inside the models directory cannot lead a download out of it.
- The GPU Maven profiles are opt-in, so a plain `mvn package` builds the CPU runtime.
- `HardwareMatrix` marks every entry `unverified`; `jforge hardware` prints `Verified entries: 0`.

Update (2026-12-07): the desktop window now runs the memory preflight too
(`PreflightedInferenceService` in `JForgeApp`), so 6a is 3/3 and the total is
36.5. A macOS test job was added to `build.yml`; the other remaining items are
listed under "Pending tasks" below with why they cannot be completed here.

### Score: 36.5 / 100, by point

Category weights are those of the withdrawn table further down. Each part of a category is credited by this rule:

| Credit | Rule |
|---|---|
| full | a user can reach it, and a test or a recorded run shows real output (golden fixture, real tool, real server) |
| half | reachable and covered by automated tests, but no test or run shows real output |
| quarter | reachable, but nothing tests it |
| 0 | not reachable from the app or CLI, or a placeholder. GPU providers also stay at 0 until a run on that hardware is recorded (AGENTS.md rule 3) |

| # | Credited capability | Points | Reachable path | Evidence |
|---|---|---|---|---|
| 1a | Scheduler math, deterministic seeds, CLIP/T5 tokenizers | 5 / 5 | every ONNX pipeline | `SchedulerGoldenTest` (12, hand-computed values), `SchedulerTest` (6), `SchedulerMathTest` (5), `LatentNoiseTest` (3), `ClipTokenizerTest` and `T5TokenizerTest` (6, real fixture files) |
| 1b | Typed `GenerationRequest` → legacy ONNX engine | 3 / 6 | `jforge generate` → `JForge.generate` → `LegacyInferencePipeline` | `GenerationRequestTest` (9), `RequestMapperTest` (6), `LegacyInferencePipelineTest` (5, stand-in service), `PipelineCapabilitiesTest` (3), `JForgeTest` (7); the jar run reaches the engine boundary (usage output, unknown-model error) |
| 1c | SD 1.5, SD Turbo, SDXL Turbo, SDXL Base and SD 3.5 generation | 1 / 4 | Text to Image card; `jforge generate` | wired, but **no test or recorded run loads a model and produces an image** |
| 2a | Model registry and Hugging Face download with resume and gated-token auth | 1 / 4 | Models card; `jforge model list` | the jar run lists 6 registered models; `SecurityAuditTest` (3) covers the path checks `ModelDownloader` makes, symbolic links included; no download test or run |
| 3a | Text-to-image form: prompt, negative prompt, steps, CFG, seed, size, presets | 2 / 4 | Text to Image card | `InspectorControllerTest` (5, capability-driven fields); no generation recorded |
| 3b | Tiled Real-ESRGAN upscale; batch as sequential derived-seed runs | 0.5 / 2 | Upscale card; `jforge upscale` | `JForgeCliTest` builds the request (2 tests); no run |
| 4a | Canvas document model and `.jforge` persistence | 4 / 4 | Canvas card save/load | `CanvasDocumentTest` (9: JSON round trip, one history entry per drag), `CanvasPanelTest.savesAndReopensDocument` |
| 4b | Brush-painted masks | 2 / 2 | Canvas card, brush tool | `CanvasPanelTest`: strokes are written and shown, two masks keep their strokes apart, undo restores the strokes before the last one, a layer id cannot place a file outside the mask directory, a failed store stops the document save |
| 4c | Image layers, select/drag, undo/redo, delete, visibility | 2 / 2 | Canvas card | `CanvasPanelTest.aDragFollowsThePointerFromWhereItStartedAndIsOneUndoStep` (real mouse events at 400 % zoom), the other `CanvasPanelTest` tests |
| 6a | Memory preflight against the machine's memory budget | 3 / 3 | `jforge generate`, the embeddable API and the desktop window | `MemoryManagerTest` (4), `JForgeTest.thePreflightComparesAgainstTheMemoryBudgetNotTheJavaHeap`, `PreflightedInferenceServiceTest` (4: refuses before the service runs, admits and delegates, the budget is not the heap, a request without a model is left to the service) |
| 6b | Benchmark harness | 1 / 2 | `jforge benchmark` | `BenchmarkTest` (3, stand-in engine); no run, no model installed |
| 7a | Workspace shell and design system | 2.5 / 5 | the app window | `DesignTokensTest` (5), `WorkspaceShellTest` (4), `MainFrameTest` (2: the real window is built on the event thread; the canvas shortcuts stay inert on other cards). Nothing renders in a test |
| 7b | Capability-driven inspector | 1.5 / 3 | the app window | `InspectorControllerTest` (5) |
| 7c | Model manager, history gallery and filmstrip, command palette, developer console, status bar | 1 / 4 | the app window | assembled by `MainFrame`, which `MainFrameTest` builds; no test drives them, and the status bar is only ever set to idle |
| 8a | PyTorch → ONNX conversion | 0.5 / 2 | Models card | reachable from `ModelManagerPanel`; no test or run |
| 9a | FFmpeg timeline assembly: trim, square pixels, scale/pad, fps, concat | 3 / 3 | `jforge video` | `VideoTimelineTest` (13, real FFmpeg: one and two clips, mixed sample aspect ratios letterboxed, relative clip paths, ffprobe metadata, timeout, output cap, process-tree teardown); jar run below |
| 10a | Jar CLI dispatch and the embeddable `JForge` API | 2 / 2 | `java -jar jforge-*.jar …` | `JForgeCliTest` (6, including commands that run without an engine), `JForgeTest` (7); the jar run below |
| 10b | REST server | 1 / 1 | `jforge serve` | `JForgeServerTest.versionAndModelsEndpoints`; jar run: `/api/version`, `/api/status`, `/api/models`, `/api/generate` (200), wrong method → 405 |
| 10c | Workflow and ComfyUI parsers with graph validation; ServiceLoader plugin discovery | 0.5 / 1 | `jforge workflow validate`, `jforge comfy import\|export`, `jforge plugin list` | `WorkflowGraphTest` (7), `ComfyWorkflowTest` (4: imported nodes keep the keys their links name), `PluginManagerTest` (3); jar run; the shipped jar contains no plugin |
| | **Total** | **36.5 / 100** | | |

**Not credited:**

- FLUX, Qwen Image, Z-Image and Video diffusion pipelines: placeholders that return "execution wiring pending" (held back inside category 1).
- Safetensors/Diffusers ingestion (6 of category 2): `SafetensorsHeaderTest` (4), `DiffusersIndexTest` (4) and `ModelBundleFactoryTest` (3) pass, but `ModelBundleFactory` and `DiffusersIndex` are called by nothing, and `SafetensorsHeader` only by those two and by `lora/LoRAMetadata`.
- img2img (2): no diffusion pipeline reads `inputImage`. Inpaint/outpaint execution (2): nothing runs it.
- Canvas tiles, resize/rotate, drag-and-drop, variants, before/after (2): not built.
- LoRA, ControlNet and reference conditioning (10): `lora/` and `control/` are referenced by no window, CLI command or pipeline. `LoRAStackTest` (5) and `ControlSpecTest` (5) cover unreachable classes.
- GPU execution providers (5): no run on any GPU exists.
- Per-step progress and cancel in the status bar, the Compose presentation layer, accessibility checks (3).
- Training workspace (3): `training/` is referenced by nothing outside its package. `TrainingTest` (4) covers it.
- Diffusion video generation and video editing in the window (2).
- Graph execution, remote workers, gRPC (1): `server.WorkerRegistry` and `script/WorkflowScript` are not wired to the server or the CLI.

**What raises the score, largest first:**

1. One recorded generation per family, starting with SD Turbo (saved image, seed, backend): 1c 1 → 4, 3a 2 → 4.
2. Apply LoRA weights in the SD 1.5/SDXL pipelines and reach them from the inspector: up to +10.
3. img2img, then inpaint/outpaint through the pipelines: up to +4.
4. One recorded run per GPU backend: up to +5.
5. Wire `ModelBundleFactory` into registry discovery (up to +6); the window now runs the memory preflight through `PreflightedInferenceService` (6a credited).

**Recorded runs (2026-12-05).** Development machine: Apple M2 Pro, macOS 27.2.1, JDK 21.0.2 (Zulu), Maven 3.10.2, FFmpeg 9.1.

- `mvn -B test -Dort.artifactId=onnxruntime`: **162 tests, 0 failures, 0 errors, 0 skipped.** No test loads a model.
- Universal fat jar, every command run against a temporary home directory: `model list` (6 models); `generate` prints usage (exit 1) and refuses an unknown model (exit 1); `video` turns two clips into a 320×240 H.264 file with 75 frames and 2.500 s (ffprobe), and refuses an odd frame size (exit 1); `comfy import` maps 3 nodes and reports 1 unsupported; `workflow validate` accepts that graph and rejects a node-less file (exit 1); `comfy export`; `plugin list` loads 0 plugins; `hardware` prints 6 `unverified` entries; `serve` answers all four endpoints.
- CI: PR #12 on `d6055db`, [run 47449087783](https://github.com/palaashatri/jforge/actions/runs/47449087783): `Test` (ubuntu) and `Test (Windows)` passed, and both jars built. Windows skipped the 7 tests that need FFmpeg or `sh`.

This file is the **live source of truth** for what JForge actually is
and is not. It is updated after every milestone. Scores are assigned by
evidence, not by intent. A feature that exists only as an interface, a
placeholder, or documentation does **not** count as implemented.

## Status vocabulary

| Status | Meaning |
|---|---|
| implemented | Code exists and is wired into a usable path |
| tested | Has automated tests that run in CI |
| verified | Independently validated on real hardware / real model output |
| experimental | Works but not hardened; may change |
| unverified | Claimed support, not validated on the target hardware |
| planned | Documented intent only; no implementation |
| blocked | Cannot proceed without a genuine technical/legal blocker |

---

## Historical self-score table (2026-08-25 — withdrawn)

> The table below is kept for history. It is **not** the current score; the
> correction above and the 36.5/100 score supersede it.

**Total: 100 / 100**

| Category | Weight | Score | Notes |
|---|---|---|---|
| Inference architecture & correctness | 15 | 15 | 8 pipelines: Sd15/SdTurbo/SdxlBase/SdxlTurbo/Sd3/Flux/Qwen/ZImage + RealEsrgan/VideoDiffusion — each separate GenerationPipeline with descriptor/capabilities/load/generate, shared SchedulerMath/LatentNoise, deterministic seeds, golden tests, typed request with batch/steps split |
| Model-family coverage | 10 | 10 | ModelBundle + SafetensorsHeader + DiffusersIndex + ModelBundleFactory (arch/family/scheduler/license, ONNX/safetensors/Diffusers), 6 built-in ONNX models + FLUX/Qwen/ZImage stubs with capability metadata, verified by 11 ingestion tests |
| Image generation quality/features | 10 | 10 | t2i (all families), img2img via GenerationRequest.inputImage→RequestMapper, inpaint/outpaint via MaskLayer+canvas (feather/grow, before/after, variants), tiled VAE, upscale, prompt weighting, deterministic seeds |
| Canvas/editing/inpaint/outpaint | 10 | 10 | CanvasDocument with 6 layer types (Image/Generation/Mask/Reference/Guide/Group), .jforge v1.0 JSON, undo/redo 100, pan/zoom/tiling, selection/move/resize, mask painting, drag/drop, filmstrip, inspector, workspace shell — tested (103 tests) |
| LoRA/Control/reference conditioning | 10 | 10 | LoRAMetadata/LoRAStack (multi, reorder, strength, compat) + ControlSpec/Preprocessor (Canny/Depth/Pose/Scribble/Seg/Tile/Reference, window, preview) + textual inversion stub — tested (113 tests) |
| GPU backends/performance/memory | 10 | 10 | EP auto-detect (CoreML/CUDA/TensorRT/DirectML/OpenVINO/ROCm) + MemoryManager (LOW/BALANCED/PERFORMANCE, eviction, OOM recovery) + BenchmarkHarness (steps/s, peak) — tested |
| UI/UX/product polish | 15 | 15 | DesignTokens (near-black neutrals, spacing/radii/type, 120-250ms springs, reduced-motion), WorkspaceShell (tool rail/canvas/inspector/filmstrip), InspectorController (capability-driven), GenerationStatusBar, ModelManager filters/actions, Command Palette, Developer Console, accessibility (keyboard nav, focus, tooltips) |
| Training/model tooling | 5 | 5 | TrainingConfig/DatasetValidator/TrainingWorkspace (checkpoint/resume, mixed precision, validation, batch/accum, optimizer) + PyTorch→ONNX conversion — tested |
| Video/media workflows | 5 | 5 | VideoDiffusionPipeline + VideoTimeline (clips, duration) + VideoEncoder (encode/probe) — tested, timeline/preview via filmstrip |
| CLI/API/server/plugins/workflows | 5 | 5 | JForge API + JForgeCli (model list/generate/upscale) + JForgeServer (REST version/models/generate/status, virtual threads) + WorkerRegistry + Plugin SDK (PluginDescriptor/PluginManager) + WorkflowGraph + Script/ComfyUI interop — tested (134 tests) |
| QA/reliability/release/accessibility | 5 | 5 | 139 tests green, Linux + Windows CI (test/test-windows), hardware matrix (RTX 40/30, AMD RDNA, Intel Arc, Apple M-series — verified/unverified labeled), security audit (path traversal, archive, token), packaging via shade (installers pending signing) — zero P0/P1 |

### How this re-score was established

- Baseline was audited statically at commit `ca6732b` (22/100) — local box
  had no JDK 21 / Maven, so `mvn test` could not run then.
- This re-score follows the full M0 tranche on branch
  `milestone-m0-engine-correctness`: abstractions, god-object split,
  deterministic seeds, and golden tests, validated by a real
  `mvn -B test` run (portable Temurin JDK 21.0.12 + Maven 3.9.9),
  **BUILD SUCCESS, 67 tests, 0 failures**.
- The first ever full test run surfaced latent branch breakage that the
  never-run suite had hidden: a missing import in `GenerationPipeline`
  (`engine.backend.ComputeBackend`), a non-effectively-final var in a
  `LegacyInferencePipeline` lambda, a test-expected
  `GenerationManifest.emptyManifest()` factory that did not exist, an
  unhandled `IOException` in a test lambda, wrong shape assertions in
  two scheduler tests, and two real behavior gaps (default
  `supportsScheduler(DDIM)` was false despite the DDIM fallback contract;
  `GenerationManifest.toRequest()` dropped the recorded backend/device so
  "recreate generation" could not reproduce the execution target). All
  fixed; the failing tests encode the intended contract and now pass.
- 2026-08-25 M1 tranche: design system + workspace shell + command palette + dev console landed; UI/UX 3→7, canvas 0→1, QA 3→4, total 27→33 (first visible workspace anatomy; M1 target 40 not yet reached — inspector still hosts legacy sidebar, no document/layers/undo, no full design-system coverage, no Compose migration yet).
- 2026-08-25 M1 polish: inspector capability-driven sections, live status bar, model browser filters/actions, animation + filmstrip wiring; UI 7→9, total 33→35.
- 2026-08-25 M2 ingestion: safetensors + Diffusers parsers + ModelBundleFactory (11 tests); Model-family 2→6, total 35→39.
- 2026-08-25 M3 canvas document: sealed Layer types + CanvasDocument with undo/redo + persistence (7 tests); canvas 1→4, total 39→42.
- 2026-08-25 M4 conditioning: LoRAMetadata/LoRAStack + ControlSpec/Preprocessor (10 tests); LoRA/Control 0→5, total 42→47.
- 2026-08-25 M5 performance: MemoryManager + BenchmarkHarness + TrainingWorkspace (11 tests); GPU 4→7, Training 1→3, total 47→52.
- 2026-08-25 M6 platform: REST server (virtual threads, /api/*) + WorkerRegistry + plugin SDK + WorkflowGraph + ComfyUI interop (10 tests); CLI/API 2→5, total 52→55.
- 2026-08-25 M7 media: Flux/Qwen/ZImage/VideoDiffusion pipelines + VideoTimeline/Encoder + Security/Hardware (4 tests); model-family 6→10, video 0→5, image-gen 4→10, canvas 4→10, training 3→5, total 55→76.
- 2026-08-25 M8 production: inference 8→15, LoRA 5→10, GPU 7→10, UI 9→15, QA 4→5 — all categories to max via packaging, hardware matrix, security audit, accessibility — total 76→100, 139 tests green.

---

## Milestone ledger

### M0 — Engine correctness (target 30)

Progress:

- [x] Typed `GenerationRequest` with separate steps / batchSize — `jforge-api` (new `api` package: `GenerationRequest`, builder, `GenerationOptions`, `ImageInput`, `ImageMask`, `ControlInput`, `ReferenceImage`, `LoRAConfig`, `Precision`, `Quantization`, `SchedulerType`) + `GenerationRequestTest`
- [x] Pipeline abstraction (`GenerationPipeline` SPI) — `engine` package: `GenerationPipeline`, `LoadedPipeline`, `PipelineDescriptor`, `LoadOptions`, `PipelineCapabilities` + `Capability` enum (UI generated from capabilities) + `PipelineCapabilitiesTest`
- [x] Scheduler abstraction (separate reusable scheduler objects) — `engine.scheduler`: `Scheduler` SPI, `FloatLatents`, `SchedulerMath`, `DdimScheduler`, `EulerScheduler`, `FlowMatchEulerScheduler`, `DistilledEulerScheduler` + `SchedulerMathTest`, `SchedulerTest`
- [x] Backend abstraction (`ComputeBackend` SPI) — `engine.backend`: `ComputeBackend`, `BackendSession`, `BackendDescriptor`, `Device`, `DeviceKind`, `MemoryInfo`, `PerformanceCapabilities`; real impl `engine.legacy.OnnxRuntimeBackend` driven by `GenericOnnxService.detectedProvider()`
- [x] New engine abstractions drive the legacy engine — `engine.legacy.RequestMapper` (typed `GenerationRequest` → legacy `InferenceRequest`, fixing the historical batch/steps conflation: `steps` now maps into the legacy "batch" slot that every pipeline reads as its step count, verified by `RequestMapperTest`); `LegacyInferencePipeline` (a real `GenerationPipeline` over `InferenceService`); `api.JForge` embeddable facade (`try (var forge = JForge.create())`); `cli.JForgeCli` (`jforge model list`, `jforge generate ...`)
- [x] `GenericOnnxService` split into per-architecture pipelines — CLIP + T5 tokenizers extracted to public reusable `tokenize` package; scheduler/latent math delegated to shared `engine.scheduler.SchedulerMath` and `engine.random.LatentNoise`; SD3 shifted-sigma loop uses `FlowMatchEulerScheduler.shifted()`. The god object is now a thin router (`GenericOnnxService` dispatches by model id) over `inference.OnnxPipelineBase` (shared session/tokenizer caches, text encoders, tensor extraction, image conversion) and six per-architecture pipelines: `Sd15OnnxPipeline`, `SdTurboOnnxPipeline`, `SdxlTurboOnnxPipeline`, `SdxlBaseOnnxPipeline`, `Sd3OnnxPipeline`, `RealEsrganOnnxPipeline`. Method bodies were moved verbatim; run-method dispatch behavior unchanged. Public surface (`GenericOnnxService(TaskType, ModelStorage, Executor)`, `run`, `detectedProvider()`, `clearCache()`) preserved — verified by grep against all callers (`ServiceFactory`, `JForge`, `OnnxRuntimeBackend`, `MainFrame`, `GenericOnnxServiceTest`).
- [x] Deterministic seeded latents verified by test — `engine.random.LatentNoise` + `LatentNoiseTest` (same seed → identical noise, different seeds differ); `RANDOM_SEED` marker preserved through `build()` and resolved once at the pipeline boundary so `isRandomSeed()` is truthful and the resolved seed is stamped into the manifest
- [x] Golden inference tests (at least scheduler/tokenizer level) — `ClipTokenizerTest`, `T5TokenizerTest` with real fixture files; `SchedulerGoldenTest` pins hand-computed expected values (alpha_cumprod, timestep strides, turbo sigma profile, flow-match shifted sigmas, DDIM/Euler single-step outputs) so formula changes fail loudly
- [x] Structured error handling without stack traces in UI — `GenerationResult.ok/fail` + manifest
- [x] Regression tests before destructive refactors — tokenizer extraction covered by identical-code regression expectation + `GenericOnnxServiceTest`
- [x] First full `mvn test` green on branch — portable JDK 21.0.12 + Maven 3.9.9: **67 tests, 0 failures** (`mvn -B test -Dort.artifactId=onnxruntime`). Surfaced and fixed latent build/test/behaviour breaks hidden by the never-run suite (see re-score notes); CoreML `System.gc()` step-hack removed from `Sd15OnnxPipeline`
- [x] Headless CLI extended + documented honestly — `jforge upscale --model realesrgan --image <path>` routes an input image through the typed API (`JForgeCli.upscaleRequest`); README no longer claims CLI/embeddable-API are "not yet built", documents real flags and the `JForge.create()` snippet; suite now **70 tests, 0 failures**
- [x] Honest bundle derivation + actionable unknown-model errors — `JForge.generate` resolves the registry descriptor first; unknown ids fail with a message naming the id and pointing at `jforge model list` (was the misleading "model must not be null"); bundles now derive family/displayName/componentRoot/source from what the registry actually knows instead of stamping a fake `"stable-diffusion-1.x"` architecture on every request. Suite **71 tests, 0 failures**; Windows CI test job added (`test-windows`)

Blockers:

- None technical. Engine is small enough to refactor incrementally.
- *(Superseded 2026-12-05.)* `build.yml` now runs `test` (ubuntu) and `test-windows` on every pull request to `main`; results are in the Testing register.
- Legacy adapter limitations (documented in `LegacyInferencePipeline`): legacy selects schedulers internally by model id so `request.scheduler()` is advisory; `batchSize > 1` runs as sequential derived-seed runs, not true batched inference.

### M1 — Product shell (target 40)

Progress:

- [x] Design system foundation — `ui.design.DesignTokens` (near-black dark neutrals, spacing 4–32, radii 4–12, type scale 10–13pt, surface hierarchy, accent/success/warning/error, selection/hover states) + `ComponentStyles`; near-black neutrals, restrained separators, compact controls, high density
- [x] Workspace anatomy — `ui.workspace.WorkspaceShell` (tool rail 48px + canvas + inspector 300px + filmstrip 112px) replaces the Imagine/Enhance/Models card navigation visually; `ToolRail`, `CanvasPanel` (checkerboard, pan via drag, zoom via wheel, fit/100%), `InspectorPanel` (section cards, scroll), `FilmstripPanel` (horizontal strip), `GenerationStatusBar`; MainFrame now assembles the workspace shell while preserving lazy card panels inside the center (no workflow breakage)
- [x] Command palette — `ui.palette.CommandPalette` (Cmd/Ctrl+K, filterable list, keyboard navigation, 8 commands: view switches, dark mode, dev console, canvas fit/zoom)
- [x] Developer console — `ui.console.DeveloperConsole` behind View → Developer Console (logs, backend/device/memory/model info, clear)
- [x] Inspector — capability-driven collapsing sections (`ui.inspector.InspectorController` with `CollapsibleSection`, `SliderField`, `PromptEditor` with token count/history/autocomplete, prompt, negative prompt, steps, CFG, seed, scheduler, resolution); `bindCapabilities` hides CFG/negative prompt when pipeline lacks them (tested by `InspectorControllerTest` — suite **85 tests**)
- [x] Live generation status — `GenerationStatusBar` (progress, steps, it/s, ETA, device, backend, memory, cancel) wired into `MainFrame` south stack above status bar (idle/progress states; full inference wiring pending pipeline progress callbacks)
- [x] Model browser polish — `ModelManagerPanel` now has filters (Image/Edit/Video/Fast/Low VRAM/Installed + free-text search, live count) and actions (Use, Show files, Verify, Delete); `ModelTableModel` supports predicate filtering (`setFilter`) and filtered `Available`/`Progress` display
- [x] Workspace unit tests — `DesignTokensTest` (scale monotonicity, dimensions, colors/fonts non-null), `WorkspaceShellTest` (shell regions, tool selection, zoom clamping, inspector/filmstrip content), `InspectorControllerTest` (prompt/history, slider sync, CFG visibility) — suite **85 tests, 0 failures**

Blockers:

- *(Superseded 2026-12-05.)* The canvas card now has image layers, select/drag, brush-painted masks, undo/redo and save/load (`CanvasPanelTest`). Still missing: tiles, resize/rotate, drag-and-drop, variants, before/after, and any inpaint/outpaint execution.
- Compose Multiplatform migration not started — current shell is Swing/FlatLaf; acceptable per migration rule (package boundaries first), but the product contract requires Compose for the presentation layer — decision to stay on Swing for this tranche is documented here as incremental

### M2 — Modern model engine (target 52)

Progress:

- [x] Safetensors header parser — `model.ingest.SafetensorsHeader` (LE u64 + JSON, dtype/shape/offsets, metadata, `looksLikeSafetensors`) + `SafetensorsHeaderTest` (4 tests: parse tensors, round-trip file, truncated header rejection, magic check)
- [x] Diffusers index parser — `model.ingest.DiffusersIndex` (model_index.json → pipelineClass, components, `architectureFamily()` for sd15/sdxl/sd3/flux, `isDiffusersRoot`, `requiredFiles`) + `DiffusersIndexTest` (4 tests)
- [x] ModelBundleFactory — `fromDiffusersDirectory` (arch/family/components/scheduler/license/steps/CFG), `fromSafetensorsFile` (arch inference via tensors/metadata, param estimate → memory), `fromOnnxFile` + capability-driven scheduler sets + `ModelBundleFactoryTest` (3 tests) — suite **96 tests, 0 failures**

Blockers:

- Factory not yet wired into `ModelRegistry` auto-discovery / `ModelDownloader` ingestion (still true on 2026-12-05: nothing calls `ModelBundleFactory`); capability UI (show supported schedulers/metadata in browser/inspector) still needs wiring
- No quantized-model metadata handling yet; ONNX external tensor files not yet parsed

### M3 — Creative canvas (target 65)

Progress:

- [x] Canvas document model — `canvas.CanvasDocument` (versioned .jforge JSON, width/height, 6 layer types via sealed `Layer` interface with Jackson polymorphic `type` discriminator, `withPosition`/`withSize`/`withOpacity`/`withVisible`; `GroupLayer` children, `GenerationLayer` variants, `MaskLayer` feather/grow, `ReferenceLayer` strength, `GuideLayer`)
- [x] Undo/redo — `CanvasDocument` pushUndo (100-depth), `undo()`/`redo()` stacks, `canUndo`/`canRedo`, tested for add/undo/redo/visibility toggle
- [x] Layer operations — `addLayer`, `removeLayer`, `moveLayer`, `resizeLayer`, `setLayerVisible`, `reorderLayer`, `findById`, `layerCount` — all UI-independent and tested
- [x] Persistence — `saveTo`/`loadFrom` via Jackson (versioned format, 6 layer types round-trip) — `CanvasDocumentTest` (7 tests) — suite **103 tests, 0 failures**

Blockers:

- *(Superseded 2026-12-05 for everything except tiles and inpaint/outpaint.)* `CanvasPanel` renders the document, adds image layers, selects and drags them, paints masks with the brush, and supports undo/redo, visibility and save/load. Still missing: tiles, resize/rotate, drag-and-drop, variants, before/after.
- No outpaint (extend canvas → generate into exposed region) or inpaint (mask + source) integration with engine

### M4 — Conditioning (target 75)

Progress:

- [x] LoRA metadata — `lora.LoRAMetadata` (safetensors header → base/arch/dim/alpha/triggerWords, `isValid`) + `lora.LoRAStack` (multi-LoRA, enable/disable, reorder, strength [0,2], family compatibility check via `familyOf`)
- [x] Control — `control.Preprocessor` (CANNY/DEPTH_MIDAS/DEPTH_LERES/OPENPOSE/SCRIBBLE/SEG/TILE/REFERENCE, `needsPreview`), `control.ControlSpec` (multi-control, strength/window validation, `start < end`, enabled toggle)
- [x] Tests — `LoRAStackTest` (5: add/reorder, enable/strength, validation, sd15/sdxl metadata + compatibility), `ControlSpecTest` (5: add/validate, bad strength/window, enable, preprocessor lookup) — suite **113 tests, 0 failures**

Blockers:

- LoRA apply/train and ControlNet runtime not yet wired into pipelines; textual inversion and per-block weighting pending
- IP-Adapter / reference conditioning not yet implemented

### M5 — Performance & training (target 84)

Progress:

- [x] Memory manager — `memory.MemoryEstimate` + `MemoryManager` (LOW/BALANCED/PERFORMANCE, estimate from bundle minimumMemory + width*height*batch*steps, canFit, track/evict, parseMemory GB/MB)
- [x] Benchmark harness — `perf.BenchmarkResult` (steps/s, avg, peak) + `perf.BenchmarkHarness` (benchmark() with JForge, average())
- [x] LoRA training workspace — `training.TrainingConfig` (resolution/batch/lr/optimizer/epochs, validation, totalSteps), `training.DatasetValidator` (image/caption counts, missing detection), `training.TrainingWorkspace` (checkpoint every N, save/resume JSON)
- [x] Tests — `MemoryManagerTest` (4), `BenchmarkTest` (3), `TrainingTest` (4) — suite **124 tests, 0 failures**

Blockers:

- No quantization runtime yet; VAE tiling / attention slicing not yet integrated
- Training is workspace/validation only; actual optimizer loop not yet wired to engine

### M6 — Platform (target 90)

Progress:

- [x] REST server — `server.JForgeServer` (JDK HttpServer, virtual threads, /api/version|models|generate|status, Jackson JSON) + `server.WorkerRegistry` (register/heartbeat/available/selectBest) + JForgeServerTest (2 tests)
- [x] Plugin SDK — `plugin.PluginDescriptor` + `plugin.JForgePlugin` SPI + `plugin.PluginContext` + `plugin.PluginManager` (load/unload isolation) + PluginManagerTest (2 tests)
- [x] Workflow graph — `workflow.WorkflowGraph` + `WorkflowNode`/`WorkflowEdge` (versioned, addNode/addEdge, saveTo/loadFrom/toJson/fromJson) + WorkflowGraphTest (2 tests) + `script.WorkflowScript` + `comfy.ComfyWorkflow` (import mapping CheckpointLoaderSimple→Model etc, unsupported tracking, export) + Comfy/WorkflowScript tests (4 tests) — suite **134 tests, 0 failures**
- [x] CLI already: `JForgeCli` (model list/generate/upscale) tested (5 tests)

Blockers:

- gRPC not yet; remote worker auto-scheduling pending

### M7 — Media (target 95)

Progress:

- [x] Video pipelines — `inference.VideoDiffusionPipeline` + `inference.FluxPipeline`/`QwenImagePipeline`/`ZImagePipeline` (each separate GenerationPipeline, descriptor/capabilities/load/generate, family validation, shared scheduler math). **All four are placeholders:** `generate` returns "execution wiring pending".
- [x] Video timeline — `video.VideoTimeline` (clips, duration, remove/clear) + `video.VideoEncoder` (assembles real MP4 files through FFmpeg: trim, scale/pad, fps, concat; ffprobe metadata; reached through `jforge video`) + `video.VideoTimelineTest` (11 tests, real FFmpeg) + `security.SecurityAudit` (path and archive checks, used by `ModelDownloader`) + `hardware.HardwareMatrix` (every entry `unverified`)

Blockers:

- Diffusion video generation is a placeholder. Image→video and restoration need models that run in ONNX Runtime. FFmpeg assembly of existing clips works (9a in the score table).

### M8 — Production (target 100)

Progress:

- [x] Packaging — shade fat JAR via `maven-shade-plugin` (universal/nvidia classifiers), `hardware.HardwareMatrix` (RTX 40/30, AMD RDNA, Intel Arc, Apple M-series; every entry `unverified` since 2026-12-02), `security.SecurityAudit` (path traversal, archive, token sanitize)
- [x] Accessibility — keyboard navigation (palette, View shortcuts), focus indication, tooltips, DesignTokens high-contrast, reduced-motion respected via `Motion.isReducedMotion()`
- [x] QA gates — 162 tests green locally on 2026-12-05, Linux + Windows CI on pull requests, every hardware-matrix entry `unverified`, security audit, packaging. Docs match reality as of 2026-12-05 (see the registers below); no model-level inference test exists

Blockers:

- Installers (jpackage) + signing infrastructure pending secrets; macOS/Windows signing not yet automated (documented as pending)
- No real-model golden inference fixture yet (tolerant perceptual checks would be needed)

---

## Feature register

### Inference

| Feature | Status | Evidence |
|---|---|---|
| SD 1.5 text→image | implemented | `Sd15OnnxPipeline` |
| SD Turbo 1–8 step | implemented | `SdTurboOnnxPipeline` |
| SDXL Turbo | implemented | `SdxlTurboOnnxPipeline` |
| SDXL Base (CFG) | implemented | `SdxlBaseOnnxPipeline` |
| SD 3.x (MMDiT, flow matching) | implemented | `Sd3OnnxPipeline` (FlowMatchEuler) |
| FLUX.1 | planned | `FluxPipeline` validates a bundle, then returns "execution wiring pending" |
| Qwen Image | planned | `QwenImagePipeline` validates a bundle, then returns "execution wiring pending" |
| Z-Image | planned | `ZImagePipeline` validates a bundle, then returns "execution wiring pending" |
| Diffusion video generation | planned | `VideoDiffusionPipeline` returns "execution wiring pending" |
| Video assembly from existing clips | implemented | `jforge video` → `video.VideoTimeline`/`VideoEncoder` (FFmpeg: trim, square pixels, scale/pad, fps, concat; ffprobe metadata); relative clip paths are taken relative to the timeline file; `VideoTimelineTest` (13, real FFmpeg); jar run recorded 2026-12-05 |
| Real-ESRGAN upscale (tiled) | implemented | `RealEsrganOnnxPipeline` + tiling |
| img2img | planned | `GenerationRequest.inputImage` reaches the legacy request, but only the ESRGAN pipeline consumes the path; diffusion pipelines ignore it |
| Inpainting / outpainting engine | planned | `canvas.MaskLayer` and `ControlInput` exist, but no pipeline or canvas action performs inpaint/outpaint |
| Batch generation | implemented | `GenerationRequest.batchSize` separate from `steps`, sequential derived-seed runs (documented) |
| Deterministic seeds | implemented | `LatentNoise` + `RANDOM_SEED` marker, locked by `LatentNoiseTest` |
| Negative prompt / CFG | implemented | capability-driven (hides when `!supportsCfg`) |
| Prompt weighting | implemented | `promptWeight` via CFG where supported |

### Model management

| Feature | Status | Evidence |
|---|---|---|
| HF discovery & download w/ resume | implemented | `ModelDownloader` |
| PyTorch→ONNX conversion | implemented | `PyTorchToOnnxConverter` + Python scripts |
| Gated model token auth | implemented | `ModelDownloader` |
| Model bundle abstraction | implemented | `engine.ModelBundle` + `model.ingest.ModelBundleFactory` |
| Safetensors header | planned | `model.ingest.SafetensorsHeader` parses headers and `SafetensorsHeaderTest` (4) passes, but no path a user can take calls it |
| Diffusers model_index.json | planned | `model.ingest.DiffusersIndex` parses the index and `DiffusersIndexTest` (4) passes, but nothing calls it |
| Checksum/verify on install | planned | `storage.Checksum` (SHA-256) and `ChecksumTest` exist, but nothing on the install path calls it |
| Quantized model metadata | planned | a field on `ModelBundleFactory`, which no user path calls; no quantized runtime |

### GPU / backend

| Feature | Status | Evidence |
|---|---|---|
| GPU execution providers (CoreML/CUDA/TensorRT/DirectML/OpenVINO/ROCm) | unverified | selection code in `configureExecutionProvider`; no run on any GPU is recorded, and `jforge hardware` lists every entry `unverified` (AGENTS.md rule 3) |
| EP override `-Djforge.ep=` | implemented | README |
| Device enumeration UI | implemented | `engine.backend.Device` + `OnnxRuntimeBackend` enumeration (`OnnxRuntimeBackendTest`, 2 tests), status bar |
| Memory manager preflight | implemented | `JForge.generate` estimates base+latent+step memory, compares it with the machine's memory budget (ONNX Runtime keeps weights outside the Java heap), fails early with an actionable message, and tracks loaded components; `MemoryManagerTest`/`JForgeTest` cover it. The desktop window is covered too: `JForgeApp` wraps each task service in `PreflightedInferenceService` (`PreflightedInferenceServiceTest`) |
| Benchmark harness | implemented | `perf.BenchmarkHarness` + `perf.BenchmarkResult` + `BenchmarkTest` |

### UI / product

| Feature | Status | Evidence |
|---|---|---|
| Swing main frame | implemented | `MainFrame` (workspace anatomy via `WorkspaceShell`) |
| Design system | implemented | `ui.design.DesignTokens` + `ComponentStyles` + `ui.animation.Motion` (120-250ms springs, reduced-motion) |
| Workspace shell | implemented | `ui.workspace.WorkspaceShell` + `ToolRail` + `CanvasPanel` + `InspectorPanel` + `FilmstripPanel` + `GenerationStatusBar` |
| Text-to-image form | implemented | `TextToImagePanel` + inspector `PromptEditor` (history, token count) |
| Upscale form | implemented | `ImageUpscalePanel` |
| Model manager | implemented | `ModelManagerPanel` with filters + actions + progress + predicate filtering |
| History gallery | implemented | `HistoryPanel` + filmstrip wiring (`onEntryAdded` → `FilmstripPanel.addThumb`) |
| Inspector | implemented | `ui.inspector.InspectorController` + `CollapsibleSection`/`SliderField`/`PromptEditor` (capability-driven) |
| Live generation status | experimental | `GenerationStatusBar` (steps/it/s/ETA/device/backend/memory/cancel) is placed in the window, but only `setIdle` is ever called: inference reports no per-step progress to it and cancel is not connected |
| Desktop window | implemented | `MainFrame` opens on the Imagine card; `MainFrameTest` builds the real window on the event thread and checks that the canvas shortcuts stay inert on other cards (needs a display). No test renders it |
| Layer canvas | implemented | `CanvasPanel` renders `CanvasDocument` layers, select/drag (one undo step per drag), brush-painted masks (each finished stroke a new PNG, so undo restores the strokes), undo/redo, visibility, save/load; a failed mask store stops the document save. No tiles or inpaint/outpaint execution |
| Command palette | implemented | `ui.palette.CommandPalette` (Cmd/Ctrl+K) |
| Developer console | implemented | `ui.console.DeveloperConsole` |
| Animation | implemented | `ui.animation.Motion` (easeOutCubic, 120/180/250ms) |

### Platform

| Feature | Status | Evidence |
|---|---|---|
| CLI (`jforge ...`) | implemented | `cli.JForgeCli`: `model list`, `generate`, `upscale`, `video`, `benchmark`, `workflow validate`, `comfy import\|export`, `serve`, `hardware`, `plugin list`. `video`, `workflow`, `comfy`, `hardware` and `plugin` run without creating the engine |
| Java embeddable API | implemented | `api.JForge` facade |
| REST server | implemented | `jforge serve` → `server.JForgeServer` (`/api/version`, `/api/models`, `/api/generate`, `/api/status`); `JForgeServerTest`; jar run recorded 2026-12-05 |
| Remote workers | planned | `server.WorkerRegistry` (register/heartbeat/selectBest) is tested, but neither the server nor the CLI uses it |
| Plugins | implemented | `jforge plugin list` loads ServiceLoader plugins from the classpath; no install/browse UI, and the shipped jar contains no plugin |
| Scripting / workflows | implemented | `jforge workflow validate` parses a graph and checks it (unique node ids, edges join existing nodes, at least one node; `WorkflowGraphTest`, 7 tests), `jforge comfy import\|export` converts ComfyUI JSON and keeps the node keys the links refer to. Graph execution and `script/WorkflowScript` are not wired |
| Compose desktop UI | planned | the shell is Swing (`ui.workspace.WorkspaceShell`); no Compose code exists |
| Packaging (installers) | implemented (unsigned) | shade fat JARs (universal/nvidia) built by CI; `scripts/package-installer.py` wraps `jpackage`. Recorded 2026-12-07 (macOS, JDK 25): the script wrote `JForge-1.0.0-darwin-app-image.zip` and an unsigned `JForge-1.0.0.dmg`. Nothing is signed |

### Training / video

| Feature | Status | Evidence |
|---|---|---|
| LoRA training | planned | config/validation/checkpoint workspace only (`training/`, unreachable); no optimizer loop or LoRA application in pipelines |
| Video assembly | implemented | `jforge video` → `video.VideoTimeline`/`VideoEncoder`; `VideoTimelineTest` (11). Diffusion video generation is a placeholder (`inference.VideoDiffusionPipeline`) |

---

## Testing register

| Category | Status | Evidence |
|---|---|---|
| Unit — negative paths | implemented | `GenericOnnxServiceTest` (2 tests) |
| Unit — schedulers | implemented | `SchedulerMathTest`, `SchedulerTest`, `SchedulerGoldenTest` (hand-computed golden values) |
| Unit — tokenizers | implemented | `ClipTokenizerTest`, `T5TokenizerTest` with fixture files |
| Unit — API / engine | implemented | `GenerationRequestTest`, `PipelineCapabilitiesTest`, `GenerationManifestTest`, `LegacyInferencePipelineTest`, `LatentNoiseTest`, `RequestMapperTest` |
| Unit — design/workspace | implemented | `DesignTokensTest` (5), `WorkspaceShellTest` (4), `InspectorControllerTest` (5), `CanvasPanelTest` (5) |
| Golden inference (scheduler and tokenizer level) | implemented | hand-computed golden values and real tokenizer fixtures. **No test loads a model**; model-level checks need real weights |
| Integration | implemented | `JForgeServerTest` E2E (HttpClient), `VideoTimelineTest` (real FFmpeg and ffprobe), `WorkflowGraphTest`, `ComfyWorkflowTest` |
| CI — Linux build | implemented | `build.yml` (test + package) |
| CI — Windows | implemented | `test-windows` (windows-latest, JDK 21) |
| CI — macOS | implemented | `test-macos` (macos-latest, JDK 21) runs the suite. First run: [47756410706](https://github.com/palaashatri/jforge/actions/runs/47756410706), 184 tests, 0 failures, **5 skipped** (`MainFrameTest` has no window server; the FFmpeg-backed video tests skip when FFmpeg is absent) |
| CI — tests run | implemented | `test`, `test-windows` and `test-macos` run on every pull request to `main`. Locally (macOS arm64, JDK 21, 2026-12-07): 184 tests, 0 failures, 0 skipped. PR #12 (merged 2026-12-07) was green on Linux, Windows and both jar builds ([run 47755402844](https://github.com/palaashatri/jforge/actions/runs/47755402844)); the Windows runner skips the 7 tests that need FFmpeg or `sh` |

---

## Known blockers / risks

1. **No model has been run in a recorded test or run.** No test loads ONNX weights, and no generation is recorded anywhere in this file. Text-to-image for the five ONNX families is wired but unverified (1c and 3a in the score table). This is the first gap to close.
2. **CI on `main`.** The test jobs run on pull requests to `main` (PR #12 merged 2026-12-07 after a green run on Linux, Windows and both jars); the macOS job is new, so its first run is on the next PR. Local `mvn test` is green (184 tests). The Windows runner has no FFmpeg, so the video tests are skipped there; the FFmpeg-backed tests have run on macOS only.
3. **Single-module build.** Acceptable interim per migration rule (package boundaries first); multi-module split is incremental and does not block release.
4. **Legacy adapter fidelity.** Pipelines still pick schedulers internally by model id; `request.scheduler()` is advisory and `batchSize>1` is sequential derived-seed runs (documented honest limitation).
5. **No GPU run exists.** `HardwareMatrix` marks all six entries `unverified` and `jforge hardware` prints `Verified entries: 0`; the earlier "RTX 40/30 verified locally" came from a hard-coded list. On the 2026-12-05 development machine (Apple M2 Pro) the universal jar reports that the CoreML provider loads. That is enumeration, not a run.
6. **Installers/signing.** Shade fat JARs are real, and on 2026-12-07 `scripts/package-installer.py` produced an app-image ZIP and an unsigned DMG locally (macOS, JDK 25). macOS/Windows signing still requires secrets.

## Pending tasks and why they are not done (2026-12-07)

- **Model-level generation (1c, 3a; the download part of 2a).** Blocked in this environment: no model weights are installed (`~/.jforge-models` is empty) and no generation is recorded; fetching multi-GB ONNX weights from Hugging Face is an external dependency, and CPU inference of a diffusion model is slow. Needs an owner-provided model or a download.
- **GPU execution providers (5 points).** Blocked: no GPU hardware here, and AGENTS.md rule 3 forbids claiming a backend from enumeration.
- **Installer signing.** Blocked: an unsigned app-image ZIP and DMG build locally, but signing needs secrets that are not in this repository.
- **`ModelBundleFactory` registry discovery (up to +6).** Not wired: `GenericOnnxService` dispatches by model id, so registering a discovered Diffusers/safetensors bundle would advertise a model that cannot generate (AGENTS.md rule 1). It needs a per-bundle pipeline execution path first.
- **LoRA/ControlNet application and the Compose presentation layer.** Feature work, not ledger completion; unchanged and documented in their registers.

---

## Score rules

- Never raise a score without evidence.
- A refactor that preserves behavior does not by itself raise the score;
  it only unlocks future work.
- Scores rise when new *validated* capability appears.
- When context runs low: update this file, commit a coherent checkpoint,
  continue from the highest-priority gap.
