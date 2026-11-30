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
package io.microcks.service.workflow;

/**
 * A report reached a run that already ended, whether the minion reported its outcome or Microcks ended it for lack of
 * reports. The run is left as it is.
 * @author SebastienDegodez
 */
public class WorkflowRunEndedException extends RuntimeException {

   /**
    * @param runId The id of the run that ended
    */
   public WorkflowRunEndedException(String runId) {
      super("Run " + runId + " has ended");
   }
}
