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
package io.microcks.web.workflow;

import io.microcks.service.workflow.view.WorkflowDocumentSummary;
import io.microcks.service.workflow.view.WorkflowImportAnalysis;
import io.microcks.service.workflow.WorkflowDocumentDeletionService;
import io.microcks.service.arazzo.ArazzoDocumentService;
import io.microcks.service.arazzo.ArazzoImportService;
import io.microcks.artifact.MockRepositoryImportException;

import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.Map;

/**
 * A Rest controller for the workflow document imported into Microcks.
 * @author SebastienDegodez
 */
@Path("/api/workflows")
@Produces(MediaType.APPLICATION_JSON)
@RunOnVirtualThread
public class WorkflowDocumentController {

   private final ArazzoDocumentService arazzoDocumentService;
   private final ArazzoImportService arazzoImportService;
   private final WorkflowDocumentDeletionService workflowDocumentDeletionService;

   /**
    * Build a new WorkflowDocumentController with its dependencies.
    * @param arazzoDocumentService           to summarise the imported workflow document, and read them as uploaded
    * @param arazzoImportService             to analyse and import the workflow document dropped in the import dialog
    * @param workflowDocumentDeletionService to delete an imported document with everything kept for it
    */
   @Inject
   public WorkflowDocumentController(ArazzoDocumentService arazzoDocumentService,
         ArazzoImportService arazzoImportService, WorkflowDocumentDeletionService workflowDocumentDeletionService) {
      this.arazzoDocumentService = arazzoDocumentService;
      this.arazzoImportService = arazzoImportService;
      this.workflowDocumentDeletionService = workflowDocumentDeletionService;
   }

   /**
    * List the imported workflow document, with the APIs their source descriptions are linked to and their workflows.
    * @param api The name of an API to list only the documents using it; every document when absent
    * @return The summary of each listed document, by title then version
    */
   @GET
   @Path("/documents")
   public List<WorkflowDocumentSummary> listDocuments(@QueryParam("api") String api) {
      return arazzoDocumentService.getDocumentSummaries(api);
   }

   /**
    * Read an imported workflow document as it was uploaded, for the Source tab of the Workflow page.
    * @param documentId The id of the workflow document
    * @return The content of the document, as YAML or JSON; 404 when the document does not exist
    */
   @GET
   @Path("/documents/{documentId}/source")
   @Produces({ "application/yaml", MediaType.TEXT_PLAIN })
   public Response getDocumentSource(@PathParam("documentId") String documentId) {
      return arazzoDocumentService.getDocument(documentId).map(arazzoDocumentService::contentOf)
            .map(content -> Response.ok(content, "application/yaml").build())
            .orElseGet(() -> Response.status(Response.Status.NOT_FOUND).build());
   }

   /**
    * Analyse a document before importing it. Nothing is stored.
    * @param request The document, with the links chosen for its source descriptions, if any
    * @return Whether the document can be imported, the API each source is linked to, and whether each workflow is ready
    *         to run
    */
   @POST
   @Path("/documents/analysis")
   @Consumes(MediaType.APPLICATION_JSON)
   public WorkflowImportAnalysis analyseDocument(WorkflowImportRequest request) {
      return arazzoImportService.analyseArazzoDocument(request.content(), request.links());
   }

   /**
    * Import a document with the links chosen for its source descriptions, all or nothing.
    * @param request The document, with the links chosen for its source descriptions
    * @return The summary of the imported document, or why it is refused
    */
   @POST
   @Path("/documents")
   @Consumes(MediaType.APPLICATION_JSON)
   public Response importDocument(WorkflowImportRequest request) {
      try {
         return Response.status(Response.Status.CREATED)
               .entity(arazzoImportService.importArazzoDocument(request.content(), request.fileName(),
                     request.links() == null ? Map.of() : request.links()))
               .build();
      } catch (MockRepositoryImportException mrie) {
         return Response.status(Response.Status.BAD_REQUEST).entity(mrie.getMessage()).build();
      }
   }

   /**
    * Analyse the links of the source descriptions of an imported workflow document, to link them again. Nothing is
    * stored.
    * @param documentId The identifier of the imported document
    * @param request    The links chosen for its source descriptions; none for the links of its ArazzoMetadata
    * @return The API each source is linked to, and whether each workflow is ready to run; 404 for an unknown document
    * @throws MockRepositoryImportException if the stored document cannot be read anymore
    */
   @POST
   @Path("/documents/{id}/analysis")
   @Consumes(MediaType.APPLICATION_JSON)
   public Response analyseImportedDocument(@PathParam("id") String documentId, WorkflowLinksRequest request)
         throws MockRepositoryImportException {
      WorkflowImportAnalysis analysis = arazzoImportService.analyseImportedDocument(documentId, request.links());
      return analysis == null ? Response.status(Response.Status.NOT_FOUND).build() : Response.ok(analysis).build();
   }

   /**
    * Link the source descriptions of an imported workflow document again, replacing the sources of its ArazzoMetadata.
    * @param documentId The identifier of the imported document
    * @param request    The links chosen for its source descriptions
    * @return The summary of the document, why the links are refused, or 404 for an unknown document
    */
   @PUT
   @Path("/documents/{id}/sources")
   @Consumes(MediaType.APPLICATION_JSON)
   public Response relinkSources(@PathParam("id") String documentId, WorkflowLinksRequest request) {
      try {
         WorkflowDocumentSummary summary = arazzoImportService.relinkSources(documentId,
               request.links() == null ? Map.of() : request.links());
         return summary == null ? Response.status(Response.Status.NOT_FOUND).build() : Response.ok(summary).build();
      } catch (MockRepositoryImportException mrie) {
         return Response.status(Response.Status.BAD_REQUEST).entity(mrie.getMessage()).build();
      }
   }

   /**
    * Delete an imported workflow document, with its raw contract, examples, runs and sessions.
    * @param documentId The identifier of the imported document
    * @return 204 when deleted, 404 for an unknown document
    */
   @DELETE
   @Path("/documents/{id}")
   public Response deleteDocument(@PathParam("id") String documentId) {
      return workflowDocumentDeletionService.deleteDocument(documentId) ? Response.noContent().build()
            : Response.status(Response.Status.NOT_FOUND).build();
   }
}
