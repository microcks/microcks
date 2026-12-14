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

import io.microcks.artifact.arazzo.ArazzoArtifactReadException;
import io.microcks.artifact.arazzo.ArazzoArtifactReader;
import io.microcks.artifact.arazzo.ArazzoDescription;
import io.microcks.artifact.arazzo.ArazzoDocumentReader;
import io.microcks.artifact.arazzo.ArazzoOperationCall;
import io.microcks.artifact.arazzo.ArazzoStepOrder;
import io.microcks.artifact.arazzo.ArazzoStep;
import io.microcks.artifact.arazzo.ArazzoWorkflow;
import io.microcks.artifact.arazzo.ArazzoWorkflowReader;
import io.microcks.artifact.arazzo.UnsupportedArazzoDocumentException;
import io.microcks.artifact.workflow.WorkflowArtifactIdentity;
import io.microcks.artifact.workflow.WorkflowImportException;
import io.microcks.artifact.workflow.WorkflowRepositoryImporter;
import io.microcks.domain.ServiceRef;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.domain.workflow.WorkflowResource;
import io.microcks.domain.workflow.WorkflowModel.WorkflowDefinition;
import io.microcks.domain.workflow.WorkflowModel.WorkflowFormat;
import io.microcks.domain.workflow.WorkflowModel.WorkflowSource;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStep;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepOperation;
import io.microcks.domain.workflow.WorkflowModel.WorkflowStepParameter;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Workflow repository importer for Arazzo workflow artifacts.
 * @author laurent
 */
public class ArazzoWorkflowRepositoryImporter implements WorkflowRepositoryImporter {

   private static final String NOT_AN_ARAZZO_DOCUMENT = "Not an Arazzo document: it declares no arazzo version";

   private final String content;
   private final JsonNode parsed;

   public ArazzoWorkflowRepositoryImporter(String content) throws WorkflowImportException {
      this.content = content;
      this.parsed = parse(content);
   }

   @Override
   public Optional<WorkflowDocument> getWorkflowDocument() throws WorkflowImportException {
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         return Optional.empty();
      }

      ArazzoDescription description = read();
      WorkflowDocument document = new WorkflowDocument();
      document.setTitle(description.title());
      document.setVersion(description.version());
      document.setFormat(WorkflowFormat.ARAZZO);
      document.setFormatVersion(ArazzoDocumentReader.arazzoVersion(parsed));
      document.setWorkflows(description
            .workflowIds().stream().map(workflowId -> new WorkflowDefinition(workflowId, ArazzoWorkflowReader
                  .workflow(parsed, workflowId).map(ArazzoWorkflowRepositoryImporter::stepsOf).orElse(List.of())))
            .toList());
      LinkedHashMap<String, WorkflowSource> sources = new LinkedHashMap<>();
      ArazzoDocumentReader.sourceDescriptionNames(parsed)
            .forEach(sourceName -> sources.put(sourceName, new WorkflowSource(null, null)));
      document.setSources(sources);

