package atri.palaash.jforge.comfy;

import atri.palaash.jforge.workflow.WorkflowGraph;
import atri.palaash.jforge.workflow.WorkflowNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ComfyWorkflowTest {
    @Test void importSupportedAndUnsupported() throws Exception {
        String json = "{\"1\":{\"class_type\":\"CheckpointLoaderSimple\",\"inputs\":{\"ckpt_name\":\"sd15.safetensors\"}},\"2\":{\"class_type\":\"UnknownNode\",\"inputs\":{}}}";
        var r = ComfyWorkflow.importFromJson(json);
        assertEquals(1, r.graph.nodes().size());
        assertEquals(1, r.unsupportedNodes.size());
        assertTrue(r.warnings.stream().anyMatch(s -> s.contains("UnknownNode")));
    }
    @Test void exportRoundTrip() throws Exception {
        WorkflowGraph g = new WorkflowGraph();
        g.addNode("Prompt", Map.of("text", "a cat"));
        String json = ComfyWorkflow.exportToJson(g);
        assertTrue(json.contains("Prompt"));
        var r = ComfyWorkflow.importFromJson(json);
        assertEquals(1, r.graph.nodes().size());
    }

    @Test void importKeepsTheKeysThatTheLinksBetweenNodesReferTo() throws Exception {
        String json = """
                {"1": {"class_type": "CheckpointLoaderSimple", "inputs": {"ckpt_name": "sd15.safetensors"}},
                 "2": {"class_type": "CLIPTextEncode", "inputs": {"text": "a cat", "clip": ["1", 1]}},
                 "3": {"class_type": "KSampler", "inputs": {"seed": 42, "model": ["1", 0], "positive": ["2", 0]}}}
                """;

        var result = ComfyWorkflow.importFromJson(json);

        List<String> ids = result.graph.nodes().stream().map(WorkflowNode::id).sorted().toList();
        assertEquals(List.of("1", "2", "3"), ids, "the Comfy key is the node id");
        for (WorkflowNode node : result.graph.nodes()) {
            for (Object value : node.inputs().values()) {
                if (value instanceof List<?> link && !link.isEmpty() && link.get(0) instanceof String target) {
                    assertTrue(ids.contains(target), "node " + node.id() + " refers to " + target + ", which is not in the graph");
                }
            }
        }

        // Exported and imported again, the links still name the same nodes.
        var again = ComfyWorkflow.importFromJson(ComfyWorkflow.exportToJson(result.graph));
        assertEquals(ids, again.graph.nodes().stream().map(WorkflowNode::id).sorted().toList());
        assertEquals(List.of("1", 1), again.graph.nodes().get(1).inputs().get("clip"));
    }

    @Test void anOptionalInputThatIsNullDoesNotBreakTheImport() throws Exception {
        String json = """
                {"9": {"class_type": "KSampler", "inputs": {"seed": 7, "negative": null}}}
                """;

        var result = ComfyWorkflow.importFromJson(json);

        assertTrue(result.graph.nodes().get(0).inputs().containsKey("negative"));
        assertTrue(ComfyWorkflow.exportToJson(result.graph).contains("\"negative\" : null"));
    }
}
