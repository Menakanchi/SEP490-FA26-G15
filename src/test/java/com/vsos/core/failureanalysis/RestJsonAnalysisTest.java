package com.vsos.core.failureanalysis;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RestJsonAnalysisTest {
    @Test void byteInputPreservesFileIntakeManifestAndEvidence() throws Exception {
        var inputs = List.of(
                Path.of("docs/failure-analysis-v3/handover/examples/inputs/result_run2499_full_dataset.json"),
                Path.of("docs/failure-analysis-v3/handover/examples/inputs/vsos-collections-2026-11-24/vehicsim-variant-1033-collection.json"));
        for (Path path : inputs) {
            byte[] bytes = Files.readAllBytes(path);
            String expected = Evidence.sha256(bytes);
            try (var file = new JsonInputAdapter(path, InputResourcePolicy.defaults(), expected)) {
                var memory = new RestJsonAnalysis().parseProducer(bytes, InputResourcePolicy.defaults(), expected);
                assertThat(memory.manifest()).isEqualTo(file.manifest());
                assertThat(memory.entries()).hasSameSizeAs(file.entries());
                for (int i = 0; i < memory.entries().size(); i++) {
                    var expectedEntry = file.entries().get(i);
                    var actualEntry = memory.entries().get(i);
                    assertThat(actualEntry.runKey()).isEqualTo(expectedEntry.runKey());
                    assertThat(actualEntry.issues()).isEqualTo(expectedEntry.issues());
                    if (expectedEntry.run() != null) {
                        var a = actualEntry.run(); var b = expectedEntry.run();
                        assertThat(a.artifacts().keySet()).isEqualTo(b.artifacts().keySet());
                        for (String name : a.artifacts().keySet()) {
                            var actual = a.artifact(name); var original = b.artifact(name);
                            assertThat(actual.data()).isEqualTo(original.data());
                            assertThat(actual.sha256()).isEqualTo(original.sha256());
                            assertThat(actual.integrity()).isEqualTo(original.integrity());
                            assertThat(actual.provenance()).isEqualTo(original.provenance());
                            assertThat(actual.uri()).isEqualTo("urn:vehicsim:failure-analysis:sha256:" + expected);
                        }
                    }
                }
            }
        }
    }
    @Test void byteInputStillRejectsDuplicateKeysMalformedUtf8AndHashMismatch() {
        var core = new RestJsonAnalysis(); var limits = InputResourcePolicy.defaults();
        assertThatThrownBy(() -> core.parse("{\"a\":1,\"a\":2}".getBytes(java.nio.charset.StandardCharsets.UTF_8), limits))
                .isInstanceOf(InputRejectedException.class).hasMessageContaining("JSON_DUPLICATE_KEY");
        assertThatThrownBy(() -> core.parse(new byte[]{(byte) 0xc3, 0x28}, limits))
                .isInstanceOf(InputRejectedException.class).hasMessageContaining("UTF8_INVALID");
        assertThatThrownBy(() -> core.parseProducer("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8), limits, "0".repeat(64)))
                .isInstanceOf(InputRejectedException.class).hasMessageContaining("CONTAINER_HASH_MISMATCH");
    }
    @Test void unboundHandoffUsesActualBuilderAndValidator()throws Exception {
        var core=new RestJsonAnalysis();var parsed=core.parse(Files.readAllBytes(Path.of("docs/failure-analysis-v3/handover/examples/inputs/result_run2499_full_dataset.json")),InputResourcePolicy.defaults());
        var handoff=core.diagnosticHandoff(parsed,parsed.runs().stream().map(r->new MoboHandoffBuilder.MemberInput(r,core.diagnose(r,parsed))).toList());
        var artifact=new Evidence.Artifact("stored-handoff","external","urn:fa:handoff",Evidence.sha256(com.vsos.core.common.MiniJson.write(handoff)),"application/json",Evidence.Integrity.VERIFIED,handoff,List.of());
        var compatibility=new ConsumerCompatibilityValidator().validate(new ConsumerCompatibilityValidator.Input(artifact,RestJsonAnalysis.unavailableConsumerProfile(),null,null,null));
        assertThat(compatibility.get("dispatch_allowed")).isEqualTo(false);
    }
}
