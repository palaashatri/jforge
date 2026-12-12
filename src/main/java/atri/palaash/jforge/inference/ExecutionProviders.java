package atri.palaash.jforge.inference;

import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.util.List;
import java.util.Locale;

/** Chooses and enables an ONNX Runtime execution provider. */
public final class ExecutionProviders {

    /** Names accepted wherever a backend can be chosen. */
    public static final List<String> BACKENDS =
            List.of("auto", "cpu", "cuda", "tensorrt", "coreml", "directml", "openvino", "rocm");

    private static final java.util.Set<String> REPORTED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Native providers log through the environment's default logger, so the
     * environment must exist before a provider is probed. Without it the CoreML
     * probe aborts the whole process on macOS.
     */
    private static final class Environment {
        static final OrtEnvironment INSTANCE = OrtEnvironment.getEnvironment();
    }

    private ExecutionProviders() {
    }

    /**
     * @param backend user supplied name; null or blank means automatic
     * @return a name from {@link #BACKENDS}
     * @throws IllegalArgumentException for an unknown name
     */
    public static String normalize(String backend) {
        String name = backend == null ? "" : backend.trim().toLowerCase(Locale.ROOT);
        name = switch (name) {
            case "", "gpu" -> "auto";
            case "dml" -> "directml";
            default -> name;
        };
        if (!BACKENDS.contains(name)) {
            throw new IllegalArgumentException("Unknown backend '" + backend + "'. Use one of " + BACKENDS);
        }
        return name;
    }

    /** @return the first provider this runtime can enable for the request, or "cpu" */
    static String select(String backend) {
        String wanted = normalize(backend);
        if ("cpu".equals(wanted)) {
            return "cpu";
        }
        if ("auto".equals(wanted)) {
            String forced = System.getProperty("jforge.ep", "");
            if (!forced.isBlank()) {
                wanted = normalize(forced);
            }
        }
        Environment.INSTANCE.toString();
        for (String candidate : "auto".equals(wanted) ? platformPreference() : List.of(wanted)) {
            if ("cpu".equals(candidate)) {
                return "cpu";
            }
            try (OrtSession.SessionOptions probe = new OrtSession.SessionOptions()) {
                if (enable(probe, candidate)) {
                    return candidate;
                }
            }
        }
        if (!"auto".equals(wanted)) {
            System.out.println("[JForge] WARN: " + wanted + " is not available in this build; using CPU");
        }
        return "cpu";
    }

    private static List<String> platformPreference() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            return List.of("coreml");
        }
        if (os.contains("win")) {
            return List.of("tensorrt", "cuda", "directml", "openvino");
        }
        return List.of("tensorrt", "cuda", "rocm", "openvino");
    }

    /** Reflection keeps this compiling against the CPU-only artifact. */
    static boolean enable(OrtSession.SessionOptions options, String provider) {
        return switch (provider) {
            case "cpu" -> true;
            case "tensorrt" -> invoke(options, "addTensorrt", int.class, 0);
            case "cuda" -> invoke(options, "addCUDA", null, null);
            case "coreml" -> invoke(options, "addCoreML", null, null);
            case "directml" -> invoke(options, "addDirectML", int.class, 0);
            case "openvino" -> invoke(options, "addOpenVINO", String.class, "GPU")
                    || invoke(options, "addOpenVINO", String.class, "CPU");
            case "rocm" -> invoke(options, "addROCM", null, null);
            default -> false;
        };
    }

    private static boolean invoke(OrtSession.SessionOptions options, String method, Class<?> type, Object argument) {
        try {
            if (type == null) {
                options.getClass().getMethod(method).invoke(options);
            } else {
                options.getClass().getMethod(method, type).invoke(options, argument);
            }
            return true;
        } catch (java.lang.reflect.InvocationTargetException e) {
            // The method exists but the native provider would not start: say why.
            if (REPORTED.add(method)) {
                System.out.println("[JForge] " + method + " unavailable: " + e.getCause().getMessage());
            }
            return false;
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    static String displayName(String provider) {
        return switch (provider) {
            case "tensorrt" -> "TensorrtExecutionProvider";
            case "cuda" -> "CUDAExecutionProvider";
            case "coreml" -> "CoreMLExecutionProvider";
            case "directml" -> "DmlExecutionProvider";
            case "openvino" -> "OpenVINOExecutionProvider";
            case "rocm" -> "ROCMExecutionProvider";
            default -> "CPUExecutionProvider";
        };
    }
}
