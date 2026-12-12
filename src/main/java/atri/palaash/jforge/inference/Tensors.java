package atri.palaash.jforge.inference;

import ai.onnxruntime.OnnxJavaType;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.ShortBuffer;
import java.util.Map;
import java.util.Set;

/** Direct-buffer tensors that match whatever element type a model declares. */
final class Tensors {

    private Tensors() {
    }

    static OnnxJavaType inputType(OrtSession session, String input) throws OrtException {
        return ((TensorInfo) session.getInputInfo().get(input).getInfo()).type;
    }

    /** A float tensor in the input's own precision (float32 or float16). */
    static OnnxTensor floats(OrtEnvironment env, OrtSession session, String input,
                             float[] data, long... shape) throws OrtException {
        OnnxJavaType type = inputType(session, input);
        if (type == OnnxJavaType.FLOAT16) {
            ByteBuffer bytes = direct(data.length * 2);
            ShortBuffer halves = bytes.asShortBuffer();
            for (float value : data) {
                halves.put(Float.floatToFloat16(value));
            }
            return OnnxTensor.createTensor(env, bytes, shape, OnnxJavaType.FLOAT16);
        }
        if (type == OnnxJavaType.INT64 || type == OnnxJavaType.INT32) {
            long[] rounded = new long[data.length];
            for (int i = 0; i < data.length; i++) {
                rounded[i] = Math.round(data[i]);
            }
            return integers(env, session, input, rounded, shape);
        }
        FloatBuffer buffer = direct(data.length * 4).asFloatBuffer();
        buffer.put(data).flip();
        return OnnxTensor.createTensor(env, buffer, shape);
    }

    static OnnxTensor integers(OrtEnvironment env, OrtSession session, String input,
                               long[] data, long... shape) throws OrtException {
        if (inputType(session, input) == OnnxJavaType.INT32) {
            IntBuffer buffer = direct(data.length * 4).asIntBuffer();
            for (long value : data) {
                buffer.put((int) value);
            }
            buffer.flip();
            return OnnxTensor.createTensor(env, buffer, shape);
        }
        LongBuffer buffer = direct(data.length * 8).asLongBuffer();
        buffer.put(data).flip();
        return OnnxTensor.createTensor(env, buffer, shape);
    }

    /** One output of a run, copied into a flat array with its shape. */
    record Output(float[] data, long[] shape) {
    }

    static Output run(OrtSession session, Map<String, OnnxTensor> inputs, String output) throws OrtException {
        try (OrtSession.Result result = session.run(inputs, Set.of(output))) {
            return read((OnnxTensor) result.get(0));
        }
    }

    static Output read(OnnxTensor tensor) {
        FloatBuffer buffer = tensor.getFloatBuffer();
        if (buffer == null) {
            throw new IllegalStateException("Model output is not a floating point tensor");
        }
        float[] data = new float[buffer.remaining()];
        buffer.get(data);
        return new Output(data, tensor.getInfo().getShape());
    }

    private static ByteBuffer direct(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }
}
