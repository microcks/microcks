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
package io.microcks.task;

import io.microcks.service.workflow.WorkflowRunExpiryService;

import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Date;

/**
 * Scheduled task that ends the runs the Arazzo minion stopped reporting on.
 * @author SebastienDegodez
 */
@ApplicationScoped
public class WorkflowRunExpiryTask {

   private final WorkflowRunExpiryService workflowRunExpiryService;

   /**
    * Build a new WorkflowRunExpiryTask.
    * @param workflowRunExpiryService The service ending the runs
    */
   @Inject
   public WorkflowRunExpiryTask(WorkflowRunExpiryService workflowRunExpiryService) {
      this.workflowRunExpiryService = workflowRunExpiryService;
   }

   /** Look for the runs that got no report for longer than the timeout, every 30 seconds. */
   @Scheduled(every = "30s", delayed = "30s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
   public void failStalledRuns() {
      workflowRunExpiryService.failStalledRuns(new Date());
   }
}
