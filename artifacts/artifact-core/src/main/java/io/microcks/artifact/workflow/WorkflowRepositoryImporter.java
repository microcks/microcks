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
package io.microcks.artifact.workflow;

import io.microcks.domain.ServiceRef;
import io.microcks.domain.workflow.WorkflowDocument;
import io.microcks.domain.workflow.WorkflowExample;
import io.microcks.domain.workflow.WorkflowResource;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Interface definition for loading generic workflow domain definitions from a workflow artifact.
 * @author laurent
 */
public interface WorkflowRepositoryImporter {
   String WORKFLOW_METADATA_KIND = "WorkflowMetadata";
   String WORKFLOW_EXAMPLES_KIND = "WorkflowExamples";

   /**
    * Read a workflow artifact and map it to a generic workflow document when the artifact is a workflow document.
    * @return The workflow document definition, empty when the artifact is not a workflow document
    * @throws WorkflowImportException if something goes wrong during import
    */
   Optional<WorkflowDocument> getWorkflowDocument() throws WorkflowImportException;

   /**
    * Read the declared source description URLs from a workflow artifact when it is a workflow document.
    * @return The source description URLs keyed by source name
    * @throws WorkflowImportException if something goes wrong during import
    */
   Map<String, String> getSourceDescriptionUrls() throws WorkflowImportException;

   /**
    * Read a workflow artifact and map it to one or more workflow resources, analogous to API resources in
    * mock-repository imports. The service layer can then attach persistence lifecycle metadata (document id, source
    * artifact name, main/secondary marker) before storing these resources.
    * @param document The workflow document returned by {@link #getWorkflowDocument()}
    * @return The workflow resources related to this workflow artifact
    * @throws WorkflowImportException if something goes wrong during import
    */
   List<WorkflowResource> getWorkflowResourceDefinitions(WorkflowDocument document) throws WorkflowImportException;

   /**
    * Read the target workflow document identity (name/version) from a workflow overlay.
    * @return The target workflow identity, empty when the artifact is not a workflow overlay
    */
   Optional<WorkflowArtifactIdentity> getWorkflowArtifactIdentity() throws WorkflowImportException;

   /** Read source links from a workflow metadata overlay. */
   Optional<Map<String, ServiceRef>> getWorkflowMetadataLinks() throws WorkflowImportException;

   /**
    * Read workflow examples from a workflow examples overlay, validated against the imported workflow document content.
    * @return The workflow examples, empty when the artifact is not a workflow examples overlay
    */
   Optional<List<WorkflowExample>> getWorkflowExamples(String workflowDocumentContent) throws WorkflowImportException;

   /** Read workflow descriptions from the main workflow artifact content. */
   Map<String, String> getWorkflowDescriptions() throws WorkflowImportException;

   /** Read async step ids for one workflow from the main workflow artifact content. */
   List<String> getAsyncStepIds(String workflowId) throws WorkflowImportException;

   /** Read import-analysis warnings from the main workflow artifact content. */
   List<String> getWarnings() throws WorkflowImportException;
}
