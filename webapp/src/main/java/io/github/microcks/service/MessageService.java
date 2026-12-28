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
package io.github.microcks.service;

import io.github.microcks.domain.*;
import io.github.microcks.repository.EventMessageRepository;
import io.github.microcks.repository.RequestRepository;
import io.github.microcks.repository.ResponseRepository;

import io.github.microcks.util.IdBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Service bean for common processing around messages (request and responses).
 * @author laurent
 */
@org.springframework.stereotype.Service
public class MessageService {

   /** A simple logger for diagnostic messages. */
   private static final Logger log = LoggerFactory.getLogger(MessageService.class);

   private final RequestRepository requestRepository;
   private final ResponseRepository responseRepository;
   private final EventMessageRepository eventMessageRepository;

   /**
    * Create a new MessageService with required dependencies.
    * @param requestRepository      The repository for requests
    * @param responseRepository     The repository for responses
    * @param eventMessageRepository The repository for event messages
    */
   public MessageService(RequestRepository requestRepository, ResponseRepository responseRepository,
         EventMessageRepository eventMessageRepository) {
      this.requestRepository = requestRepository;
      this.responseRepository = responseRepository;
      this.eventMessageRepository = eventMessageRepository;
   }


   /**
    * Retrieve events corresponding to an Operation.
    * @param operationId The identifier of operation to get messages for.
    * @return A list of event messages
    */
   public List<? extends Exchange> getEventByOperation(String operationId) {
      // Retrieve event messages using operation identifier.
      List<EventMessage> eventMessages = eventMessageRepository.findByOperationId(operationId);
      if (log.isDebugEnabled()) {
         log.debug("Found {} event(s) for operation {}", eventMessages.size(), operationId);
      }
      return createEvents(eventMessages);
   }

   /**
    * Retrieve pairs of requests and responses corresponding to an Operation.
    * @param operationId The identifier of operation to get messages for.
    * @return A list of paired requests and responses
    */
   public List<RequestResponsePair> getRequestResponseByOperation(String operationId) {
      // Retrieve requests and responses using operation identifier.
      List<Request> requests = requestRepository.findByOperationId(operationId);
      List<Response> responses = responseRepository.findByOperationId(operationId);
      if (log.isDebugEnabled()) {
         log.debug("Found {} request(s) for operation {}", requests.size(), operationId);
         log.debug("Found {} response(s) for operation {}", responses.size(), operationId);
      }

      // Browse them to reassociate them.
      List<RequestResponsePair> results = associatePairs(requests, responses);
      if (log.isDebugEnabled()) {
         log.debug("Emitting {} request/response pair(s) as result", results.size());
      }
      return results;
   }

   /**
    * Retrieve all the exchanges of a Service, whatever its type. Messages are loaded in bulk for all the operations so
    * that the number of database queries does not depend on the number of operations.
    * @param service The service to get exchanges for.
    * @return A map of exchanges where key is operation name. Each operation has an entry, possibly with an empty list.
    */
   public Map<String, List<? extends Exchange>> getExchangesByOperation(Service service) {
      Map<String, String> operationIdsByName = new HashMap<>();
      for (Operation operation : service.getOperations()) {
         operationIdsByName.put(operation.getName(), IdBuilder.buildOperationId(service, operation));
      }
      List<String> operationIds = List.copyOf(operationIdsByName.values());

      Map<String, List<? extends Exchange>> results = new HashMap<>();
      if (service.getType() == ServiceType.EVENT || service.getType() == ServiceType.GENERIC_EVENT) {
         // If an event, we should explicitly retrieve event messages.
         Map<String, List<EventMessage>> eventMessages = groupByOperationId(
               eventMessageRepository.findByOperationIdIn(operationIds));
         operationIdsByName.forEach((name, operationId) -> results.put(name,
               createEvents(eventMessages.getOrDefault(operationId, List.of()))));
      } else {
         // Otherwise we have traditional request / response pairs. They must be associated operation by operation
         // because callbacks are attached using the request name, that is only unique within an operation.
         Map<String, List<Request>> requests = groupByOperationId(requestRepository.findByOperationIdIn(operationIds));
         Map<String, List<Response>> responses = groupByOperationId(
               responseRepository.findByOperationIdIn(operationIds));
         operationIdsByName.forEach(
               (name, operationId) -> results.put(name, associatePairs(requests.getOrDefault(operationId, List.of()),
                     responses.getOrDefault(operationId, List.of()))));
      }
      return results;
   }