      return Optional.of(document);
   }

   @Override
   public Map<String, String> getSourceDescriptionUrls() throws WorkflowImportException {
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         return Map.of();
      }
      read();
      return ArazzoDocumentReader.sourceDescriptionUrls(parsed);
   }

   @Override
   public List<WorkflowResource> getWorkflowResourceDefinitions(WorkflowDocument document)
         throws WorkflowImportException {
      if (document == null) {
         throw new WorkflowImportException("Workflow document cannot be null");
      }
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         throw new WorkflowImportException(NOT_AN_ARAZZO_DOCUMENT);
      }
      read();

      WorkflowResource resource = new WorkflowResource();
      resource.setName(document.getTitle() + "-" + document.getVersion());
      resource.setFormat(document.getFormat());
      resource.setContent(content);

      return List.of(resource);
   }

   @Override
   public Optional<WorkflowArtifactIdentity> getWorkflowArtifactIdentity() throws WorkflowImportException {
      String kind = kind();
      if (!WORKFLOW_METADATA_KIND.equals(kind) && !WORKFLOW_EXAMPLES_KIND.equals(kind)) {
         return Optional.empty();
      }
      String name = requiredMetadata(parsed, "name", kind);
      String version = requiredMetadata(parsed, "version", kind);
      return Optional.of(new WorkflowArtifactIdentity(name, version));
   }

   @Override
   public Optional<Map<String, ServiceRef>> getWorkflowMetadataLinks() throws WorkflowImportException {
      if (!WORKFLOW_METADATA_KIND.equals(kind())) {
         return Optional.empty();
      }
      Map<String, ServiceRef> links = new LinkedHashMap<>();
      ArazzoArtifactReader.sourceReferences(parsed)
            .forEach((name, ref) -> links.put(name, new ServiceRef(null, ref.name(), ref.version())));
      return Optional.of(links);
   }

   @Override
   public Optional<List<WorkflowExample>> getWorkflowExamples(String workflowDocumentContent)
         throws WorkflowImportException {
      if (!WORKFLOW_EXAMPLES_KIND.equals(kind())) {
         return Optional.empty();
      }
      return Optional.of(ArazzoWorkflowExamplesReader.read(ArazzoArtifactReader.workflowExamples(parsed),
            parse(workflowDocumentContent)));
   }

   @Override
   public Map<String, String> getWorkflowDescriptions() throws WorkflowImportException {
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         return Map.of();
      }
      read();
      return ArazzoDocumentReader.workflowDescriptions(parsed);
   }

   @Override
   public List<String> getAsyncStepIds(String workflowId) throws WorkflowImportException {
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         return List.of();
      }
      read();
      return ArazzoWorkflowReader.workflow(parsed, workflowId).map(workflow -> workflow.steps().stream()
            .filter(step -> step.messaging() != null).map(ArazzoStep::stepId).toList()).orElse(List.of());
   }

   @Override
   public List<String> getWarnings() throws WorkflowImportException {
      if (!ArazzoDocumentReader.isArazzoDocument(parsed)) {
         return List.of();
      }
      ArazzoDescription description = read();
      return description.workflowIds().stream()
            .map(workflowId -> ArazzoWorkflowReader.workflow(parsed, workflowId).map(workflow -> {
               List<String> stepIds = ArazzoStepOrder.dependsOnBetweenSynchronousSteps(workflow);
               return stepIds.isEmpty() ? null
                     : workflowId + ": " + String.join(", ", stepIds) + " declare" + (stepIds.size() == 1 ? "s" : "")
                           + " dependsOn between synchronous steps, while Arazzo"
                           + " 1.1 intends dependsOn to coordinate asynchronous steps";
            }).orElse(null)).filter(Objects::nonNull).toList();
   }

   private String kind() {
      String kind = parsed.path("kind").asText(null);
      return kind == null || kind.isBlank() ? null : kind;
   }

   private static JsonNode parse(String content) throws WorkflowImportException {
      try {
         return ArazzoArtifactReader.parse(content);
      } catch (ArazzoArtifactReadException are) {
         throw new WorkflowImportException(are.getMessage(), are);
      }
   }

   private ArazzoDescription read() throws WorkflowImportException {
      try {
         return ArazzoDocumentReader.read(parsed);
      } catch (UnsupportedArazzoDocumentException uade) {
         throw new WorkflowImportException(uade.getMessage(), uade);
      }
   }

   private static List<WorkflowStep> stepsOf(ArazzoWorkflow workflow) {
      return workflow.steps().stream()
            .map(step -> new WorkflowStep(step.stepId(), declaredOf(step.call()), step.parameters().stream()
                  .map(parameter -> new WorkflowStepParameter(parameter.name(), parameter.in(), parameter.value()))
                  .toList(), step.requestBody() == null ? Map.of() : step.requestBody().replacements(), step.outputs()))
            .toList();
   }

   private static WorkflowStepOperation declaredOf(ArazzoOperationCall call) {
      return WorkflowStepOperation.declared(call.sourceName(), call.operationId(), call.channel());
   }

   private static String requiredMetadata(JsonNode artifact, String field, String kind) throws WorkflowImportException {
      String value = ArazzoArtifactReader.metadata(artifact, field);
      if (value.isBlank()) {
         throw new WorkflowImportException("Invalid " + kind + ": metadata." + field + " is required");
      }
      return value;
   }
}
