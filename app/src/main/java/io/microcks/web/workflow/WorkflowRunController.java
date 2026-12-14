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

import io.microcks.service.workflow.view.WorkflowExampleLaunch;
import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.service.workflow.WorkflowRunImplementations;
import io.microcks.service.workflow.WorkflowRunRefusedException;
import io.microcks.service.workflow.WorkflowRunService;
import io.microcks.service.workflow.WorkflowRunnerService;
import io.microcks.web.workflow.dto.WorkflowRunLaunchDTO;

import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Endpoints running the workflows: launching a run and reading it.
 * @author SebastienDegodez
 */
@Path("/api/workflows")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RunOnVirtualThread
public class WorkflowRunController {

   private final WorkflowRunnerService workflowRunnerService;
   private final WorkflowRunService workflowRunService;

   /**
    * Build a new WorkflowRunController with its dependencies.
    * @param workflowRunnerService to launch the runs of workflows
    * @param workflowRunService    to read the runs
    */
   @Inject
   public WorkflowRunController(WorkflowRunnerService workflowRunnerService, WorkflowRunService workflowRunService) {
      this.workflowRunnerService = workflowRunnerService;
      this.workflowRunService = workflowRunService;
   }

   @POST
   @Path("/documents/{documentId}/workflows/{workflowId}/runs")
   public Response launchRun(@PathParam("documentId") String documentId, @PathParam("workflowId") String workflowId,
         WorkflowRunLaunchDTO launch) {
      try {
         if (launch.target() != null && !launch.mixed()) {
            throw new WorkflowRunRefusedException("Unknown run target kind '" + launch.target().kind()
                  + "': a run target is mixed, or left out to run on the mocks or on the implementations");
         }
         boolean validateSchema = Boolean.TRUE.equals(launch.validateSchema());
         Optional<WorkflowResult> run = launch.example() == null
               ? workflowRunnerService.launchRun(documentId, workflowId, launch.inputs(), launch.timeout(),
                     implementationsOf(launch), validateSchema)
               : workflowRunnerService.launchExampleRun(documentId, workflowId, launch.example(), launch.timeout(),
                     implementationsOf(launch), validateSchema);
         return run.map(launched -> Response.created(URI.create("/api/workflows/runs/" + launched.getId()))
               .entity(launched).build()).orElseGet(() -> Response.status(Response.Status.NOT_FOUND).build());
      } catch (WorkflowRunRefusedException arre) {
         return refused(arre);
      }
   }

   /**
    * Play every recorded example of a workflow, one run per example, as a CI does in one call.
    * @param documentId The id of the workflow document
    * @param workflowId The id of the workflow in that document
    * @param launch     What the runs target and how; its inputs and example are not used
    * @return How the run of each example was launched, in the order of the examples; the reason in plain text when the
    *         workflow is unknown
    */
   @POST
   @Path("/documents/{documentId}/workflows/{workflowId}/examples/runs")
   public Response launchExampleRuns(@PathParam("documentId") String documentId,
         @PathParam("workflowId") String workflowId, WorkflowRunLaunchDTO launch) {
      try {
         Optional<List<WorkflowExampleLaunch>> launches = workflowRunnerService.launchExampleRuns(documentId,
               workflowId, launch.timeout(), implementationsOf(launch), Boolean.TRUE.equals(launch.validateSchema()));
         return launches.map(done -> Response.ok(done).build())
               .orElseGet(() -> Response.status(Response.Status.NOT_FOUND).build());
      } catch (WorkflowRunRefusedException arre) {
         return refused(arre);
      }
   }

   /** The reason is plain text, whatever the client accepts, as the Microcks API describes it. */
   private static Response refused(WorkflowRunRefusedException arre) {
      return Response.status(Response.Status.BAD_REQUEST).type(MediaType.TEXT_PLAIN).entity(arre.getMessage()).build();
   }

   @GET
   @Path("/runs/{runId}")
   public Response getRun(@PathParam("runId") String runId) {
      return workflowRunService.getRun(runId).map(run -> Response.ok(run).build())
            .orElseGet(() -> Response.status(Response.Status.NOT_FOUND).build());
   }

   /** The mocks unless implementations are given, or a mixed target saying where each source goes. */
   private static WorkflowRunImplementations implementationsOf(WorkflowRunLaunchDTO launch) {
      if (launch.mixed()) {
         Map<String, String> perSource = launch.target().perSource() == null ? Map.of() : launch.target().perSource();
         return new WorkflowRunImplementations(launch.implementations(), launch.secretName(), perSource);
      }
      return launch.implementations() == null ? null
            : new WorkflowRunImplementations(launch.implementations(), launch.secretName());
   }
}
