/*
 * Copyright The Microcks Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.microcks.artifact.arazzo;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArazzoArtifactReaderTest {

   @Test
   void kindIsReadFromContent() {
      String metadata = """
            kind: WorkflowMetadata
            metadata:
              name: pastry
              version: 1.0.0
            """;

      assertTrue(ArazzoArtifactReader.isOfKind(metadata, "WorkflowMetadata"));
      assertFalse(ArazzoArtifactReader.isOfKind(metadata, "WorkflowExamples"));
   }

   @Test
   void metadataAndSourceReferencesAreRead() throws Exception {
      String metadata = """
            kind: WorkflowMetadata
            metadata:
              name: pastry
              version: 1.0.0
            sources:
              orderApi:
                name: API Pastries
                version: 1.0.0
            """;

      JsonNode parsed = ArazzoArtifactReader.parse(metadata);

      assertEquals("pastry", ArazzoArtifactReader.metadata(parsed, "name"));
      assertEquals("1.0.0", ArazzoArtifactReader.metadata(parsed, "version"));
      assertEquals(Map.of("orderApi", new ArazzoApiReference("API Pastries", "1.0.0")),
            ArazzoArtifactReader.sourceReferences(parsed));
   }

   @Test
   void workflowExamplesNodeIsRead() throws Exception {
      String examples = """
            kind: WorkflowExamples
            metadata:
              name: pastry
              version: 1.0.0
            workflows:
              prepare:
                nominal:
                  inputs:
                    id: 1
            """;

      JsonNode parsed = ArazzoArtifactReader.parse(examples);

      assertTrue(ArazzoArtifactReader.workflowExamples(parsed).has("prepare"));
   }
}
