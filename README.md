# JForge

## Build / Run / Install

Requires Java 21+ and Maven 3.8+.

```bash
# Universal build (CPU, plus CoreML on macOS)
mvn clean package -DskipTests -Dort.artifactId=onnxruntime

# NVIDIA GPU build (CUDA + TensorRT)
mvn clean package -DskipTests -Pgpu-windows   # Windows
mvn clean package -DskipTests -Pgpu-linux     # Linux

# Run from source
mvn clean compile exec:java

# Run tests
mvn -B test -Dort.artifactId=onnxruntime
```

Pre-built fat JARs are published on GitHub Releases:

```bash
java -jar jforge-universal.jar
java -jar jforge-nvidia.jar
```

## License

MIT. See [LICENSE](LICENSE).
