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
import io.microcks.service.arazzo.ArazzoRunService;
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

import java.util.Optional;

/**
 * Endpoints receiving the reports of the Arazzo minion executing a run: each step as it ends, then the outcome.
 * @author SebastienDegodez
 */
@Path("/api/workflows")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RunOnVirtualThread
public class ArazzoRunReportController {

   private final ArazzoRunService arazzoRunService;

   /**
    * Build a new ArazzoRunReportController with its dependencies.
    * @param arazzoRunService to record the runs
    */
   @Inject
   public ArazzoRunReportController(ArazzoRunService arazzoRunService) {
      this.arazzoRunService = arazzoRunService;
   }

   @POST
   @Path("/runs/{runId}/steps")
   public Response reportStep(@PathParam("runId") String runId, ArazzoStepReportDTO report) {
      return noContentOrNotFound(
            arazzoRunService.recordStep(runId, report.toStepResult(), report.toRequest(), report.toResponse()));
   }

   @POST
   @Path("/runs/{runId}/outcome")
   public Response reportOutcome(@PathParam("runId") String runId, ArazzoRunOutcomeDTO outcome) {
      return noContentOrNotFound(arazzoRunService.recordOutcome(runId, outcome.runStatus(), outcome.outputs(),
            outcome.elapsedTime(), outcome.message()));
   }

   private static Response noContentOrNotFound(Optional<WorkflowResult> run) {
      return Response.status(run.isPresent() ? Response.Status.NO_CONTENT : Response.Status.NOT_FOUND).build();
   }
}
