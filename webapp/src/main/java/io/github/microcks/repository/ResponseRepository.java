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

import io.github.microcks.domain.Response;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

/**
 * Repository interface for Response domain objects.
 * @author laurent
 */
public interface ResponseRepository extends MongoRepository<Response, String> {

   List<Response> findByOperationId(String operationId);

   List<Response> findByTestCaseId(String testCaseId);

   List<Response> findByOperationIdAndName(String operationId, String name);

   @Query("{ 'operationId' : ?0, 'name' : ?1 , 'callbackName' : { '$exists' : false }}")
   List<Response> findNonCallbackByOperationIdAndName(String operationId, String name);

   List<Response> findByOperationIdAndDispatchCriteria(String operationId, String dispatchCriteria);

   @Query("{ 'operationId' : ?0, 'dispatchCriteria' : ?1 , 'callbackName' : { '$exists' : false }}")
   List<Response> findNonCallbackByOperationIdAndDispatchCriteria(String operationId, String dispatchCriteria);

   List<Response> findByOperationIdAndSourceArtifact(String operationId, String sourceArtifact);

   @Query("{ 'operationId' : {'$in' : ?0}}")
   List<Response> findByOperationIdIn(List<String> operationIds);

   /** Delete in a single command all the messages of given operations, whatever their source artifact. */
   void deleteByOperationIdIn(List<String> operationIds);

   /** Delete in a single command all the messages of given operations coming from a specific artifact. */
   void deleteByOperationIdInAndSourceArtifact(List<String> operationIds, String sourceArtifact);
}