   /**
    * Retrieve unidirectional events corresponding to a TestCase.
    * @param testCaseId The identifier of test case to get messages for.
    * @return A list of unidirectional event messages
    */
   public List<? extends Exchange> getEventByTestCase(String testCaseId) {
      // Retrieve events using testCase identifier.
      List<EventMessage> eventMessages = eventMessageRepository.findByTestCaseId(testCaseId);
      if (log.isDebugEnabled()) {
         log.debug("Found {} event(s) for testCase {}", eventMessages.size(), testCaseId);
      }
      return createEvents(eventMessages);
   }

   /**
    * Retrieved pairs of requests and responses corresponding to a TestCase.
    * @param testCaseId The identifier of test case to get messages for.
    * @return A list of paired requests and responses
    */
   public List<RequestResponsePair> getRequestResponseByTestCase(String testCaseId) {
      // Retrieve requests and responses using testCase identifier.
      List<Request> requests = requestRepository.findByTestCaseId(testCaseId);
      List<Response> responses = responseRepository.findByTestCaseId(testCaseId);
      if (log.isDebugEnabled()) {
         log.debug("Found {} request(s) for testCase {}", requests.size(), testCaseId);
         log.debug("Found {} response(s) for testCase {}", responses.size(), testCaseId);
      }

      // Browse them to reassociate them.
      List<RequestResponsePair> results = associatePairs(requests, responses);
      if (log.isDebugEnabled()) {
         log.debug("Emitting {} request/response pair(s) as result", results.size());
      }
      return results;
   }

   private <T extends Message> Map<String, List<T>> groupByOperationId(List<T> messages) {
      return messages.stream().collect(Collectors.groupingBy(Message::getOperationId));
   }

   private List<? extends Exchange> createEvents(List<EventMessage> eventMessages) {
      List<Exchange> results = new ArrayList<>(eventMessages.size());

      Set<String> replyIds = eventMessages.stream().map(EventMessage::getReplyId).filter(Objects::nonNull)
            .collect(java.util.stream.Collectors.toSet());

      Map<String, EventMessage> messagesById = eventMessages.stream()
            .collect(java.util.stream.Collectors.toMap(EventMessage::getId, msg -> msg));

      // Process messages
      for (EventMessage eventMessage : eventMessages) {
         // Skip if this message is a reply to another message
         if (replyIds.contains(eventMessage.getId())) {
            continue;
         }

         // Check if this message has a reply
         if (eventMessage.getReplyId() != null) {
            EventMessage replyMessage = messagesById.get(eventMessage.getReplyId());
            if (replyMessage != null) {
               // Create a request-reply event
               results.add(new RequestReplyEvent(eventMessage, replyMessage));
            } else {
               // Reply message not found, log warning and skip
               log.warn("EventMessage {} has replyId {} but reply message not found, skipping", eventMessage.getName(),
                     eventMessage.getReplyId());
            }
         } else {
            // No reply ID, create a unidirectional event
            results.add(new UnidirectionalEvent(eventMessage));
         }
      }
      return results;
   }

   /** */
   private List<RequestResponsePair> associatePairs(List<Request> requests, List<Response> responses) {

      List<RequestResponsePair> results = new ArrayList<>();
      Map<String, List<RequestResponsePair>> callbacks = new HashMap<>();

      // Browse them to reassociate them.
      for (Request request : requests) {
         for (Response response : responses) {
            if (request.getResponseId() != null && request.getResponseId().equals(response.getId())) {
               // We found a matching response.
               // If a callback, store in callbacks.
               if (request.getCallbackName() != null) {
                  callbacks.computeIfAbsent(request.getName(), k -> new ArrayList<>())
                        .add(new RequestResponsePair(request, response));
                  break;
               }
               // Build a pair of original request and response.
               results.add(new RequestResponsePair(request, response));
               break;
            }
         }
      }

      if (!callbacks.isEmpty()) {
         for (RequestResponsePair pair : results) {
            List<RequestResponsePair> cbs = callbacks.get(pair.getRequest().getName());
            if (cbs != null) {
               pair.setCallbacks(cbs);
            }
         }
      }

      return results;
   }
}
