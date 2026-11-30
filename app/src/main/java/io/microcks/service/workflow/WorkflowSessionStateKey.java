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
 * The keys under which a verification session keeps, in the state of the APIs, the outputs of the steps it answered.
 * @author SebastienDegodez
 */
public final class WorkflowSessionStateKey {

   private static final String PREFIX = "workflow-session:";

   private WorkflowSessionStateKey() {
   }

   /**
    * @param sessionId The id of a session
    * @param stepId    The id of one of the steps of its workflow
    * @return The key of the outputs of that step
    */
   public static String of(String sessionId, String stepId) {
      return prefixOf(sessionId) + stepId;
   }

   /**
    * @param sessionId The id of a session
    * @return The start of every key the session keeps state under
    */
   public static String prefixOf(String sessionId) {
      return PREFIX + sessionId + ":";
   }
}
