package atri.palaash.jforge.workflow;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WorkflowGraph {
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @JsonProperty("id") private String id;
    @JsonProperty("name") private String name;
    @JsonProperty("nodes") private List<WorkflowNode> nodes;
    @JsonProperty("edges") private List<WorkflowEdge> edges;
    @JsonProperty("version") private String version;

    public record WorkflowEdge(@JsonProperty("from") String from, @JsonProperty("fromOutput") String fromOutput,
                               @JsonProperty("to") String to, @JsonProperty("toInput") String toInput) {}

    public WorkflowGraph() { this(UUID.randomUUID().toString(), "Untitled", new ArrayList<>(), new ArrayList<>(), "1.0"); }

    public WorkflowGraph(String id, String name, List<WorkflowNode> nodes, List<WorkflowEdge> edges, String version) {
        this.id = id != null ? id : UUID.randomUUID().toString();
        this.name = name != null ? name : "Untitled";
        this.nodes = nodes != null ? new ArrayList<>(nodes) : new ArrayList<>();
        this.edges = edges != null ? new ArrayList<>(edges) : new ArrayList<>();
        this.version = version != null ? version : "1.0";
    }

    public String id() { return id; }
    public String name() { return name; }
    public List<WorkflowNode> nodes() { return Collections.unmodifiableList(nodes); }
    public List<WorkflowEdge> edges() { return Collections.unmodifiableList(edges); }
    public String version() { return version; }

    public WorkflowNode addNode(String type, Map<String, Object> inputs) {
        WorkflowNode n = WorkflowNode.of(type, inputs);
        nodes.add(n);
        return n;
    }

    /** Adds a node as it is, keeping its id: an imported graph's links name nodes by it. */
    public WorkflowNode addNode(WorkflowNode node) {
        nodes.add(node);
        return node;
    }

    public void addEdge(String fromId, String fromOutput, String toId, String toInput) {
        edges.add(new WorkflowEdge(fromId, fromOutput, toId, toInput));
    }

    /**
     * What would stop this graph from being usable: at least one node, node
     * ids that are unique, and edges that join two nodes of the graph. Empty
     * when the graph is fine.
     */
    public List<String> validate() {
        List<String> problems = new ArrayList<>();
        Map<String, Integer> ids = new HashMap<>();
        for (WorkflowNode node : nodes) {
            if (node == null) {
                problems.add("a node entry is null");
                continue;
            }
            if (node.type() == null || node.type().isBlank()) {
                problems.add("node " + node.id() + " has no type");
            }
            ids.merge(node.id(), 1, Integer::sum);
        }
        ids.forEach((id, count) -> {
            if (count > 1) {
                problems.add("node id " + id + " is used " + count + " times");
            }
        });
        for (WorkflowEdge edge : edges) {
            if (edge == null) {
                problems.add("an edge entry is null");
                continue;
            }
            if (!ids.containsKey(edge.from())) {
                problems.add("edge starts at a node that is not in the graph: " + edge.from());
            }
            if (!ids.containsKey(edge.to())) {
                problems.add("edge ends at a node that is not in the graph: " + edge.to());
            }
        }
        if (nodes.isEmpty()) {
            problems.add("the graph has no nodes");
        }
        return problems;
    }

    public void saveTo(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        MAPPER.writeValue(file.toFile(), this);
    }

    public static WorkflowGraph loadFrom(Path file) throws IOException {
        return normalise(MAPPER.readValue(file.toFile(), WorkflowGraph.class));
    }

    public String toJson() throws IOException { return MAPPER.writeValueAsString(this); }

    public static WorkflowGraph fromJson(String json) throws IOException {
        return normalise(MAPPER.readValue(json, WorkflowGraph.class));
    }

    /** A file may say `"nodes": null`; work with empty lists from there. */
    private static WorkflowGraph normalise(WorkflowGraph graph) {
        if (graph != null) {
            if (graph.nodes == null) graph.nodes = new ArrayList<>();
            if (graph.edges == null) graph.edges = new ArrayList<>();
        }
        return graph;
    }
}
