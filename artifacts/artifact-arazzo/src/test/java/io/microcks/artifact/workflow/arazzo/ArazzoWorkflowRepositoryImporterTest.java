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
package io.microcks.artifact.workflow.arazzo;

import io.microcks.artifact.workflow.WorkflowImportException;
import io.microcks.artifact.workflow.WorkflowRepositoryImporter;
import io.microcks.artifact.workflow.WorkflowRepositoryImporterFactory;
import io.microcks.domain.ServiceRef;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.domain.workflow.WorkflowResource;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ArazzoWorkflowRepositoryImporterTest {

   @Test
   void factoryReturnsTheArazzoImporterForAnArazzoDocument() throws Exception {
      WorkflowRepositoryImporter importer = WorkflowRepositoryImporterFactory
            .getWorkflowRepositoryImporter(contentOf("pastry.arazzo.yaml"));

      assertInstanceOf(ArazzoWorkflowRepositoryImporter.class, importer);
   }

   @Test
   void factoryReturnsTheArazzoImporterForAWorkflowMetadataArtifact() throws Exception {
      String metadata = """
            kind: WorkflowMetadata
            metadata:
              name: API Pastry scenarios
              version: 1.0.0
            sources:
              pastryApi:
                name: API Pastry
                version: 0.1.0
            """;

      WorkflowRepositoryImporter importer = WorkflowRepositoryImporterFactory.getWorkflowRepositoryImporter(metadata);

      assertInstanceOf(ArazzoWorkflowRepositoryImporter.class, importer);
      assertEquals("API Pastry scenarios", importer.getWorkflowArtifactIdentity().orElseThrow().name());
   }

   @Test
   void importerReadsWorkflowDocumentWithTitleVersionAndWorkflowIds() throws Exception {
      ArazzoWorkflowRepositoryImporter importer = new ArazzoWorkflowRepositoryImporter(contentOf("pastry.arazzo.yaml"));

      WorkflowDocument document = importer.getWorkflowDocument().orElseThrow();

      assertEquals("API Pastry scenarios", document.getTitle());
      assertEquals("1.0.0", document.getVersion());
      assertEquals(2, document.getWorkflows().size());
      assertEquals("readThenReprice", document.getWorkflows().get(0).workflowId());
      assertEquals("listThenReadFirst", document.getWorkflows().get(1).workflowId());
   }

   @Test
   void importerReadsDeclaredSourceDescriptionUrls() throws Exception {
      ArazzoWorkflowRepositoryImporter importer = new ArazzoWorkflowRepositoryImporter(
            contentOf("called-sources.arazzo.yaml"));

      Map<String, String> urls = importer.getSourceDescriptionUrls();

      assertEquals(Map.of("pastryApi", "./APIPastry-openapi.yaml"), urls);
   }

   @Test
   void importerReadsWorkflowResourceDefinitions() throws Exception {
      String content = contentOf("pastry.arazzo.yaml");
      ArazzoWorkflowRepositoryImporter importer = new ArazzoWorkflowRepositoryImporter(content);
      WorkflowDocument document = importer.getWorkflowDocument().orElseThrow();

      List<WorkflowResource> resources = importer.getWorkflowResourceDefinitions(document);

      assertEquals(1, resources.size());
      assertEquals("API Pastry scenarios-1.0.0", resources.get(0).getName());
      assertEquals(document.getFormat(), resources.get(0).getFormat());
      assertEquals(content, resources.get(0).getContent());
   }

   @Test
   void importerReadsWorkflowMetadataIdentityAndSourceReferences() throws Exception {
      String metadata = """
            kind: WorkflowMetadata
            metadata:
              name: API Pastry scenarios
              version: 1.0.0
            sources:
              pastryApi:
                name: API Pastry
                version: 0.1.0
            """;
      ArazzoWorkflowRepositoryImporter importer = new ArazzoWorkflowRepositoryImporter(metadata);

      assertEquals("API Pastry scenarios", importer.getWorkflowArtifactIdentity().orElseThrow().name());
      assertEquals("1.0.0", importer.getWorkflowArtifactIdentity().orElseThrow().version());
      Map<String, ServiceRef> links = importer.getWorkflowMetadataLinks().orElseThrow();
      assertEquals(1, links.size());
      assertEquals("API Pastry", links.get("pastryApi").getName());
      assertEquals("0.1.0", links.get("pastryApi").getVersion());
   }

   @Test
   void importerReadsWorkflowExamplesAgainstWorkflowDocument() throws Exception {
      String workflowExamples = """
            kind: WorkflowExamples
            metadata:
              name: API Pastry scenarios
              version: 1.0.0
            workflows:
              readThenReprice:
                repriced-pastry:
                  outputs:
                    after: 12.5
            """;
      ArazzoWorkflowRepositoryImporter importer = new ArazzoWorkflowRepositoryImporter(workflowExamples);

      List<WorkflowExample> examples = importer.getWorkflowExamples(contentOf("pastry.arazzo.yaml")).orElseThrow();
      assertEquals(1, examples.size());
      assertEquals("readThenReprice", examples.get(0).getWorkflowId());
      assertEquals("repriced-pastry", examples.get(0).getName());
      assertEquals("API Pastry scenarios", importer.getWorkflowArtifactIdentity().orElseThrow().name());
      assertEquals("1.0.0", importer.getWorkflowArtifactIdentity().orElseThrow().version());
   }

   @Test
   void importerRefusesMetadataWithoutNameOrVersion() {
      String metadata = """
            kind: WorkflowMetadata
            metadata:
              version: 1.0.0
            """;
      ArazzoWorkflowRepositoryImporter importer = assertDoesNotThrow(
            () -> new ArazzoWorkflowRepositoryImporter(metadata));

      WorkflowImportException exception = assertThrows(WorkflowImportException.class,
            () -> importer.getWorkflowArtifactIdentity().orElseThrow());
      assertEquals("Invalid WorkflowMetadata: metadata.name is required", exception.getMessage());
   }

   @Test
   void factoryRefusesANonWorkflowArtifact() throws IOException {
      WorkflowImportException exception = assertThrows(WorkflowImportException.class,
            () -> WorkflowRepositoryImporterFactory.getWorkflowRepositoryImporter(contentOf("pastry.openapi.yaml")));

      assertEquals("No workflow repository importer found for artifact content", exception.getMessage());
   }

   private static String contentOf(String fileName) throws IOException {
      try (InputStream stream = ArazzoWorkflowRepositoryImporterTest.class
            .getResourceAsStream("/io/microcks/artifact/arazzo/" + fileName)) {
         return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}
