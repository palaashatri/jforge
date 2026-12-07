package atri.palaash.jforge.workflow;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowGraphTest {
    @Test void buildAndSerialize(@TempDir Path tmp) throws Exception {
        WorkflowGraph g = new WorkflowGraph();
        var n1 = g.addNode("Prompt", Map.of("text", "a cat"));
        var n2 = g.addNode("Model", Map.of("id", "sd15"));
        g.addEdge(n1.id(), "output", n2.id(), "prompt");
        assertEquals(2, g.nodes().size());
        assertEquals(1, g.edges().size());
        String json = g.toJson();
        assertTrue(json.contains("Prompt"));
        WorkflowGraph loaded = WorkflowGraph.fromJson(json);
        assertEquals(2, loaded.nodes().size());
        Path file = tmp.resolve("wf.json");
        g.saveTo(file);
        assertTrue(Files.exists(file));
        WorkflowGraph fromFile = WorkflowGraph.loadFrom(file);
        assertEquals(g.id(), fromFile.id());
    }

    @Test void emptyGraph() {
        WorkflowGraph g = new WorkflowGraph();
        assertNotNull(g.id());
        assertEquals(0, g.nodes().size());
    }

    // ── validation ────────────────────────────────────────────────────────────

    @Test void aWellFormedGraphHasNoProblems() {
        WorkflowGraph g = new WorkflowGraph();
        var prompt = g.addNode("Prompt", Map.of("text", "a cat"));
        var model = g.addNode("Model", Map.of("id", "sd15"));
        g.addEdge(prompt.id(), "output", model.id(), "prompt");

        assertEquals(List.of(), g.validate());
    }

    @Test void edgesHaveToJoinNodesOfTheGraph() {
        WorkflowGraph g = new WorkflowGraph();
        var prompt = g.addNode("Prompt", Map.of("text", "a cat"));
        g.addEdge(prompt.id(), "output", "missing", "prompt");   // target is not in the graph
        g.addEdge("ghost", "output", prompt.id(), "prompt");     // source is not in the graph

        // Reported in edge order.
        assertEquals(List.of(
                "edge ends at a node that is not in the graph: missing",
                "edge starts at a node that is not in the graph: ghost"), g.validate());
    }

    @Test void nodeIdsHaveToBeUnique() {
        WorkflowGraph g = new WorkflowGraph("g", "dup",
                List.of(new WorkflowNode("n", "Prompt", Map.of(), Map.of()),
                        new WorkflowNode("n", "Model", Map.of(), Map.of())),
                List.of(), "1.0");

        assertEquals(List.of("node id n is used 2 times"), g.validate());
    }

    @Test void aGraphWithoutNodesIsReportedNotApproved() throws Exception {
        WorkflowGraph g = WorkflowGraph.fromJson("{\"name\":\"broken\"}");

        assertEquals(List.of("the graph has no nodes"), g.validate());
    }

    @Test void nullListsInAFileReadAsEmptyOnes() throws Exception {
        WorkflowGraph g = WorkflowGraph.fromJson("{\"nodes\":null,\"edges\":null}");

        assertTrue(g.nodes().isEmpty());
        assertTrue(g.edges().isEmpty());
        assertEquals(List.of("the graph has no nodes"), g.validate());
    }
}
