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
package io.github.microcks.repository;

import io.github.microcks.domain.EventMessage;

import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;

/**
 * Repository interface for EventMessage domain objects.
 * @author laurent
 */
public interface EventMessageRepository extends MongoRepository<EventMessage, String> {

   List<EventMessage> findByOperationId(String operationId);

   List<EventMessage> findByTestCaseId(String testCaseId);

   List<EventMessage> findByOperationIdAndSourceArtifact(String operationId, String sourceArtifact);

   @Query("{ 'operationId' : {'$in' : ?0}}")
   List<EventMessage> findByOperationIdIn(List<String> operationIds);

   /** Delete in a single command all the messages of given operations, whatever their source artifact. */
   void deleteByOperationIdIn(List<String> operationIds);

   /** Delete in a single command all the messages of given operations coming from a specific artifact. */
   void deleteByOperationIdInAndSourceArtifact(List<String> operationIds, String sourceArtifact);
}
