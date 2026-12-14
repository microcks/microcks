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
package io.microcks.web.arazzo;

import io.microcks.domain.workflow.WorkflowResult;
import io.microcks.domain.workflow.WorkflowModel.WorkflowRunStatus;
import io.microcks.service.workflow.WorkflowRunEndedException;
import io.microcks.service.workflow.WorkflowRunService;
import io.microcks.web.arazzo.dto.ArazzoRunOutcomeDTO;
import io.microcks.web.arazzo.dto.ArazzoStepReportDTO;

import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.Map;
import java.util.Optional;

/**
 * Endpoints receiving the reports of the Arazzo minion executing a run: each step as it ends, then the outcome. A
 * report of a run that already ended is refused with 409, and an outcome without a final status with 400.
 * @author SebastienDegodez
 */
@Path("/api/workflows")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RunOnVirtualThread
public class ArazzoRunReportController {

   private final WorkflowRunService workflowRunService;

   /**
    * Build a new ArazzoRunReportController with its dependencies.
    * @param workflowRunService to record the runs
    */
   @Inject
   public ArazzoRunReportController(WorkflowRunService workflowRunService) {
      this.workflowRunService = workflowRunService;
   }

   @POST
   @Path("/runs/{runId}/steps")
   public Response reportStep(@PathParam("runId") String runId, ArazzoStepReportDTO report) {
      try {
         return noContentOrNotFound(
               workflowRunService.recordStep(runId, report.toStepResult(), report.toRequest(), report.toResponse()));
      } catch (WorkflowRunEndedException ended) {
         return Response.status(Response.Status.CONFLICT).build();
      }
   }

   @POST
   @Path("/runs/{runId}/outcome")
   public Response reportOutcome(@PathParam("runId") String runId, ArazzoRunOutcomeDTO outcome) {
      WorkflowRunStatus status = outcome == null ? null : outcome.runStatus();
      if (status == null || status == WorkflowRunStatus.IN_PROGRESS) {
         return Response.status(Response.Status.BAD_REQUEST)
               .entity(Map.of("message",
                     "The status of an outcome is " + WorkflowRunStatus.SUCCESS + " or " + WorkflowRunStatus.FAILURE))
               .build();
      }
      try {
         return noContentOrNotFound(workflowRunService.recordOutcome(runId, status, outcome.outputs(),
               outcome.elapsedTime(), outcome.message()));
      } catch (WorkflowRunEndedException ended) {
         return Response.status(Response.Status.CONFLICT).build();
      }
   }

   private static Response noContentOrNotFound(Optional<WorkflowResult> run) {
      return Response.status(run.isPresent() ? Response.Status.NO_CONTENT : Response.Status.NOT_FOUND).build();
   }
}
